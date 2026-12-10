package de.lulurobb.nckalender.ui.icons

import de.lulurobb.nckalender.RepoFiles
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The icon drawables are the stroke icons of the click-dummy (9.3, AP-06): same path data, same stroke width. The test
 * reads the path table `IC` and the width table `ICW` of `klickdummy/index.html` and compares them with the XML files.
 */
class IconResourcesTest {

    private val dummy = File(RepoFiles.root, "klickdummy/index.html").readText()
    private val drawables = File(RepoFiles.root, "app/src/main/res/drawable")

    private fun iconTable(): Map<String, String> {
        val body = Regex("var IC=\\{(.*?)\\n\\};", RegexOption.DOT_MATCHES_ALL).find(dummy)!!.groupValues[1]
        return Regex("\\n\\s*([A-Za-z0-9]+):'([^']*)'").findAll("\n$body").associate { it.groupValues[1] to it.groupValues[2] }
    }

    private fun widthTable(): Map<String, String> {
        val body = Regex("var ICW=\\{(.*?)\\};").find(dummy)!!.groupValues[1]
        return Regex("([A-Za-z0-9]+):([0-9.]+)").findAll(body).associate { it.groupValues[1] to it.groupValues[2] }
    }

    private fun fileName(icon: String) = "nc_ic_" + icon.replace(Regex("([A-Z])")) { "_" + it.value.lowercase() } + ".xml"

    private fun attribute(xml: String, name: String): String =
        Regex("android:$name=\"([^\"]*)\"").find(xml)!!.groupValues[1]

    @Test
    fun `the dummy has the expected number of icons`() {
        assertTrue(iconTable().size >= 39, "icons in the dummy: ${iconTable().size}")
    }

    @Test
    fun `every icon of the dummy exists as a drawable with the same path and stroke width`() {
        val widths = widthTable()
        for ((name, path) in iconTable()) {
            val file = File(drawables, fileName(name))
            assertTrue(file.isFile, "missing drawable for icon $name: ${file.name}")
            val xml = file.readText()
            assertEquals(path, attribute(xml, "pathData"), "path of $name")
            assertEquals(widths[name] ?: "1.75", attribute(xml, "strokeWidth"), "stroke width of $name")
            assertEquals("round", attribute(xml, "strokeLineCap"))
            assertEquals("round", attribute(xml, "strokeLineJoin"))
            assertEquals("24", attribute(xml, "viewportWidth"))
        }
    }

    @Test
    fun `the bold check mark of the chips uses the check path with stroke 2_4`() {
        val xml = File(drawables, "nc_ic_check_bold.xml").readText()
        assertEquals(iconTable().getValue("check"), attribute(xml, "pathData"))
        assertEquals("2.4", attribute(xml, "strokeWidth"))
    }

    @Test
    fun `the icon files have no fill, so they are stroke icons`() {
        drawables.listFiles { file -> file.name.startsWith("nc_ic_") }.orEmpty().forEach {
            assertTrue(!it.readText().contains("fillColor"), "${it.name} has a fill")
        }
    }
}
