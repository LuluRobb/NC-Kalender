package de.lulurobb.nckalender

import org.junit.jupiter.api.Test
import java.io.File
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks the license assets of the licenses page (architektur.md 10.5). The Gradle task verifyThirdPartyNotices checks the libraries. */
class LicenseAssetsTest {

    private val licenseDir = File(RepoFiles.root, "app/src/main/assets/licenses")

    /** Distinctive lines of each text; a different version of the license must not pass. */
    private val licenseMarkers = mapOf(
        "GPL-3.0.txt" to listOf("GNU GENERAL PUBLIC LICENSE", "Version 3, 29 June 2007", "END OF TERMS AND CONDITIONS"),
        "Apache-2.0.txt" to listOf("Apache License", "Version 2.0, January 2004", "END OF TERMS AND CONDITIONS"),
        "MPL-2.0.txt" to listOf("Mozilla Public License Version 2.0", "Exhibit A - Source Code Form License Notice", "Exhibit B - \"Incompatible With Secondary Licenses\" Notice"),
        "LicenseRef-MapLibre-Native.txt" to listOf("MapLibre Native Android", "Copyright (c) 2021 MapLibre contributors", "MapLibre Native Android uses portions of Activity."),
        "LicenseRef-MapLibre-Gestures.txt" to listOf("Copyright (c) 2024, MapLibre contributors", "Mapbox Gestures for Android uses portions of Android Gesture Detectors Framework.", "Mapbox Gestures for Android uses portions of Android Support Library."),
    )

    /** SHA-256 of the official plain texts (LF line endings), so an edit or a wrong download is noticed. */
    private val licenseHashes = mapOf(
        "GPL-3.0.txt" to "3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986",
        "Apache-2.0.txt" to "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30",
        "MPL-2.0.txt" to "3f3d9e0024b1921b067d6f7f88deb4a60cbe7a78e76c64e3f1d7fc3b779b9d04",
        "LicenseRef-MapLibre-Native.txt" to "db3cc41e2c79f394a1dddd890c55c263426175029a898d5167820498ddebf152",
        "LicenseRef-MapLibre-Gestures.txt" to "e82169bcba4d61ddb2d838aa154d153517e227efb07a60668efbcc472b18773f",
    )

    private fun tsvLines(): List<List<String>> =
        File(licenseDir, "third_party.tsv").readLines().filter { it.isNotBlank() }.map { it.split('\t') }

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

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
    fun `license texts hold their distinctive lines`() {
        licenseMarkers.forEach { (file, markers) ->
            val lines = File(licenseDir, file).readLines().map { it.trim() }
            markers.forEach { marker -> assertTrue(lines.contains(marker), "$file has no line '$marker'") }
        }
    }

    @Test
    fun `license texts are the unmodified official texts`() {
        licenseHashes.forEach { (file, hash) -> assertEquals(hash, sha256(File(licenseDir, file)), file) }
        assertEquals(licenseHashes["GPL-3.0.txt"], sha256(File(RepoFiles.root, "LICENSE")), "LICENSE")
    }
}
