package de.lulurobb.nckalender.ui.settings

import de.lulurobb.nckalender.RepoFiles
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The licenses page data (10.5): the list from `third_party.tsv`, every entry resolvable to a license text, the reflow of the texts. */
@OptIn(ExperimentalCoroutinesApi::class)
class LicensesModelTest {

    private val dir = File(RepoFiles.root, "app/src/main/assets/licenses")

    /** The assets of the repository, read from the files like the app reads them from the APK. */
    private val files = object : LicenseSource {
        override fun readList(): String = File(dir, "third_party.tsv").readText(Charsets.UTF_8)
        override fun readText(spdx: String): String? = File(dir, "$spdx.txt").takeIf { it.isFile }?.readText(Charsets.UTF_8)
    }

    private fun model(source: LicenseSource = files, dispatcher: kotlinx.coroutines.CoroutineDispatcher = UnconfinedTestDispatcher()) =
        LicensesModel(source, "NC Kalender", dispatcher)

    // ---- Parsing ----

    @Test
    fun `parse reads name, licenses and address and sorts by name`() {
        val tsv = """
            b.*:*	Zeta	Apache-2.0	https://example.org/zeta
            a.*:*	alpha	MPL-2.0	https://example.org/alpha
            c.*:*	Beta	Apache-2.0	https://example.org/beta
        """.trimIndent()
        val entries = LicenseCatalog.parse(tsv)
        assertEquals(listOf("alpha", "Beta", "Zeta"), entries.map { it.name })
        assertEquals(listOf("alpha", "beta", "zeta"), entries.map { it.id })
        assertEquals(listOf("MPL-2.0"), entries[0].licenses)
        assertEquals("https://example.org/beta", entries[1].url)
    }

    @Test
    fun `lines with the same name are one entry and license lists are split`() {
        val tsv = "x:*\tOkHttp\tApache-2.0\thttps://example.org/a\ny:*\tOkHttp\tMPL-2.0, Apache-2.0\thttps://example.org/b"
        val entry = LicenseCatalog.parse(tsv).single()
        assertEquals(listOf("Apache-2.0", "MPL-2.0"), entry.licenses)
        assertEquals("https://example.org/a", entry.url)
    }

    @Test
    fun `broken lines are skipped and blank lines ignored`() {
        val tsv = "only\tthree\tcolumns\n\n \nx:*\t\tApache-2.0\thttps://example.org\ny:*\tName\t \thttps://example.org\nz:*\tOk\tApache-2.0\thttps://example.org"
        assertEquals(listOf("Ok"), LicenseCatalog.parse(tsv).map { it.name })
    }

    @Test
    fun `ids are unique and never the id of the app`() {
        val tsv = "a:*\tFoo Bar\tApache-2.0\thttps://example.org\nb:*\tfoo-bar!\tApache-2.0\thttps://example.org\nc:*\tApp\tApache-2.0\thttps://example.org\nd:*\t***\tApache-2.0\thttps://example.org"
        val ids = LicenseCatalog.parse(tsv).map { it.id }
        assertEquals(ids.size, ids.toSet().size, "$ids")
        assertFalse(LicenseCatalog.APP_ID in ids)
        assertTrue(ids.all { Regex("[a-z0-9-]+").matches(it) }, "$ids")
    }

    @Test
    fun `an empty file gives an empty list`() {
        assertTrue(LicenseCatalog.parse("").isEmpty())
    }

    @Test
    fun `the app entry is GPL and has no address`() {
        val app = LicenseCatalog.appEntry("NC Kalender")
        assertEquals(LicenseCatalog.APP_ID, app.id)
        assertEquals(listOf("GPL-3.0"), app.licenses)
        assertNull(app.url)
    }

    // ---- The real list ----

    @Test
    fun `the real list has an entry for every line and all names are unique`() = runTest(UnconfinedTestDispatcher()) {
        val state = model().list()
        val ready = state as LicenseListState.Ready
        val names = files.readList().lines().filter { it.isNotBlank() }.map { it.split('\t')[1] }.toSet()
        assertEquals(names, ready.libraries.map { it.name }.toSet())
        assertEquals(ready.libraries.size, ready.libraries.map { it.id }.toSet().size)
        assertEquals("NC Kalender", ready.app.name)
        assertTrue(ready.libraries.any { it.name == "OkHttp Public Suffix List" && it.licenses == listOf("MPL-2.0") })
    }

    @Test
    fun `every entry resolves to license texts that exist and have content`() = runTest(UnconfinedTestDispatcher()) {
        val model = model()
        val ready = model.list() as LicenseListState.Ready
        for (entry in listOf(ready.app) + ready.libraries) {
            val detail = model.detail(entry.id)
            val loaded = detail as? LicenseDetailState.Ready ?: error("${entry.id}: $detail")
            assertEquals(entry.licenses, loaded.texts.map { it.spdx }, entry.id)
            for (part in loaded.texts) {
                assertFalse(part.missing, "${entry.id}: no text for ${part.spdx}")
                // The shortest real text (MapLibre Gestures, a BSD 2-Clause text with two short notices) has 17 blocks.
                assertTrue(part.blocks.size > 10, "${entry.id}: ${part.spdx} has ${part.blocks.size} blocks")
            }
        }
    }

    @Test
    fun `every license has a display name`() {
        val spdx = files.readList().lines().filter { it.isNotBlank() }.flatMap { it.split('\t')[2].split(',').map(String::trim) } + LicenseCatalog.APP_LICENSE
        for (id in spdx.toSet()) assertNotNull(licenseNameRes(id), "no display name for $id")
    }

    @Test
    fun `the MPL text of the public suffix list is in the detail`() = runTest(UnconfinedTestDispatcher()) {
        val detail = model().detail("okhttp-public-suffix-list") as LicenseDetailState.Ready
        assertEquals("OkHttp Public Suffix List", detail.entry.name)
        val text = detail.texts.single().blocks.joinToString("\n") { it.text }
        assertTrue("Mozilla Public License Version 2.0" in text)
        assertTrue("Exhibit A - Source Code Form License Notice" in text)
        assertTrue("Incompatible With Secondary Licenses" in text)
    }

    @Test
    fun `the GPL text of the app is in the detail`() = runTest(UnconfinedTestDispatcher()) {
        val detail = model().detail(LicenseCatalog.APP_ID) as LicenseDetailState.Ready
        val text = detail.texts.single().blocks.joinToString("\n") { it.text }
        assertTrue("GNU GENERAL PUBLIC LICENSE" in text)
        assertTrue("END OF TERMS AND CONDITIONS" in text)
    }

    @Test
    fun `an unknown id is not found`() = runTest(UnconfinedTestDispatcher()) {
        assertEquals(LicenseDetailState.NotFound, model().detail("does-not-exist"))
    }

    // ---- Failures ----

    @Test
    fun `an unreadable list gives Failed`() = runTest(UnconfinedTestDispatcher()) {
        val broken = object : LicenseSource {
            override fun readList(): String = throw java.io.IOException("gone")
            override fun readText(spdx: String): String? = null
        }
        val model = model(broken)
        assertEquals(LicenseListState.Failed, model.list())
        assertEquals(LicenseDetailState.Failed, model.detail("x"))
    }

    @Test
    fun `a missing text is reported and the page still opens`() = runTest(UnconfinedTestDispatcher()) {
        val source = object : LicenseSource {
            override fun readList(): String = "x:*\tLib\tApache-2.0, MPL-2.0\thttps://example.org"
            override fun readText(spdx: String): String? = if (spdx == "MPL-2.0") "Only paragraph." else null
        }
        val detail = model(source).detail("lib") as LicenseDetailState.Ready
        assertTrue(detail.texts[0].missing)
        assertTrue(detail.texts[0].blocks.isEmpty())
        assertFalse(detail.texts[1].missing)
        assertEquals(listOf("Only paragraph."), detail.texts[1].blocks.map { it.text })
    }

    @Test
    fun `an unreadable text gives Failed for the detail`() = runTest(UnconfinedTestDispatcher()) {
        val source = object : LicenseSource {
            override fun readList(): String = "x:*\tLib\tApache-2.0\thttps://example.org"
            override fun readText(spdx: String): String? = throw java.io.IOException("gone")
        }
        val model = model(source)
        assertTrue(model.list() is LicenseListState.Ready)
        assertEquals(LicenseDetailState.Failed, model.detail("lib"))
    }

    @Test
    fun `the list is read once`() = runTest(UnconfinedTestDispatcher()) {
        var reads = 0
        val source = object : LicenseSource {
            override fun readList(): String { reads++; return "x:*\tLib\tApache-2.0\thttps://example.org" }
            override fun readText(spdx: String): String? = "t"
        }
        val model = model(source)
        model.list()
        model.detail("lib")
        model.detail("app")
        assertEquals(1, reads)
    }

    // ---- Reflow of the texts ----

    @Test
    fun `hard wrapped lines of a paragraph are joined`() {
        val text = """
            This is a long line of a license text that was wrapped at about seventy chars
            and continues here on the next line of the same paragraph.

            Second paragraph.
        """.trimIndent()
        val blocks = licenseBlocks(text)
        assertEquals(2, blocks.size)
        assertEquals(
            "This is a long line of a license text that was wrapped at about seventy chars and continues here on the next line of the same paragraph.",
            blocks[0].text,
        )
        assertEquals("Second paragraph.", blocks[1].text)
    }

    @Test
    fun `a short line stays a line of its own`() {
        val blocks = licenseBlocks("1.1. \"Contributor\"\n    means each individual or legal entity that creates, contributes to\n    the creation of, or owns Covered Software.")
        assertEquals(1, blocks.size)
        assertEquals("1.1. \"Contributor\"\nmeans each individual or legal entity that creates, contributes to the creation of, or owns Covered Software.", blocks[0].text)
    }

    @Test
    fun `indentation becomes a level and far indented first lines are centred`() {
        val blocks = licenseBlocks("plain\n\n    indented once\n\n        indented twice\n\n                    GNU GENERAL PUBLIC LICENSE")
        assertEquals(listOf(0, 1, 2, 0), blocks.map { it.indent })
        assertEquals(listOf(false, false, false, true), blocks.map { it.centered })
        assertEquals("GNU GENERAL PUBLIC LICENSE", blocks.last().text)
    }

    @Test
    fun `the indentation level is capped at three`() {
        val twelve = licenseBlocks(" ".repeat(12) + "text").single()
        assertEquals(3, twelve.indent)
        assertFalse(twelve.centered)
        assertEquals(0, licenseBlocks(" ".repeat(16) + "text").single().indent)
    }

    @Test
    fun `rule lines of equals signs and dashes are dropped`() {
        val blocks = licenseBlocks("Mozilla Public License Version 2.0\n==================================\n\n1. Definitions\n--------------\n")
        assertEquals(listOf("Mozilla Public License Version 2.0", "1. Definitions"), blocks.map { it.text })
    }

    @Test
    fun `windows line breaks and blank runs make no empty blocks`() {
        val blocks = licenseBlocks("One.\r\n\r\n\r\n\r\nTwo.\r\n")
        assertEquals(listOf("One.", "Two."), blocks.map { it.text })
        assertTrue(licenseBlocks("").isEmpty())
        assertTrue(licenseBlocks("\n\n  \n").isEmpty())
    }
}
