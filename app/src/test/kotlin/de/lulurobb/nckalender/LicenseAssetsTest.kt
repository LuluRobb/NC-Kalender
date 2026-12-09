package de.lulurobb.nckalender

import java.io.File
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks the license assets of the licenses page (architektur.md 10.5). The Gradle task verifyThirdPartyNotices checks the libraries. */
class LicenseAssetsTest {

    private val licenseDir = File(RepoFiles.root, "app/src/main/assets/licenses")

    private val licenseTexts = mapOf(
        "GPL-3.0.txt" to "GNU GENERAL PUBLIC LICENSE",
        "Apache-2.0.txt" to "Apache License",
        "MPL-2.0.txt" to "Mozilla Public License Version 2.0",
    )

    private fun tsvLines(): List<List<String>> =
        File(licenseDir, "third_party.tsv").readLines().filter { it.isNotBlank() }.map { it.split('\t') }

    @Test
    fun `third party list has four filled columns per line`() {
        val lines = tsvLines()
        assertTrue(lines.isNotEmpty())
        lines.forEachIndexed { index, columns ->
            assertEquals(4, columns.size, "line ${index + 1}: $columns")
            assertTrue(columns.none { it.isBlank() }, "line ${index + 1} has an empty column")
            assertTrue(columns[3].startsWith("https://"), "line ${index + 1}: project address must be https")
        }
    }

    @Test
    fun `every license named in the third party list has a text`() {
        // A line may name several licenses separated by commas.
        val names = tsvLines().flatMap { it[2].split(',').map(String::trim) }.toSet()
        val missing = names.filter { !File(licenseDir, "$it.txt").isFile }
        assertTrue(missing.isEmpty(), "No license text in assets/licenses for: $missing")
    }

    @Test
    fun `the public suffix list of OkHttp is listed under MPL-2_0`() {
        val line = tsvLines().single { it[0] == "com.squareup.okhttp3:okhttp*" }
        assertEquals("MPL-2.0", line[2])
    }

    @Test
    fun `app license text equals the LICENSE file of the repository`() {
        assertEquals(File(RepoFiles.root, "LICENSE").readText(), File(licenseDir, "GPL-3.0.txt").readText())
    }

    @Test
    fun `license texts are present`() {
        licenseTexts.forEach { (file, marker) ->
            assertTrue(File(licenseDir, file).readText().contains(marker), "$file does not contain '$marker'")
        }
    }
}
