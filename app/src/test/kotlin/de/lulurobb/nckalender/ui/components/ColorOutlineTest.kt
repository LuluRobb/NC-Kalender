package de.lulurobb.nckalender.ui.components

import de.lulurobb.nckalender.ui.theme.AccentPalette
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ColorOutlineTest {

    private val lightBg = AccentPalette.BG_LIGHT
    private val darkBg = AccentPalette.BG_DARK

    @Test
    fun `light colours on a light page and dark colours on a dark page need an outline`() {
        assertTrue(needsColorOutline(0xFFFFFFFF.toInt(), lightBg))
        assertTrue(needsColorOutline(0xFFFFEB3B.toInt(), lightBg), "yellow")
        assertTrue(needsColorOutline(0xFF121212.toInt(), darkBg))
        assertTrue(needsColorOutline(0xFF1B1B2F.toInt(), darkBg))
    }

    @Test
    fun `the palette colours stand out on both pages without an outline`() {
        for (color in CalendarPalette.COLORS) {
            assertFalse(needsColorOutline(color, lightBg), "light ${Integer.toHexString(color)}")
            assertFalse(needsColorOutline(color, darkBg), "dark ${Integer.toHexString(color)}")
        }
    }
}
