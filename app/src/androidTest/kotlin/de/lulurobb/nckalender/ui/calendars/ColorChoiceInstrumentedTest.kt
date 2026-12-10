package de.lulurobb.nckalender.ui.calendars

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.theme.NcTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Instrumented test of the colour choice and the custom colour dialog (KA-03), written for a device or emulator and not run in
 * the build session: the custom circle opens the dialog, "OK" is only enabled for a complete hex value and hands over exactly
 * that colour.
 */
class ColorChoiceInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theCustomCircleOpensTheDialogAndOkTakesExactlyTheTypedHex() {
        var picked: Int? = null
        rule.setContent { NcTheme(dark = false) { ColorChoice(current = 0xFF2D6FD6.toInt()) { picked = it } } }

        rule.onNodeWithContentDescription(context.getString(R.string.calsettings_color_custom)).performClick()
        // The visible label is part of the field's semantics (clearAndSetSemantics in NcTextFieldFrame): found by its description.
        rule.onNodeWithContentDescription(context.getString(R.string.colorpicker_hex)).assertExists()

        val ok = rule.onNodeWithText(context.getString(R.string.form_picker_ok))
        ok.assertIsEnabled()
        rule.onNodeWithContentDescription(context.getString(R.string.colorpicker_hex)).performTextReplacement("#12")
        ok.assertIsNotEnabled()
        rule.onNodeWithContentDescription(context.getString(R.string.colorpicker_hex)).performTextReplacement("#123457")
        ok.assertIsEnabled()
        ok.performClick()

        assertEquals(0xFF123457.toInt(), picked)
    }
}
