package de.lulurobb.nckalender.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.ui.theme.NcTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Instrumented test of the select row (DESIGN 5), written for a device or emulator: the row is one drop-down control
 * with its value, a tap shows all options as a radio group with exactly one selected, picking calls the callback once
 * and closes the menu, re-picking the current value changes nothing, Back closes without a change, and a disabled row
 * does not open.
 */
class SelectRowInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private val options = listOf("Montag", "Samstag", "Sonntag")
    private val picks = mutableListOf<String>()

    private fun show(enabled: Boolean = true, start: String = "Montag") {
        rule.setContent {
            NcTheme(dark = false) {
                var selected by remember { mutableStateOf(start) }
                NcSelectRow(
                    title = "Wochenbeginn",
                    options = options,
                    selected = selected,
                    optionText = { it },
                    onSelect = {
                        picks += it
                        selected = it
                    },
                    enabled = enabled,
                )
            }
        }
    }

    private val isDropDown = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList)
    private val isRadio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    @Test
    fun theRowIsADropDownThatShowsTheCurrentValue() {
        show()
        rule.onNode(isDropDown).assert(hasText("Wochenbeginn")).assert(hasText("Montag"))
        // The menu is closed: no option is a radio button yet.
        rule.onAllNodes(isRadio).assertCountEquals(0)
    }

    @Test
    fun aTapShowsAllOptionsWithExactlyOneSelected() {
        show()
        rule.onNode(isDropDown).performClick()
        rule.onAllNodes(isRadio).assertCountEquals(options.size)
        rule.onAllNodes(isRadio and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).assertCountEquals(1)
        rule.onNode(isRadio and hasText("Montag")).assertIsSelected()
        rule.onNode(isRadio and hasText("Sonntag")).assertIsNotSelected()
    }

    @Test
    fun pickingAnOptionCallsOnSelectOnceAndClosesTheMenu() {
        show()
        rule.onNode(isDropDown).performClick()
        rule.onNode(isRadio and hasText("Sonntag")).performClick()
        rule.waitForIdle()
        assertEquals(listOf("Sonntag"), picks)
        rule.onAllNodes(isRadio).assertCountEquals(0)
        rule.onNode(isDropDown).assert(hasText("Sonntag"))
    }

    @Test
    fun pickingTheCurrentValueAgainClosesWithoutACall() {
        show()
        rule.onNode(isDropDown).performClick()
        rule.onNode(isRadio and hasText("Montag")).performClick()
        rule.waitForIdle()
        assertEquals(emptyList<String>(), picks)
        rule.onAllNodes(isRadio).assertCountEquals(0)
    }

    @Test
    fun backClosesTheMenuWithoutAChange() {
        show()
        rule.onNode(isDropDown).performClick()
        rule.onAllNodes(isRadio).assertCountEquals(options.size)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitForIdle()
        rule.onAllNodes(isRadio).assertCountEquals(0)
        assertEquals(emptyList<String>(), picks)
        rule.onNodeWithText("Montag").assertExists()
    }

    @Test
    fun aDisabledRowDoesNotOpen() {
        show(enabled = false)
        rule.onNode(isDropDown).performClick()
        rule.onAllNodes(isRadio).assertCountEquals(0)
        assertEquals(emptyList<String>(), picks)
    }
}
