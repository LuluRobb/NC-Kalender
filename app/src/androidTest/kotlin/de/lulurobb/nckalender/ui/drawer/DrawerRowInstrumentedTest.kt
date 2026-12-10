package de.lulurobb.nckalender.ui.drawer

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Instrumented test of one drawer calendar row (KA-02, KA-03, KA-08), written for a device or emulator and not run in the
 * build session: a tap on the row toggles the visibility, the pencil opens the calendar settings without toggling, and the
 * colour dot is no control of its own.
 */
class DrawerRowInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    // With an account, so the route is the main view and the controller pushes screens (without one the route is the setup).
    private val platform = FakeAppPlatform().apply {
        account.value = AccountView(
            server = "https://nextcloud.example.org",
            loginName = "anna",
            displayName = "Anna Muster",
            state = AccountState.ACTIVE,
        )
    }
    private val controller = AppController(platform, scope)

    private val name = "Persoenlich"

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun show(kind: CalendarKind = CalendarKind.OWN, readOnly: Boolean = false) {
        platform.calendars.value = listOf(
            CalendarInfo(
                id = CalendarId(1),
                displayName = name,
                color = 0xFF2D6FD6.toInt(),
                serverColor = 0xFF2D6FD6.toInt(),
                kind = kind,
                shareKind = if (kind == CalendarKind.SHARED) ShareKind.USER else ShareKind.NONE,
                ownerName = null,
                rights = CalendarRights(canCreate = !readOnly, canModify = !readOnly, canDelete = !readOnly),
                components = setOf(ComponentType.VEVENT),
                hidden = false,
                order = 1,
                isServerDefault = true,
            ),
        )
        val model = DrawerModel(platform, scope)
        rule.setContent {
            NcTheme(dark = false) {
                Column { DrawerContent(model, controller, onImportFile = {}) }
            }
        }
    }

    private fun isHidden(): Boolean = platform.calendars.value.single().hidden

    @Test
    fun tappingTheRowTogglesTheVisibility() {
        show()
        val row = rule.onNodeWithContentDescription(context.getString(R.string.drawer_visible_cd, name))
        row.assertIsOn()
        row.performClick()
        rule.waitForIdle()
        assertEquals(true, isHidden())
        row.assertIsOff()
    }

    @Test
    fun tappingTheRowTwiceShowsTheCalendarAgain() {
        show()
        val row = rule.onNodeWithContentDescription(context.getString(R.string.drawer_visible_cd, name))
        row.performClick()
        row.performClick()
        rule.waitForIdle()
        assertEquals(false, isHidden())
        row.assertIsOn()
    }

    @Test
    fun theNameIsReadOnceAndTheEditIconIsANodeOfItsOwn() {
        show()
        // The merged tree has the toggle node ("<name> anzeigen") and the pencil node, and no node with the plain name text.
        rule.onAllNodesWithContentDescription(context.getString(R.string.drawer_visible_cd, name)).assertCountEquals(1)
        rule.onAllNodesWithText(name).assertCountEquals(0)
        val edit = rule.onNodeWithContentDescription(context.getString(R.string.drawer_open_settings_cd, name))
        edit.assertHasClickAction()
        // A button of its own: it carries no switch state of the row.
        edit.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState))
    }

    @Test
    fun aReadOnlyRowAnnouncesItsHintWithTheToggle() {
        show(CalendarKind.SHARED, readOnly = true)
        val label = context.getString(R.string.drawer_visible_cd, name) + ", " + context.getString(R.string.drawer_read_only)
        val row = rule.onNodeWithContentDescription(label)
        row.assertIsOn()
        row.performClick()
        rule.waitForIdle()
        assertEquals(true, isHidden())
        row.assertIsOff()
        // The hint is part of the toggle announcement, not a node of its own.
        rule.onAllNodesWithText(context.getString(R.string.drawer_read_only)).assertCountEquals(0)
    }

    @Test
    fun aSubscriptionRowAnnouncesItsHintWithTheToggle() {
        show(CalendarKind.SUBSCRIPTION, readOnly = true)
        val label = context.getString(R.string.drawer_visible_cd, name) + ", " + context.getString(R.string.drawer_subscription)
        rule.onNodeWithContentDescription(label).assertIsOn()
        rule.onAllNodesWithContentDescription(context.getString(R.string.drawer_visible_cd, name)).assertCountEquals(0)
    }

    @Test
    fun theEditIconOpensTheCalendarSettingsAndDoesNotToggle() {
        show()
        rule.onNodeWithContentDescription(context.getString(R.string.drawer_open_settings_cd, name)).performClick()
        rule.waitForIdle()
        assertEquals(InAppScreen.CalendarSettings(CalendarId(1)), controller.state.value.stack.lastOrNull())
        assertEquals(false, isHidden())
    }

    @Test
    fun theColourDotIsNoControlOfItsOwn() {
        show()
        val names = context.resources.getStringArray(R.array.drawer_color_names)
        // No node of the row names a colour: the dot has no description of its own.
        rule.onAllNodes(hasContentDescription(names[0], substring = true), useUnmergedTree = true).assertCountEquals(0)
        rule.onAllNodesWithContentDescription(context.getString(R.string.calsettings_color_custom), useUnmergedTree = true)
            .assertCountEquals(0)
    }
}
