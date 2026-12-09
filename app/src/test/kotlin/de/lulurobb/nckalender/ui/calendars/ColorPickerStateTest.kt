package de.lulurobb.nckalender.ui.calendars

import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.text.TextRange
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import de.lulurobb.nckalender.viewlogic.color.ColorHsv
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The rules of the custom colour dialog (sliders and hex field kept in step) without any UI. */
class ColorPickerStateTest {

    private val blue = 0xFF2D6FD6.toInt()

    @Test
    fun `the initial hex equals the input`() {
        for (color in CalendarPalette.COLORS + 0xFF123456.toInt() + 0x00ABCDEF) {
            val state = ColorPickerState.of(color)
            assertEquals(ColorHsv.formatHex(color), state.hex)
            assertEquals(color or 0xFF000000.toInt(), state.color)
            assertFalse(state.hexInvalid)
        }
    }

    @Test
    fun `the sliders update the hex`() {
        var state = ColorPickerState.of(blue)
        state = state.withHue(0f).withSaturation(1f).withValue(1f)
        assertEquals("#FF0000", state.hex)
        assertEquals(0xFFFF0000.toInt(), state.color)
        state = state.withValue(0f)
        assertEquals("#000000", state.hex)
        state = state.withValue(1f).withSaturation(0f)
        assertEquals("#FFFFFF", state.hex)
        assertEquals(120f, state.withSaturation(1f).withHue(120f).hue)
        assertEquals("#00FF00", state.withSaturation(1f).withHue(120f).hex)
    }

    @Test
    fun `the hex input updates the sliders`() {
        val state = ColorPickerState.of(blue).withHex("#FF0000")
        assertEquals(0f, state.hue)
        assertEquals(1f, state.saturation)
        assertEquals(1f, state.value)
        val green = ColorPickerState.of(blue).withHex("#00FF00")
        assertEquals(120f, green.hue)
    }

    @Test
    fun `a grey hex keeps the hue, black keeps hue and saturation`() {
        val start = ColorPickerState.of(blue)
        val grey = start.withHex("#808080")
        assertEquals(start.hue, grey.hue)
        assertEquals(0f, grey.saturation)
        val black = start.withHex("#000000")
        assertEquals(start.hue, black.hue)
        assertEquals(start.saturation, black.saturation)
        assertEquals(0f, black.value)
        val white = start.withHex("#FFFFFF")
        assertEquals(start.hue, white.hue)
    }

    @Test
    fun `an invalid hex gives no colour, keeps the sliders and a valid one is found again`() {
        val start = ColorPickerState.of(blue)
        for (text in listOf("", "#", "#12", "#12345", "#GG0000")) {
            val state = start.withHex(text)
            assertNull(state.color, text)
            assertEquals(start.hue, state.hue)
            assertEquals(start.saturation, state.saturation)
            assertEquals(start.value, state.value)
            assertEquals(start.preview, state.preview, "the preview keeps the last valid colour: $text")
        }
        assertTrue(start.withHex("#12").hexInvalid)
        assertFalse(start.withHex("").hexInvalid, "an empty field shows no error")
        assertNotNull(start.withHex("#12").withHex("#123456").color)
    }

    @Test
    fun `the typed text is filtered, shortened and normalised to upper case`() {
        val state = ColorPickerState.of(blue)
        assertEquals("#2D6FD6", state.withHex("#2d6fd6").hex)
        assertEquals("#2D6FD6", state.withHex("#2d6fd6ffee").hex, "at most 7 characters")
        assertEquals("#12AB", state.withHex("#12zz AB").hex, "only # and hex digits stay")
        assertEquals("2D6FD6", state.withHex("2d6fd6").hex, "without the hash it is kept as typed")
        assertEquals(0xFF2D6FD6.toInt(), state.withHex("2d6fd6").color)
    }

    @Test
    fun `a hash is only kept at the first place and an eight digit paste takes the first six`() {
        val state = ColorPickerState.of(blue)
        assertEquals("12AB", state.withHex("12#AB").hex, "no second hash")
        assertEquals("#123456", state.withHex("#12345678").hex, "#RRGGBBAA")
        assertEquals("123456", state.withHex("12345678").hex, "RRGGBBAA")
        assertEquals(0xFF123456.toInt(), state.withHex("#12345678").color)
        assertEquals("#123456", state.withHex("##123456").hex)
    }

    @Test
    fun `the cursor follows the characters that were kept`() {
        // Typed "#12Z|34" (cursor behind the Z, which is dropped): the cursor stands behind "#12".
        assertEquals(3, ColorPickerState.cleanCursor("#12Z34", 4))
        assertEquals(3, ColorPickerState.cleanCursor("#12Z34", 3), "before the dropped character")
        assertEquals(5, ColorPickerState.cleanCursor("#12Z34", 6), "behind everything")
        assertEquals(2, ColorPickerState.cleanCursor("1#2", 3), "a hash that is not first is dropped")
        assertEquals("#1B", ColorPickerState.cleanHex("#1b"))
        assertEquals(7, ColorPickerState.cleanCursor("#12345678", 9), "cut to six digits")
        assertEquals(0, ColorPickerState.cleanCursor("", 0))
    }

    @Test
    fun `a selection range is mapped at both ends`() {
        // Typed "#1Z2|34|5": the selection covers "34"; the dropped Z before it moves both ends one place to the left.
        assertEquals(TextRange(3, 5), ColorPickerState.cleanSelection("#1Z2345", TextRange(4, 6)))
        assertEquals(TextRange(2, 2), ColorPickerState.cleanSelection("#1Z2345", TextRange(2, 2)), "a collapsed cursor stays collapsed")
        assertEquals(TextRange(0, 6), ColorPickerState.cleanSelection("#1Z2345", TextRange(0, 99)), "ends are coerced")
    }

    @Test
    fun `the confirmed colour is exactly the typed hex`() {
        // The sliders round, the hex does not: 7 digit steps of the sliders would give a neighbour colour.
        for (hex in listOf("#123457", "#FEDCBA", "#010203", "#7F7F80")) {
            assertEquals(ColorHsv.parseHex(hex), ColorPickerState.of(blue).withHex(hex).color, hex)
        }
    }

    @Test
    fun `the state survives the saver`() {
        val state = ColorPickerState.of(blue).withHex("#12AB")
        val saved = with(ColorPickerState.Saver) { SaverScope { true }.save(state) }!!
        assertEquals(state, ColorPickerState.Saver.restore(saved))
    }
}
