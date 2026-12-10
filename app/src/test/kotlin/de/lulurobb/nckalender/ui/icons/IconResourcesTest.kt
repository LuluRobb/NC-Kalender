package de.lulurobb.nckalender.ui.icons

import de.lulurobb.nckalender.RepoFiles
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The icon drawables are own stroke icons on a 24 x 24 grid (DESIGN 5, AP-06): no fill, round caps and joins, stroke
 * width 1.75 with three known exceptions. `NcIcons` and the drawables `nc_ic_*` belong together: every property has a
 * drawable and every drawable is used by a property.
 */
class IconResourcesTest {

    private val drawables = File(RepoFiles.root, "app/src/main/res/drawable")
    private val iconsSource = File(RepoFiles.root, "app/src/main/kotlin/de/lulurobb/nckalender/ui/icons/NcIcons.kt")

    /** Stroke widths that differ from the standard 1.75, by file name. */
    private val widthExceptions = mapOf(
        "nc_ic_more.xml" to "3",
        "nc_ic_cal.xml" to "1.9",
        "nc_ic_check_bold.xml" to "2.4",
    )

    private fun iconFiles(): List<File> =
        drawables.listFiles { file -> file.name.startsWith("nc_ic_") && file.name.endsWith(".xml") }.orEmpty().sortedBy { it.name }

    private fun attribute(xml: String, name: String): String? =
        Regex("android:$name=\"([^\"]*)\"").find(xml)?.groupValues?.get(1)

    /** The drawable names (without `.xml`) that `NcIcons` points to. */
    private fun usedByNcIcons(): Set<String> =
        Regex("R\\.drawable\\.(nc_ic_[a-z0-9_]+)").findAll(iconsSource.readText()).map { it.groupValues[1] }.toSet()

    @Test
    fun `there are icon drawables`() {
        assertTrue(iconFiles().size >= 39, "icon drawables: ${iconFiles().size}")
    }

    @Test
    fun `every icon is a 24 x 24 stroke icon with round caps and joins and the expected stroke width`() {
        for (file in iconFiles()) {
            val xml = file.readText()
            assertEquals("24", attribute(xml, "viewportWidth"), "viewport width of ${file.name}")
            assertEquals("24", attribute(xml, "viewportHeight"), "viewport height of ${file.name}")
            assertTrue(!attribute(xml, "pathData").isNullOrBlank(), "path data of ${file.name}")
            assertEquals("round", attribute(xml, "strokeLineCap"), "cap of ${file.name}")
            assertEquals("round", attribute(xml, "strokeLineJoin"), "join of ${file.name}")
            assertEquals(widthExceptions[file.name] ?: "1.75", attribute(xml, "strokeWidth"), "stroke width of ${file.name}")
        }
    }

    @Test
    fun `the icon files have no fill, so they are stroke icons`() {
        for (file in iconFiles()) {
            assertTrue(!file.readText().contains("fillColor"), "${file.name} has a fill")
        }
    }

    @Test
    fun `the exceptions of the stroke width name existing files`() {
        for (name in widthExceptions.keys) assertTrue(File(drawables, name).isFile, "missing $name")
    }

    @Test
    fun `every icon of NcIcons has a drawable`() {
        val existing = iconFiles().map { it.name.removeSuffix(".xml") }.toSet()
        for (name in usedByNcIcons()) assertTrue(name in existing, "NcIcons points to a missing drawable: $name")
    }

    @Test
    fun `every icon drawable is used by NcIcons`() {
        val used = usedByNcIcons()
        for (file in iconFiles()) {
            val name = file.name.removeSuffix(".xml")
            assertTrue(name in used, "$name is not used by NcIcons")
        }
    }
}
