package de.lulurobb.nckalender.ui.calendar.week

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import de.lulurobb.nckalender.viewlogic.color.ColorMath
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * The text colour of a week block depends only on the calendar colour (DA-06): every block of one colour gets the same
 * ink, whatever lane, state or page it is drawn in. Review finding of 09.12.2026: the orange `#E07A1F` looked white
 * in one block and dark in another.
 */
class BlockColorsTest {
    private val white = Color.White.toArgb()

    @Test
    fun `the orange of the palette gets the dark ink in every block`() {
        val orange = 0xFFE07A1F.toInt()
        val first = BlockColors.of(orange, past = false, surface = white, fade = 0.35)
        val second = BlockColors.of(orange, past = false, surface = Color(0xFF121212).toArgb(), fade = 0.35)
        assertEquals(ColorMath.INK_DARK, first.text.toArgb())
        assertEquals(first.text, second.text)
    }

    @Test
    fun `every palette colour uses the ink of ColorMath for text, lines and hatching`() {
        for (color in CalendarPalette.COLORS) {
            val ink = Color(ColorMath.inkFor(color))
            val block = BlockColors.of(color, past = false, surface = white, fade = 0.35)
            assertEquals(ink, block.text, "text of ${Integer.toHexString(color)}")
            assertEquals(ink.copy(alpha = 0.30f), block.line)
            assertEquals(ink.copy(alpha = 0.18f), block.hatch)
        }
    }

    @Test
    fun `a past block fades the same ink, it does not switch to the other one`() {
        for (color in CalendarPalette.COLORS) {
            val ink = ColorMath.inkFor(color)
            val past = BlockColors.of(color, past = true, surface = white, fade = 0.35)
            assertEquals(ColorMath.fadePast(ink, white, 0.35), past.text.toArgb())
        }
    }
}
