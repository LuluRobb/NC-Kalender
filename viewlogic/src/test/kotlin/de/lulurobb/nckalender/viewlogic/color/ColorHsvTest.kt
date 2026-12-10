package de.lulurobb.nckalender.viewlogic.color

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ColorHsvTest {

    private fun assertClose(expected: Int, actual: Int, message: String) {
        for (shift in intArrayOf(16, 8, 0)) {
            val d = abs(((expected shr shift) and 0xFF) - ((actual shr shift) and 0xFF))
            assertTrue(d <= 1, "$message: ${ColorHsv.formatHex(expected)} became ${ColorHsv.formatHex(actual)}")
        }
        assertEquals(0xFF, actual ushr 24)
    }

    private fun roundTrip(argb: Int) {
        val hsv = ColorHsv.toHsv(argb)
        assertClose(argb, ColorHsv.fromHsv(hsv[0], hsv[1], hsv[2]), "round trip")
    }

    @Test
    fun `the palette survives the round trip`() {
        for (color in CalendarPalette.COLORS) roundTrip(color)
    }

    @Test
    fun `random colours survive the round trip`() {
        val random = Random(42)
        repeat(5000) { roundTrip((0xFF shl 24) or random.nextInt(0x1000000)) }
    }

    @Test
    fun `black white and greys have no saturation`() {
        val black = ColorHsv.toHsv(0xFF000000.toInt())
        assertEquals(0f, black[1]); assertEquals(0f, black[2])
        val white = ColorHsv.toHsv(0xFFFFFFFF.toInt())
        assertEquals(0f, white[1]); assertEquals(1f, white[2])
        val grey = ColorHsv.toHsv(0xFF808080.toInt())
        assertEquals(0f, grey[0]); assertEquals(0f, grey[1])
        assertEquals(0xFF000000.toInt(), ColorHsv.fromHsv(200f, 0.5f, 0f))
        assertEquals(0xFFFFFFFF.toInt(), ColorHsv.fromHsv(200f, 0f, 1f))
    }

    @Test
    fun `primaries have the known hues`() {
        assertEquals(0f, ColorHsv.toHsv(0xFFFF0000.toInt())[0])
        assertEquals(120f, ColorHsv.toHsv(0xFF00FF00.toInt())[0])
        assertEquals(240f, ColorHsv.toHsv(0xFF0000FF.toInt())[0])
        assertEquals(0xFFFF0000.toInt(), ColorHsv.fromHsv(360f, 1f, 1f))
        assertEquals(0xFF00FF00.toInt(), ColorHsv.fromHsv(120f, 1f, 1f))
    }

    @Test
    fun `hex parsing accepts exactly six digits with an optional hash`() {
        assertEquals(0xFF2D6FD6.toInt(), ColorHsv.parseHex("#2D6FD6"))
        assertEquals(0xFF2D6FD6.toInt(), ColorHsv.parseHex("2d6fd6"))
        assertEquals(0xFF2D6FD6.toInt(), ColorHsv.parseHex("  #2d6Fd6 "))
        assertNull(ColorHsv.parseHex(""))
        assertNull(ColorHsv.parseHex("#"))
        assertNull(ColorHsv.parseHex("#FFF"))
        assertNull(ColorHsv.parseHex("#FFFFFFFF"))
        assertNull(ColorHsv.parseHex("#12345"))
        assertNull(ColorHsv.parseHex("#1234567"))
        assertNull(ColorHsv.parseHex("#GGGGGG"))
        assertNull(ColorHsv.parseHex("##123456"))
        assertNull(ColorHsv.parseHex("#+12345"))
        assertNull(ColorHsv.parseHex("#-12345"))
    }

    @Test
    fun `hex formatting is upper case with six digits`() {
        assertEquals("#2D6FD6", ColorHsv.formatHex(0xFF2D6FD6.toInt()))
        assertEquals("#000000", ColorHsv.formatHex(0xFF000000.toInt()))
        assertEquals("#00000A", ColorHsv.formatHex(0x0000000A))
        assertEquals("#FFFFFF", ColorHsv.formatHex(0xFFFFFFFF.toInt()))
    }
}
