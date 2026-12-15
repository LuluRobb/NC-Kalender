package de.lulurobb.nckalender.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertCountEquals
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/**
 * Instrumented test of the page "Konten" (KO-07, KO-08, KO-10, KO-09, DESIGN 6.13), written for a device or emulator: the list of the
 * accounts with the active one in its own group, a tap on another account (switch with the overlay "Wechsle zu <Name> ..."), the menu of a
 * row with "Abmelden" and the dialog with the warning about changes that were not uploaded, the row "Konto hinzufügen", and the one-time
 * notice dialog of the app. It runs the real settings routes inside the app root on a [FakeAppPlatform], without system settings (like
 * the gallery). Texts are read from the resources, so the test does not depend on the language of the device.
 */
class AccountsInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val active = AccountListItem(1, "https://nextcloud.example.org", "anna", "Anna Muster", active = true, authInvalid = false, userId = "anna")
    private val second = AccountListItem(2, "https://work.example.org", "ben", "Ben Beispiel", active = false, authInvalid = false, userId = "ben")
    private val third = AccountListItem(3, "https://club.example.org", "carla", null, active = false, authInvalid = true, userId = "carla")

    private val platform = FakeAppPlatform().apply {
        account.value = AccountView(
            server = "https://nextcloud.example.org",
            loginName = "anna",
            displayName = "Anna Muster",
            state = AccountState.ACTIVE,
        )
        accounts.value = listOf(active, second, third)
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

    private fun string(id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun showAccountsPage() {
        controller.selectTab(MainTab.SETTINGS)
        controller.openSettingsPage(SettingsPage.ACCOUNT)
        rule.setContent {
            NcTheme(dark = false) {
                AppRoot(controller) { route ->
                    if (route is AppRoute.Main) {
                        SettingsTabRoute(
                            page = route.settingsPage,
                            models = models,
                            controller = controller,
                            bottomBarHeight = 0.dp,
                            systemSettings = SystemSettings.None,
                            about = AboutInfo("0.1.0", LocalDate.of(2026, 12, 9), "3f9c2a1"),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun theListShowsTheActiveAccountAndTheOthersWithTheirServers() {
        showAccountsPage()
        rule.onNodeWithText(string(R.string.settings_page_account)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.account_section_active)).assertIsDisplayed()
        rule.onNodeWithText("https://nextcloud.example.org").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.account_section_others)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Ben Beispiel").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("https://work.example.org").assertExists()
        // A name-less account shows its login name; only the one with the expired login says so.
        rule.onNodeWithText("carla").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText(string(R.string.account_auth_expired)).assertCountEquals(1)
        rule.onNodeWithText(string(R.string.account_add)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(string(R.string.account_footnote)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun withoutOtherAccountsThereIsNoSectionButTheAddRow() {
        platform.accounts.value = listOf(active)
        showAccountsPage()
        rule.onAllNodesWithText(string(R.string.account_section_others)).assertCountEquals(0)
        rule.onNodeWithText(string(R.string.account_add)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theMenuButtonsHaveADescriptionWithTheName() {
        showAccountsPage()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "Ben Beispiel")).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "carla")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aTapOnAnotherAccountSwitchesToItAndShowsTheOverlay() {
        platform.accountCallDelayMillis = 10_000
        showAccountsPage()
        rule.onNodeWithText("Ben Beispiel").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf(2), platform.switchRequests)
        rule.onNodeWithText(string(R.string.account_switching, "Ben Beispiel")).assertIsDisplayed()
    }

    @Test
    fun aSwitchThatIsRefusedBringsBackThePageAndSaysSo() {
        platform.switchResult = AccountActionResult.BUSY
        showAccountsPage()
        rule.onNodeWithText("Ben Beispiel").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(string(R.string.account_switching, "Ben Beispiel")).assertCountEquals(0)
        rule.onNodeWithText(string(R.string.msg_account_busy)).assertIsDisplayed()
    }

    @Test
    fun theMenuOfARowLogsOutThatAccountAfterTheWarning() {
        platform.pendingByAccount = mapOf(2 to 3)
        showAccountsPage()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "Ben Beispiel")).performScrollTo().performClick()
        rule.onNode(hasText(string(R.string.account_logout)) and hasAnyAncestor(isPopup())).performClick()
        rule.waitForIdle()

        // The dialog of the log out, with the number of changes that would be lost.
        rule.onNode(hasText(string(R.string.logout_title)) and hasAnyAncestor(isDialog())).assertExists()
        val warning = context.resources.getQuantityString(R.plurals.logout_pending_warning, 3, 3)
        rule.onNode(hasText(warning) and hasAnyAncestor(isDialog())).assertExists()
        assertEquals(emptyList<Int>(), platform.accountLogoutRequests)

        rule.onNode(hasText(string(R.string.logout_confirm)) and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
        assertEquals(listOf(2), platform.accountLogoutRequests)
        assertEquals(listOf(1, 3), platform.accounts.value.map { it.key })
        rule.onAllNodesWithText("Ben Beispiel").assertCountEquals(0)
        // No restart and the active account is untouched.
        assertEquals(0, platform.logoutCalls)
    }

    @Test
    fun cancellingTheLogoutDialogKeepsTheAccount() {
        showAccountsPage()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "carla")).performScrollTo().performClick()
        rule.onNode(hasText(string(R.string.account_logout)) and hasAnyAncestor(isPopup())).performClick()
        rule.waitForIdle()
        rule.onNode(hasText(string(R.string.logout_cancel)) and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
        assertEquals(emptyList<Int>(), platform.accountLogoutRequests)
        assertEquals(3, platform.accounts.value.size)
    }

    @Test
    fun theAddRowStartsTheAddAndLocksThePageWhileTheAppRestarts() {
        showAccountsPage()
        rule.onNodeWithText(string(R.string.account_add)).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(1, platform.addRequests)
        // RESTARTING: nothing is reset, the rows stay locked (the process would end now).
        rule.onNodeWithText("Ben Beispiel").performScrollTo().assertIsNotEnabled()
        assertEquals(emptyList<Int>(), platform.switchRequests)
    }

    @Test
    fun theRemoteWipeNoticeShowsOnceAndOkClearsIt() {
        controller.selectTab(MainTab.SETTINGS)
        showAccountsPage()
        platform.settings.value = platform.settings.value.copy(wipeNoticePending = true)
        rule.waitForIdle()
        val text = string(R.string.dialog_account_notice_wiped)
        rule.onNode(hasText(text) and hasAnyAncestor(isDialog())).assertExists()
        assertTrue(platform.settings.value.wipeNoticePending)

        rule.onNode(hasText(string(R.string.dialog_account_notice_ok)) and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
        assertFalse(platform.settings.value.wipeNoticePending)
        // The dialog stays composed for its short exit animation.
        rule.waitUntil(5_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
    }
}
