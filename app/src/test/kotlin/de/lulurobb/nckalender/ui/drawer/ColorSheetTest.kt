package de.lulurobb.nckalender.ui.drawer

import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ColorSheetTest {

    @Test
    fun `a palette colour is found by index`() {
        CalendarPalette.COLORS.forEachIndexed { index, color -> assertEquals(index, paletteIndexOf(color)) }
    }

    @Test
    fun `the alpha channel does not matter for a palette colour`() {
        assertEquals(0, paletteIndexOf(0x002D6FD6))
        assertTrue(sameColor(0xFF2D6FD6.toInt(), 0x802D6FD6.toInt()))
        assertFalse(sameColor(0xFF2D6FD6.toInt(), 0xFF2D6FD7.toInt()))
    }

    @Test
    fun `a colour of the server outside the palette is offered first`() {
        val server = 0xFFFF0000.toInt()
        assertNull(paletteIndexOf(server))
        assertEquals(listOf(server) + CalendarPalette.COLORS, colorOptions(server))
    }

    @Test
    fun `a palette colour as current colour adds no extra circle`() {
        assertEquals(CalendarPalette.COLORS, colorOptions(CalendarPalette.COLORS[3]))
    }

    @Test
    fun `there is a name for every palette colour`() {
        // The sheet and the row description read the names by the palette index (res/values/strings_drawer.xml).
        val xml = java.io.File(de.lulurobb.nckalender.RepoFiles.root, "app/src/main/res/values/strings_drawer.xml").readText()
        val block = Regex("<string-array name=\"drawer_color_names\">(.*?)</string-array>", RegexOption.DOT_MATCHES_ALL).find(xml)!!.groupValues[1]
        val items = Regex("<item>(.*?)</item>").findAll(block).map { it.groupValues[1] }.toList()
        assertEquals(CalendarPalette.COLORS.size, items.size)
        assertEquals(items.size, items.toSet().size)
    }
}
