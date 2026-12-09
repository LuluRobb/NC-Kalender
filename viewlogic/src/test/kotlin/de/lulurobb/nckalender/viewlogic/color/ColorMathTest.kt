package de.lulurobb.nckalender.viewlogic.color

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ColorMathTest {

    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    /** Ink the click-dummy `inkFor()` gives for the palette, in palette order. */
    private val dummyInk = listOf(
        ColorMath.INK_LIGHT, ColorMath.INK_LIGHT, ColorMath.INK_DARK, ColorMath.INK_LIGHT,
        ColorMath.INK_LIGHT, ColorMath.INK_LIGHT, ColorMath.INK_LIGHT, ColorMath.INK_LIGHT,
    )

    @Test
    fun `DA-06 inkFor matches the click-dummy for every palette colour`() {
        assertEquals(8, CalendarPalette.COLORS.size)
        assertEquals(dummyInk, CalendarPalette.COLORS.map { ColorMath.inkFor(it) })
    }

    @Test
    fun `DA-06 the ink has at least 4,5 to 1 on every palette colour`() {
        for (color in CalendarPalette.COLORS) {
            val ratio = ColorMath.contrastRatio(ColorMath.inkFor(color), color)
            assertTrue(ratio >= 4.5, "contrast $ratio on ${Integer.toHexString(color)}")
        }
    }

    @Test
    fun `DA-06 the ink is the better of the two over the whole colour cube and never below 4,1 to 1`() {
        val steps = listOf(0, 32, 64, 96, 128, 160, 192, 224, 255)
        for (r in steps) for (g in steps) for (b in steps) {
            val color = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            val chosen = ColorMath.contrastRatio(ColorMath.inkFor(color), color)
            val other = ColorMath.contrastRatio(if (ColorMath.inkFor(color) == ColorMath.INK_LIGHT) ColorMath.INK_DARK else ColorMath.INK_LIGHT, color)
            assertTrue(chosen >= other, "rgb($r,$g,$b)")
            assertTrue(chosen >= 4.1, "rgb($r,$g,$b) has contrast $chosen")
        }
    }

    @Test
    fun `DA-06 ink on black is white and on white is dark and on yellow dark`() {
        assertEquals(ColorMath.INK_LIGHT, ColorMath.inkFor(black))
        assertEquals(ColorMath.INK_DARK, ColorMath.inkFor(white))
        assertEquals(ColorMath.INK_DARK, ColorMath.inkFor(0xFFFFEB3B.toInt()))
        assertEquals(ColorMath.INK_LIGHT, ColorMath.inkFor(0xFF1B3A6B.toInt()))
    }

    @Test
    fun `contrast of black and white is 21 to 1 and symmetric`() {
        assertEquals(21.0, ColorMath.contrastRatio(black, white), 1e-9)
        assertEquals(ColorMath.contrastRatio(black, white), ColorMath.contrastRatio(white, black), 1e-12)
        assertEquals(1.0, ColorMath.contrastRatio(white, white), 1e-12)
    }

    @Test
    fun `luminance of the primaries after WCAG`() {
        assertEquals(0.2126, ColorMath.relativeLuminance(0xFFFF0000.toInt()), 1e-9)
        assertEquals(0.7152, ColorMath.relativeLuminance(0xFF00FF00.toInt()), 1e-9)
        assertEquals(0.0722, ColorMath.relativeLuminance(0xFF0000FF.toInt()), 1e-9)
    }

    @Test
    fun `AN-15 past events are mixed 35 percent towards the surface`() {
        // 65 % of 0x00 plus 35 % of 0xFF is 89 (89.25), 65 % of 0xFF plus 35 % of 0 is 166 (165.75)
        assertEquals(0xFF595959.toInt(), ColorMath.fadePast(black, white))
        assertEquals(0xFFA6A6A6.toInt(), ColorMath.fadePast(white, black))
        assertEquals(0xFF2D6FD6.toInt(), ColorMath.fadePast(0xFF2D6FD6.toInt(), 0xFF2D6FD6.toInt()))
    }

    @Test
    fun `mix covers the ends and clamps the fraction`() {
        assertEquals(black, ColorMath.mix(black, white, 0.0))
        assertEquals(white, ColorMath.mix(black, white, 1.0))
        assertEquals(white, ColorMath.mix(black, white, 7.0))
        assertEquals(0xFF808080.toInt(), ColorMath.mix(black, white, 0.5))
        assertEquals(0x80FFFFFF.toInt(), ColorMath.mix(white, 0x00FFFFFF, 0.5))
    }

    @Test
    fun `palette colour wraps around`() {
        assertEquals(CalendarPalette.COLORS[0], CalendarPalette.colorAt(8))
        assertEquals(CalendarPalette.COLORS[7], CalendarPalette.colorAt(-1))
    }
}
