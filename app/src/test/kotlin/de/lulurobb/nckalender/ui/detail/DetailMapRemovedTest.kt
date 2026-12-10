package de.lulurobb.nckalender.ui.detail

import de.lulurobb.nckalender.RepoFiles
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * TE-03: the map belongs to the form only. The detail view shows the location as text and has no map button, and the old
 * external maps app link (a `geo:` intent) no longer exists anywhere in the production sources. A cheap source check. The
 * scheme is written in two parts so that this test does not find itself.
 */
class DetailMapRemovedTest {

    private val mainDir = File(RepoFiles.root, "app/src/main")

    private val geoScheme = "geo" + ":"

    private fun kotlinFiles(dir: File): List<File> =
        dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun `the detail package has no map button, no maps link and no geo address`() {
        val dir = File(mainDir, "kotlin/de/lulurobb/nckalender/ui/detail")
        val files = kotlinFiles(dir)
        assertTrue(files.isNotEmpty(), "no sources found in $dir")
        val offences = files.flatMap { file ->
            val text = file.readText()
            listOf("onOpenMap", "MapLinks", geoScheme).filter { it in text }.map { "${file.name}: $it" }
        }
        assertEquals(emptyList(), offences)
    }

    @Test
    fun `no production source uses the geo scheme for an external maps app`() {
        val files = kotlinFiles(File(mainDir, "kotlin"))
        assertTrue(files.size > 100, "too few sources found: ${files.size}")
        // Any "geo:" address, not only the one with a position: geo:0,0?q=..., geo:49.4,8.7 and the like.
        val offences = files.filter { geoScheme in it.readText() }.map { it.name }
        assertEquals(emptyList(), offences)
        assertTrue(!File(mainDir, "kotlin/de/lulurobb/nckalender/ui/form/MapLinks.kt").exists())
        // The manifest does not ask for a maps app either (queries entry with the geo scheme).
        assertTrue("scheme=\"geo\"" !in File(mainDir, "AndroidManifest.xml").readText())
    }

    @Test
    fun `the strings of the old map buttons are gone`() {
        val offences = File(mainDir, "res").walkTopDown()
            .filter { it.isFile && it.name.startsWith("strings") && it.extension == "xml" }
            .filter { file -> file.readText().let { "detail_map_open" in it || "detail_map_missing" in it || "form_map_open" in it } }
            .map { it.name }
            .toList()
        assertEquals(emptyList(), offences)
    }
}
