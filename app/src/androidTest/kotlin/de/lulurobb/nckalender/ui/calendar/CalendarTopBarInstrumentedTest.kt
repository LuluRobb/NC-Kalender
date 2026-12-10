package de.lulurobb.nckalender.ui.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/**
 * Instrumented test of the top bar of the main view (AN-17, GE-08), written for a device or emulator: the plus button sits
 * at the right end after "Heute", is at least 48 dp big and calls `onAdd`. The longest title ("Dezember 2026 - KW 50" of the
 * week view) fits on a 360 dp wide screen between the menu icon and "Heute" without overlap and without an ellipsis; on
 * narrower screens, with a larger font scale and in a right to left layout it never overlaps a symbol (an ellipsis is the
 * allowed last resort there). A short title stays at the centre of the bar, also without actions (as the bars of the
 * sub screens). The texts of the buttons come from the string resources.
 */
class CalendarTopBarInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private var added = 0

    private val longTitle = CalendarTitleText("Dezember 2026", "KW 50")

    private fun show(
        width: Dp = 360.dp,
        fontScale: Float = 1f,
        rtl: Boolean = false,
        title: CalendarTitleText = longTitle,
    ) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                NcTheme(dark = false) {
                    // The box stands at the left edge of the test window; only the content inside it is mirrored.
                    Box(Modifier.width(width).height(480.dp)) {
                        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                            CalendarScreen(
                                title = title,
                                todayHighlighted = false,
                                selectedView = 1,
                                syncHint = null,
                                onMenu = {},
                                onToday = {},
                                onSelectView = {},
                                onSyncHint = {},
                                onAdd = { added++ },
                            ) {}
                        }
                    }
                }
            }
        }
    }

    private fun titleNode(): SemanticsNodeInteraction = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

    private fun description(id: Int) = rule.onNodeWithContentDescription(context.getString(id))

    private fun overflows(node: SemanticsNodeInteraction): Boolean {
        val results = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        assertTrue("the title reports its layout", results.isNotEmpty())
        return results.first().hasVisualOverflow
    }

    private fun overlap(a: DpRect, b: DpRect): Boolean = a.left < b.right && b.left < a.right

    /** The title, "Heute", "+" and the menu icon do not overlap each other and stay inside the [width] of the screen. */
    private fun assertNoOverlap(width: Dp) {
        val title = titleNode().getBoundsInRoot()
        val menu = description(R.string.cd_menu).getBoundsInRoot()
        val today = rule.onNodeWithText(context.getString(R.string.action_today)).getBoundsInRoot()
        val plus = description(R.string.cd_add).getBoundsInRoot()
        assertFalse("title overlaps the menu: $title, $menu", overlap(title, menu))
        assertFalse("title overlaps Heute: $title, $today", overlap(title, today))
        assertFalse("title overlaps the plus button: $title, $plus", overlap(title, plus))
        assertFalse("Heute overlaps the plus button: $today, $plus", overlap(today, plus))
        for (bounds in listOf(title, menu, today, plus)) {
            assertTrue("inside the screen: $bounds", bounds.left >= 0.dp && bounds.right <= width)
        }
    }

    @Test
    fun the_plus_button_is_big_enough_and_calls_onAdd() {
        show()
        val plus = description(R.string.cd_add)
        plus.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        plus.performClick()
        assertEquals(1, added)
    }

    @Test
    fun the_plus_button_stands_right_of_Heute() {
        show()
        val today = rule.onNodeWithText(context.getString(R.string.action_today)).getBoundsInRoot()
        val plus = description(R.string.cd_add).getBoundsInRoot()
        assertTrue("plus right of Heute: $today, $plus", plus.left >= today.right)
        assertTrue("plus inside the 360 dp wide screen: $plus", plus.right <= 360.dp)
    }

    @Test
    fun the_longest_title_fits_between_menu_and_Heute_without_ellipsis() {
        show()
        val menu = description(R.string.cd_menu).getBoundsInRoot()
        val today = rule.onNodeWithText(context.getString(R.string.action_today)).getBoundsInRoot()
        val bounds = titleNode().getBoundsInRoot()
        assertTrue("title right of the menu: $bounds, $menu", bounds.left >= menu.right)
        assertTrue("title left of Heute: $bounds, $today", bounds.right <= today.left)
        assertFalse("the title is not cut off", overflows(titleNode()))
    }

    @Test
    fun on_a_320_dp_screen_the_longest_title_does_not_overlap() {
        show(width = 320.dp)
        assertNoOverlap(320.dp)
        description(R.string.cd_add).assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun with_font_scale_1_3_nothing_overlaps() {
        show(fontScale = 1.3f)
        assertNoOverlap(360.dp)
    }

    @Test
    fun with_font_scale_2_nothing_overlaps_and_the_plus_button_stays_reachable() {
        show(fontScale = 2f)
        assertNoOverlap(360.dp)
        description(R.string.cd_add).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        description(R.string.cd_add).performClick()
        assertEquals(1, added)
    }

    @Test
    fun in_a_right_to_left_layout_the_bar_is_mirrored_and_nothing_overlaps() {
        show(rtl = true)
        assertNoOverlap(360.dp)
        val menu = description(R.string.cd_menu).getBoundsInRoot()
        val plus = description(R.string.cd_add).getBoundsInRoot()
        assertTrue("the menu icon is at the right edge: $menu", menu.left > plus.left)
        assertFalse("the title is not cut off", overflows(titleNode()))
    }

    @Test
    fun a_short_title_stays_at_the_centre_of_the_bar() {
        show(title = CalendarTitleText("Mai 2026", null))
        val bounds = titleNode().getBoundsInRoot()
        // The row of the bar has 4 dp padding at the start and 8 dp at the end: its centre is at 178 dp.
        val centre = (bounds.left + bounds.right) / 2
        assertTrue("centred: $bounds", abs((centre - 178.dp).value) <= 2f)
        assertFalse("the title is not cut off", overflows(titleNode()))
    }

    @Test
    fun a_bar_with_a_back_arrow_and_no_actions_centres_its_title() {
        rule.setContent {
            NcTheme(dark = false) {
                Box(Modifier.width(360.dp).height(200.dp)) {
                    NcTopBar(
                        title = "Einstellungen",
                        navigation = NavAction(NcIcons.Back, "Zurueck", {}),
                    )
                }
            }
        }
        val bounds = titleNode().getBoundsInRoot()
        val centre = (bounds.left + bounds.right) / 2
        assertTrue("centred: $bounds", abs((centre - 178.dp).value) <= 2f)
        assertFalse("the title is not cut off", overflows(titleNode()))
    }
}
