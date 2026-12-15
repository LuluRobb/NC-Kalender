package de.lulurobb.nckalender.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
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
import de.lulurobb.nckalender.ui.calendar.CalendarScreen
import de.lulurobb.nckalender.ui.calendar.CalendarTitleText
import de.lulurobb.nckalender.ui.calendar.TopBarAccount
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
 * Instrumented test of the account area (KO-06 to KO-10, KO-12, DESIGN 6.2, 6.13, 6.13a), written for a device or emulator: the profile
 * picture button of the calendar top bar and the account sheet (the card of the active account, one tap on another account switches and
 * shows the overlay "Wechsle zu <Name> ...", "Konto hinzufügen", "Konten verwalten" and back to the calendar), the page "Konten verwalten"
 * (all accounts, the menu of a row, removing the active and another account with the warning about changes that were not uploaded) and the
 * one-time notice dialog of the app. It runs the real routes inside the app root on a [FakeAppPlatform], without system settings (like the
 * gallery). Texts are read from the resources, so the test does not depend on the language of the device.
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

    /** The app root with the calendar (top bar with the profile picture button) or the settings, the sheet and the switching overlay. */
    @Composable
    private fun Host() {
        val openAccounts = rememberShowAccountSheet(models, controller)
        AppRoot(controller) { route ->
            if (route is AppRoute.Main) {
                if (route.tab == MainTab.SETTINGS) {
                    SettingsTabRoute(
                        page = route.settingsPage,
                        models = models,
                        controller = controller,
                        bottomBarHeight = 0.dp,
                        systemSettings = SystemSettings.None,
                        about = AboutInfo("0.1.0", LocalDate.of(2026, 12, 9), "3f9c2a1"),
                    )
                } else {
                    CalendarScreen(
                        title = CalendarTitleText("Dezember 2026", "KW 50"),
                        todayHighlighted = false,
                        selectedView = 1,
                        syncHint = null,
                        onMenu = {},
                        onToday = {},
                        onSelectView = {},
                        onSyncHint = {},
                        onAdd = {},
                        account = TopBarAccount("AM", "Anna Muster", null, "Anna Muster"),
                        onAccount = openAccounts,
                    ) {}
                }
            }
        }
        AccountSwitchingHost(models.accounts)
    }

    private fun showCalendar() {
        rule.setContent { NcTheme(dark = false) { Host() } }
        rule.waitForIdle()
    }

    private fun showManagePage() {
        controller.selectTab(MainTab.SETTINGS)
        controller.openSettingsPage(SettingsPage.ACCOUNT)
        showCalendar()
    }

    private fun openSheet() {
        showCalendar()
        rule.onNodeWithContentDescription(string(R.string.account_button_cd, "Anna Muster")).performClick()
        rule.waitForIdle()
    }

    private val activeCd get() = string(R.string.account_sheet_active_cd, "Anna Muster", "anna@nextcloud.example.org")
    private val benCd = "Ben Beispiel, ben@work.example.org"
    private val carlaCd get() = "carla, carla@club.example.org, ${string(R.string.account_auth_expired)}"

    // ---- The account sheet ----

    @Test
    fun theProfilePictureButtonOpensTheSheetWithAllAccounts() {
        openSheet()
        assertEquals(1, platform.avatarRefreshRequests)
        rule.onNodeWithText(string(R.string.account_sheet_title)).assertIsDisplayed()
        rule.onNodeWithContentDescription(activeCd).assertIsDisplayed()
        rule.onNodeWithContentDescription(benCd).assertIsDisplayed()
        rule.onNodeWithContentDescription(carlaCd).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.account_add)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.account_manage)).assertIsDisplayed()
        // The active account is the card, not a row of the list below it: one node only.
        rule.onAllNodesWithContentDescription("Anna Muster, anna@nextcloud.example.org").assertCountEquals(0)
    }

    @Test
    fun theCardOfAnotherAccountIsOneButtonWithTheSwitchLabel() {
        openSheet()
        val label = rule.onNodeWithContentDescription(benCd).fetchSemanticsNode().config[SemanticsActions.OnClick].label
        assertEquals(string(R.string.account_switch_action, "Ben Beispiel"), label)
    }

    @Test
    fun aTapOnTheActiveCardClosesTheSheet() {
        openSheet()
        rule.onNodeWithContentDescription(activeCd).performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText(string(R.string.account_sheet_title)).fetchSemanticsNodes().isEmpty() }
        assertEquals(null, controller.state.value.sheet)
        assertEquals(emptyList<Int>(), platform.switchRequests)
    }

    @Test
    fun oneTapOnAnotherAccountSwitchesAndShowsTheOverlay() {
        platform.accountCallDelayMillis = 10_000
        openSheet()
        rule.onNodeWithContentDescription(benCd).performClick()
        rule.waitForIdle()
        assertEquals(listOf(2), platform.switchRequests)
        rule.onNodeWithText(string(R.string.account_switching, "Ben Beispiel")).assertIsDisplayed()
    }

    @Test
    fun aSwitchThatIsRefusedBringsBackTheSheetAndSaysSo() {
        platform.switchResult = AccountActionResult.BUSY
        openSheet()
        rule.onNodeWithContentDescription(benCd).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(string(R.string.account_switching, "Ben Beispiel")).assertCountEquals(0)
        rule.onNodeWithText(string(R.string.msg_account_busy)).assertIsDisplayed()
        rule.onNodeWithContentDescription(benCd).assertIsDisplayed()
    }

    @Test
    fun anExpiredLoginOfTheActiveAccountOffersReloginInTheCard() {
        platform.accounts.value = listOf(active.copy(authInvalid = true), second, third)
        openSheet()
        val expiredActive = "$activeCd, ${string(R.string.account_auth_expired)}"
        rule.onNodeWithContentDescription(expiredActive).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.account_relogin)).performClick()
        rule.waitForIdle()
        assertEquals(1, platform.reloginCalls)
    }

    @Test
    fun theSheetAddRowStartsTheAddAndLocksTheRows() {
        openSheet()
        rule.onNodeWithText(string(R.string.account_add)).performClick()
        rule.waitForIdle()
        assertEquals(1, platform.addRequests)
        // RESTARTING: nothing is reset, the rows stay locked (the process would end now).
        rule.onNodeWithContentDescription(benCd).assertIsNotEnabled()
        rule.onNodeWithText(string(R.string.account_manage)).assertIsNotEnabled()
        assertEquals(emptyList<Int>(), platform.switchRequests)
    }

    @Test
    fun manageAccountsClosesTheSheetOpensThePageAndBackReturnsToTheCalendar() {
        openSheet()
        rule.onNodeWithText(string(R.string.account_manage)).performClick()
        rule.waitForIdle()
        assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.ACCOUNT), controller.state.value.route)
        assertEquals(null, controller.state.value.sheet)
        rule.onNodeWithContentDescription(
            "Anna Muster, anna@nextcloud.example.org, ${string(R.string.account_active)}",
        ).assertIsDisplayed()

        rule.runOnIdle { assertTrue(controller.onBack()) }
        rule.waitForIdle()
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.state.value.route)
        rule.onNodeWithContentDescription(string(R.string.account_button_cd, "Anna Muster")).assertIsDisplayed()
    }

    @Test
    fun theTopBarButtonHasTheDescriptionAndATouchTargetOf48() {
        showCalendar()
        rule.onNodeWithContentDescription(string(R.string.account_button_cd, "Anna Muster"))
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    // ---- The page "Konten verwalten" ----

    @Test
    fun theListShowsAllAccountsWithTheActiveOneFirstAndNoOldGroups() {
        showManagePage()
        rule.onNodeWithText(string(R.string.settings_page_account)).assertIsDisplayed()
        rule.onNodeWithContentDescription("Anna Muster, anna@nextcloud.example.org, ${string(R.string.account_active)}").assertIsDisplayed()
        rule.onNodeWithContentDescription(benCd).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(carlaCd).performScrollTo().assertIsDisplayed()
        // Only the account with the expired login says so; no header, no value group, no big log out button.
        rule.onAllNodesWithText(string(R.string.account_auth_expired)).assertCountEquals(0)
        rule.onAllNodesWithText("Server").assertCountEquals(0)
        rule.onAllNodesWithText(string(R.string.account_logout)).assertCountEquals(0)
        rule.onNodeWithText(string(R.string.account_add)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(string(R.string.account_footnote)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theActiveRowIsNotClickableAndAnotherRowSwitches() {
        platform.accountCallDelayMillis = 10_000
        showManagePage()
        rule.onNodeWithContentDescription("Anna Muster, anna@nextcloud.example.org, ${string(R.string.account_active)}")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        rule.onNodeWithContentDescription(benCd).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf(2), platform.switchRequests)
        rule.onNodeWithText(string(R.string.account_switching, "Ben Beispiel")).assertIsDisplayed()
    }

    @Test
    fun withoutOtherAccountsTheListHasTheActiveAccountAndTheAddRow() {
        platform.accounts.value = listOf(active)
        showManagePage()
        rule.onAllNodesWithContentDescription(benCd).assertCountEquals(0)
        rule.onNodeWithContentDescription("Anna Muster, anna@nextcloud.example.org, ${string(R.string.account_active)}").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.account_add)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theMenuButtonsHaveADescriptionWithTheName() {
        showManagePage()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "Anna Muster")).assertIsDisplayed()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "Ben Beispiel")).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "carla")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theMenuOfTheActiveAccountOffersOnlyRemove() {
        showManagePage()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "Anna Muster")).performClick()
        rule.onNode(hasText(string(R.string.account_logout)) and hasAnyAncestor(isPopup())).assertIsDisplayed()
        rule.onAllNodes(hasText(string(R.string.account_switch_this)) and hasAnyAncestor(isPopup())).assertCountEquals(0)
    }

    @Test
    fun theMenuOfAnotherAccountOffersSwitchAndRemove() {
        platform.accountCallDelayMillis = 10_000
        showManagePage()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "Ben Beispiel")).performScrollTo().performClick()
        rule.onNode(hasText(string(R.string.account_logout)) and hasAnyAncestor(isPopup())).assertIsDisplayed()
        rule.onNode(hasText(string(R.string.account_switch_this)) and hasAnyAncestor(isPopup())).performClick()
        rule.waitForIdle()
        assertEquals(listOf(2), platform.switchRequests)
        rule.onNodeWithText(string(R.string.account_switching, "Ben Beispiel")).assertIsDisplayed()
    }

    @Test
    fun removingTheActiveAccountAsksWithTheAccountHeadAndTheNumberOfPendingChanges() {
        platform.pendingForLogout = 4
        showManagePage()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "Anna Muster")).performClick()
        rule.onNode(hasText(string(R.string.account_logout)) and hasAnyAncestor(isPopup())).performClick()
        rule.waitForIdle()

        rule.onNode(hasText(string(R.string.logout_title)) and hasAnyAncestor(isDialog())).assertExists()
        rule.onNode(
            hasContentDescription("Anna Muster, anna@nextcloud.example.org") and hasAnyAncestor(isDialog()),
        ).assertExists()
        val warning = context.resources.getQuantityString(R.plurals.logout_pending_warning, 4, 4)
        rule.onNode(hasText(warning) and hasAnyAncestor(isDialog())).assertExists()
        assertEquals(0, platform.logoutCalls)

        rule.onNode(hasText(string(R.string.logout_confirm)) and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
        assertEquals(1, platform.logoutCalls)
        assertEquals(emptyList<Int>(), platform.accountLogoutRequests)
    }

    @Test
    fun removingAnotherAccountShortensTheListAfterTheWarning() {
        platform.pendingByAccount = mapOf(2 to 3)
        showManagePage()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "Ben Beispiel")).performScrollTo().performClick()
        rule.onNode(hasText(string(R.string.account_logout)) and hasAnyAncestor(isPopup())).performClick()
        rule.waitForIdle()

        // The dialog names the account of the row and the number of changes that would be lost.
        rule.onNode(hasText(string(R.string.logout_title)) and hasAnyAncestor(isDialog())).assertExists()
        rule.onNode(
            hasContentDescription("Ben Beispiel, ben@work.example.org") and hasAnyAncestor(isDialog()),
        ).assertExists()
        val warning = context.resources.getQuantityString(R.plurals.logout_pending_warning, 3, 3)
        rule.onNode(hasText(warning) and hasAnyAncestor(isDialog())).assertExists()
        assertEquals(emptyList<Int>(), platform.accountLogoutRequests)

        rule.onNode(hasText(string(R.string.logout_confirm)) and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
        assertEquals(listOf(2), platform.accountLogoutRequests)
        assertEquals(listOf(1, 3), platform.accounts.value.map { it.key })
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription(benCd).fetchSemanticsNodes().isEmpty() }
        // No restart and the active account is untouched.
        assertEquals(0, platform.logoutCalls)
    }

    @Test
    fun cancellingTheRemovalDialogKeepsTheAccount() {
        showManagePage()
        rule.onNodeWithContentDescription(string(R.string.account_more_cd, "carla")).performScrollTo().performClick()
        rule.onNode(hasText(string(R.string.account_logout)) and hasAnyAncestor(isPopup())).performClick()
        rule.waitForIdle()
        rule.onNode(hasText(string(R.string.logout_cancel)) and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
        assertEquals(emptyList<Int>(), platform.accountLogoutRequests)
        assertEquals(3, platform.accounts.value.size)
    }

    @Test
    fun aRejectedLoginOfTheActiveAccountShowsTheNoticeWithRelogin() {
        platform.account.value = platform.account.value?.copy(state = AccountState.AUTH_INVALID)
        platform.accounts.value = listOf(active.copy(authInvalid = true), second, third)
        showManagePage()
        rule.onNodeWithText(string(R.string.account_rejected)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.account_relogin)).performClick()
        rule.waitForIdle()
        assertEquals(1, platform.reloginCalls)
    }

    @Test
    fun theAddRowStartsTheAddAndLocksThePageWhileTheAppRestarts() {
        showManagePage()
        rule.onNodeWithText(string(R.string.account_add)).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(1, platform.addRequests)
        // RESTARTING: nothing is reset, the rows stay locked (the process would end now).
        rule.onNodeWithContentDescription(benCd).performScrollTo().assertIsNotEnabled()
        assertEquals(emptyList<Int>(), platform.switchRequests)
    }

    @Test
    fun theRemoteWipeNoticeShowsOnceAndOkClearsIt() {
        showManagePage()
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
