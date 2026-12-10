package de.lulurobb.nckalender.ui.settings

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/**
 * Instrumented test of the settings navigation and of the select rows on the pages, written for a device or emulator:
 * the root has the "Berechtigungen" row, a tap opens the page and back returns to the root, "Erinnerungen" has no
 * permission rows and only a hint that leads to "Berechtigungen" when one is missing, and picking a value in a select
 * menu writes the setting and updates the value the root shows. It runs the real settings routes on a [FakeAppPlatform]
 * and an [AppController], without system settings (like the gallery).
 */
class SettingsNavigationInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val platform = FakeAppPlatform().apply {
        account.value = AccountView(
            server = "https://nextcloud.example.org",
            loginName = "anna",
            displayName = "Anna Muster",
            state = AccountState.ACTIVE,
        )
        versionName = "0.1.0"
    }
    private val controller = AppController(platform, scope)
    private val models = SettingsModels(
        platform,
        scope,
        object : LicenseSource {
            override fun readList(): String = ""
            override fun readText(spdx: String): String? = null
        },
        appName = "NC Kalender",
        messages = controller.messages,
    )

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun show() {
        controller.selectTab(MainTab.SETTINGS)
        rule.setContent {
            NcTheme(dark = false) {
                val state by controller.state.collectAsState()
                SettingsTabRoute(
                    page = state.settingsPage,
                    models = models,
                    controller = controller,
                    bottomBarHeight = 0.dp,
                    systemSettings = SystemSettings.None,
                    about = AboutInfo("0.1.0", LocalDate.of(2026, 12, 9), "3f9c2a1"),
                )
            }
        }
    }

    private fun string(id: Int, vararg args: Any): String = context.getString(id, *args)

    private val permissionsRow get() = string(R.string.settings_row_permissions)
    private val isDropDown = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList)
    private val isRadio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    private fun openPage(title: String) {
        rule.onNodeWithText(title).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun back() {
        rule.onNodeWithContentDescription(string(R.string.cd_back)).performClick()
        rule.waitForIdle()
    }

    @Test
    fun theRootHasTheRowPermissionsWithItsSummary() {
        show()
        rule.onNodeWithText(permissionsRow).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(string(R.string.settings_value_permissions_ok)).assertExists()
    }

    @Test
    fun theRootSaysWhatIsMissing() {
        platform.permissions.value = PermissionState(notificationsAllowed = true, exactAlarmsAllowed = false)
        show()
        rule.onNodeWithText(string(R.string.settings_value_permissions_alarms)).assertExists()
    }

    @Test
    fun tappingTheRowOpensThePageAndBackReturnsToTheRoot() {
        show()
        openPage(permissionsRow)
        assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.PERMISSIONS), controller.state.value.route)
        rule.onNodeWithText(string(R.string.perm_notifications_title)).assertExists()
        rule.onNodeWithText(string(R.string.perm_alarms_title)).assertExists()
        back()
        assertEquals(AppRoute.Main(MainTab.SETTINGS, null), controller.state.value.route)
        rule.onNodeWithText(string(R.string.settings_title)).assertExists()
    }

    @Test
    fun theRemindersPageHasNoPermissionRowsAndNoHintWhenAllIsAllowed() {
        show()
        openPage(string(R.string.settings_row_reminders))
        rule.onNodeWithText(string(R.string.settings_label_reminder_timed)).assertExists()
        rule.onAllNodesWithText(string(R.string.perm_notifications_title)).assertCountEquals(0)
        rule.onAllNodesWithText(string(R.string.perm_alarms_title)).assertCountEquals(0)
        rule.onAllNodesWithText(string(R.string.settings_reminders_permission_hint)).assertCountEquals(0)
    }

    @Test
    fun theHintOnTheRemindersPageOpensThePermissionsPageAndBackGoesToTheRoot() {
        platform.permissions.value = PermissionState(notificationsAllowed = false, exactAlarmsAllowed = true)
        show()
        openPage(string(R.string.settings_row_reminders))
        rule.onAllNodesWithText(string(R.string.perm_notifications_title)).assertCountEquals(0)
        rule.onNodeWithText(string(R.string.settings_reminders_permission_hint)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(string(R.string.settings_row_permissions)).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.PERMISSIONS), controller.state.value.route)
        rule.onNodeWithText(string(R.string.perm_missing)).assertExists()
        back()
        assertEquals(AppRoute.Main(MainTab.SETTINGS, null), controller.state.value.route)
    }

    @Test
    fun pickingSundayAsWeekStartStoresItAndTheRootShowsIt() {
        show()
        openPage(string(R.string.settings_row_calendar))
        rule.onNode(isDropDown and hasText(string(R.string.settings_label_week_start))).performClick()
        rule.onNode(isRadio and hasText(string(R.string.settings_week_start_sunday))).performClick()
        rule.waitForIdle()
        assertEquals(WeekStart.SUNDAY, platform.settings.value.weekStart)
        // The menu is closed and the row shows the new value.
        rule.onAllNodes(isRadio).assertCountEquals(0)
        rule.onNode(isDropDown and hasText(string(R.string.settings_week_start_sunday))).assertExists()
        back()
        rule.onNodeWithText(string(R.string.settings_value_week_start, string(R.string.settings_week_start_sunday))).assertExists()
    }

    @Test
    fun pickingADurationStoresNinetyMinutes() {
        show()
        openPage(string(R.string.settings_row_calendar))
        rule.onNode(isDropDown and hasText(string(R.string.settings_label_duration))).performClick()
        rule.onNode(isRadio and hasText(string(R.string.settings_duration_minutes, 90))).performClick()
        rule.waitForIdle()
        assertEquals(90, platform.settings.value.defaultDurationMinutes)
        rule.onNode(isDropDown and hasText(string(R.string.settings_duration_minutes, 90))).assert(hasText(string(R.string.settings_label_duration)))
    }
}
