package de.lulurobb.nckalender.ui.setup

import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.state.testTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SetupModelTest {

    private val server = TEST_ACCOUNT.server

    private fun withModel(
        account: Boolean = false,
        configure: FakeAppPlatform.() -> Unit = {},
        block: suspend TestScope.(SetupModel, FakeAppPlatform) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime()).apply {
            this.account.value = if (account) TEST_ACCOUNT.copy(state = AccountState.AUTH_INVALID) else null
            setup.value = SetupView.EnterServer("", null, relogin = false)
            configure()
        }
        block(SetupModel(platform, backgroundScope), platform)
    }

    private val SetupModel.screen: SetupScreen get() = state.value.screen
    private val SetupModel.entry: SetupScreen.Entry get() = state.value.screen as SetupScreen.Entry

    // ---- States ----

    @Test
    fun `the server entry starts empty without an error`() = withModel { model, _ ->
        assertEquals(SetupScreen.Entry("", relogin = false, error = null), model.screen)
        assertFalse(model.entry.addressConfirmation)
        assertTrue(model.state.value.notices.isEmpty())
        assertFalse(model.state.value.deviceEntryMayRemain)
    }

    @Test
    fun `a finished or idle platform without an account shows the empty entry`() = withModel(configure = { setup.value = SetupView.Done }) { model, _ ->
        assertEquals(SetupScreen.Entry("", relogin = false, error = null), model.screen)
    }

    @Test
    fun `checking, waiting and discovering follow the platform`() = withModel { model, platform ->
        platform.setup.value = SetupView.CheckingServer
        assertEquals(SetupScreen.Checking(relogin = false), model.screen)
        platform.setup.value = SetupView.WaitingForBrowser("https://nextcloud.example.org/login", Instant.EPOCH, relogin = false)
        assertEquals(SetupScreen.Waiting(relogin = false, serverUnreachable = false), model.screen)
        platform.setup.value = SetupView.Discovering
        assertEquals(SetupScreen.Discovering(relogin = false), model.screen)
    }

    @Test
    fun `waiting shows the lost connection while the poll goes on (KO-05)`() = withModel { model, platform ->
        val waiting = SetupView.WaitingForBrowser("https://nextcloud.example.org/login", Instant.EPOCH, relogin = false)
        platform.setup.value = waiting
        platform.setup.value = waiting.copy(serverUnreachable = true)
        assertEquals(SetupScreen.Waiting(relogin = false, serverUnreachable = true), model.screen)
        platform.setup.value = waiting
        assertEquals(SetupScreen.Waiting(relogin = false, serverUnreachable = false), model.screen)
    }

    @Test
    fun `every setup error reaches the entry with its error`() = withModel { model, platform ->
        for (error in SetupError.entries) {
            platform.setup.value = SetupView.EnterServer("cloud.example.org", error, relogin = false)
            assertEquals(SetupScreen.Entry("cloud.example.org", relogin = false, error = error), model.screen, error.name)
        }
    }

    @Test
    fun `an empty address is refused with its text and an http address with the HTTPS hint`() = withModel { model, platform ->
        model.submit()
        assertEquals(SetupError.EMPTY_ADDRESS, model.entry.error)
        model.onAddressChange("http://nextcloud.example.org")
        model.submit()
        assertEquals(listOf("", "http://nextcloud.example.org"), platform.submittedServers)
        assertEquals(SetupError.HTTPS_REQUIRED, model.entry.error)
        // The typed address stays in the field so the user can fix it.
        assertEquals("http://nextcloud.example.org", model.entry.address)
    }

    @Test
    fun `a typed address is submitted and leads to the waiting step`() = withModel { model, platform ->
        model.onAddressChange("cloud.example.org")
        assertEquals("cloud.example.org", model.entry.address)
        model.submit()
        assertEquals(listOf("cloud.example.org"), platform.submittedServers)
        assertEquals(SetupScreen.Waiting(relogin = false, serverUnreachable = false), model.screen)
    }

    @Test
    fun `leaving the waiting step returns to the entry with the address of the cancelled login (like the core)`() = withModel { model, platform ->
        model.onAddressChange("cloud.example.org")
        model.submit()
        platform.cancelLogin()
        assertEquals(SetupScreen.Entry("cloud.example.org", relogin = false, error = null), model.screen)
    }

    @Test
    fun `a field error is hidden once the text differs from the address it was raised for and returns with it`() = withModel { model, platform ->
        model.onAddressChange("cloud.example.org")
        platform.setup.value = SetupView.CheckingServer
        platform.setup.value = SetupView.EnterServer("cloud.example.org", SetupError.UNREACHABLE, relogin = false)
        assertEquals(SetupError.UNREACHABLE, model.entry.error)
        model.onAddressChange("cloud.example.or")
        assertNull(model.entry.error)
        assertEquals("cloud.example.or", model.entry.address)
        model.onAddressChange("cloud.example.org")
        assertEquals(SetupError.UNREACHABLE, model.entry.error)
    }

    @Test
    fun `a new error is shown for the new address`() = withModel { model, platform ->
        platform.setup.value = SetupView.EnterServer("a.example.org", SetupError.UNREACHABLE, relogin = false)
        model.onAddressChange("b.example.org")
        assertNull(model.entry.error)
        platform.setup.value = SetupView.CheckingServer
        platform.setup.value = SetupView.EnterServer("b.example.org", SetupError.NOT_NEXTCLOUD, relogin = false)
        assertEquals(SetupError.NOT_NEXTCLOUD, model.entry.error)
    }

    @Test
    fun `system back does nothing during the discovery step only`() = withModel { model, platform ->
        assertFalse(model.screen.blocksBack)
        platform.setup.value = SetupView.CheckingServer
        assertFalse(model.screen.blocksBack)
        platform.setup.value = SetupView.WaitingForBrowser("https://nextcloud.example.org/login", Instant.EPOCH, relogin = false)
        assertFalse(model.screen.blocksBack)
        platform.setup.value = SetupView.Discovering
        assertTrue(model.screen.blocksBack)
    }

    @Test
    fun `the login is offered unless a re-login ran into a host change (KO-04)`() = withModel(account = true) { model, platform ->
        platform.startRelogin()
        assertTrue(model.entry.loginOffered)
        platform.failLogin(SetupError.UNREACHABLE)
        assertTrue(model.entry.loginOffered)
        platform.failLogin(SetupError.HOST_CHANGED)
        assertFalse(model.entry.loginOffered)
        assertTrue(SetupScreen.Entry("x", relogin = false, error = SetupError.HOST_CHANGED).loginOffered)
    }

    // ---- The address field ----

    @Test
    fun `a redirect to another host puts the final address into the field and asks to confirm it (KO-02)`() = withModel { model, platform ->
        model.onAddressChange("cloud.example.org")
        platform.setup.value = SetupView.CheckingServer
        platform.setup.value = SetupView.EnterServer("https://files.example.org", SetupError.HOST_CHANGED, relogin = false)
        assertEquals("https://files.example.org", model.entry.address)
        assertTrue(model.entry.addressConfirmation)
        // Submitting again uses the final address.
        model.submit()
        assertEquals("https://files.example.org", platform.submittedServers.last())
    }

    @Test
    fun `other errors are no confirmation`() = withModel { model, platform ->
        for (error in SetupError.entries.filter { it != SetupError.HOST_CHANGED }) {
            platform.setup.value = SetupView.EnterServer("x.example.org", error, relogin = false)
            assertFalse(model.entry.addressConfirmation, error.name)
        }
    }

    @Test
    fun `a new prefill does not overwrite what the user typed`() = withModel { model, platform ->
        model.onAddressChange("cloud.exam")
        platform.setup.value = SetupView.EnterServer("https://nextcloud.example.org", null, relogin = false)
        assertEquals("cloud.exam", model.entry.address)
    }

    @Test
    fun `a prefill reaches an untouched field`() = withModel { model, platform ->
        platform.setup.value = SetupView.EnterServer("https://nextcloud.example.org", null, relogin = false)
        assertEquals("https://nextcloud.example.org", model.entry.address)
    }

    // ---- Re-login ----

    @Test
    fun `a re-login shows the stored address and submits it, whatever was typed (KO-04)`() = withModel(account = true) { model, platform ->
        platform.startRelogin()
        assertEquals(SetupScreen.Entry(server, relogin = true, error = null), model.screen)
        model.onAddressChange("other.example.org")
        assertEquals(server, model.entry.address)
        model.submit()
        assertEquals(listOf(server), platform.submittedServers)
    }

    @Test
    fun `the re-login flag stays through checking and discovering`() = withModel(account = true) { model, platform ->
        platform.startRelogin()
        platform.submitServer(server)
        assertEquals(SetupScreen.Waiting(relogin = true, serverUnreachable = false), model.screen)
        platform.setup.value = SetupView.Discovering
        assertEquals(SetupScreen.Discovering(relogin = true), model.screen)
        platform.setup.value = SetupView.CheckingServer
        assertEquals(SetupScreen.Checking(relogin = true), model.screen)
    }

    @Test
    fun `a re-login error shows the stored address again and a host change is no confirmation`() = withModel(account = true) { model, platform ->
        platform.startRelogin()
        platform.failLogin(SetupError.HOST_CHANGED)
        assertEquals(SetupScreen.Entry(server, relogin = true, error = SetupError.HOST_CHANGED), model.screen)
        assertFalse(model.entry.addressConfirmation)
    }

    @Test
    fun `cancelling a re-login stays a re-login`() = withModel(account = true) { model, platform ->
        platform.startRelogin()
        platform.submitServer(server)
        platform.cancelLogin()
        assertEquals(SetupScreen.Entry(server, relogin = true, error = null), model.screen)
    }

    // ---- One-time hints ----

    @Test
    fun `the remote wipe hint is shown once and then cleared in the settings (7-2)`() = withModel(configure = {
        settings.value = AppSettings(wipeNoticePending = true)
    }) { model, platform ->
        assertEquals(listOf(SetupNotice.REMOTE_WIPE), model.state.value.notices)
        model.noticesShown()
        assertFalse(platform.settings.value.wipeNoticePending)
        // It stays on the screen while it is open.
        assertEquals(listOf(SetupNotice.REMOTE_WIPE), model.state.value.notices)
        // The next start does not show it any more.
        val next = SetupModel(platform, backgroundScope)
        assertTrue(next.state.value.notices.isEmpty())
    }

    @Test
    fun `the failed revoke hint is shown once and then cleared in the settings (7-11)`() = withModel(configure = {
        settings.value = AppSettings(revokeFailedNoticePending = true)
    }) { model, platform ->
        assertEquals(listOf(SetupNotice.REVOKE_FAILED), model.state.value.notices)
        model.noticesShown()
        assertFalse(platform.settings.value.revokeFailedNoticePending)
        assertTrue(SetupModel(platform, backgroundScope).state.value.notices.isEmpty())
    }

    @Test
    fun `both hints can show together and clearing one flag keeps unrelated settings`() = withModel(configure = {
        settings.value = AppSettings(wipeNoticePending = true, revokeFailedNoticePending = true, showWeekNumbers = false)
    }) { model, platform ->
        assertEquals(listOf(SetupNotice.REMOTE_WIPE, SetupNotice.REVOKE_FAILED), model.state.value.notices)
        model.noticesShown()
        assertEquals(AppSettings(showWeekNumbers = false), platform.settings.value)
    }

    @Test
    fun `a hint that appears later is latched too`() = withModel { model, platform ->
        assertTrue(model.state.value.notices.isEmpty())
        platform.updateSettings { it.copy(wipeNoticePending = true) }
        assertEquals(listOf(SetupNotice.REMOTE_WIPE), model.state.value.notices)
    }

    @Test
    fun `without a hint nothing is written to the settings`() = withModel { model, platform ->
        val before = platform.settings.value
        model.noticesShown()
        assertEquals(before, platform.settings.value)
    }

    @Test
    fun `a finished login ends the hints`() = withModel(configure = { settings.value = AppSettings(wipeNoticePending = true) }) { model, platform ->
        platform.completeLogin(TEST_ACCOUNT)
        assertTrue(model.state.value.notices.isEmpty())
    }

    // ---- Device entry ----

    @Test
    fun `the device entry hint follows the platform and the next attempt resets it`() = withModel { model, platform ->
        model.onAddressChange("cloud.example.org")
        model.submit()
        platform.failLogin(SetupError.LOGIN_ANSWER_LOST, deviceEntryMayRemain = true)
        assertTrue(model.state.value.deviceEntryMayRemain)
        assertEquals(SetupError.LOGIN_ANSWER_LOST, model.entry.error)
        model.submit()
        assertFalse(model.state.value.deviceEntryMayRemain)
    }

    // ---- Browser and lifecycle ----

    @Test
    fun `a started login hands out its address once`() = withModel { model, _ ->
        model.onAddressChange("cloud.example.org")
        model.submit()
        assertEquals(FakeAppPlatform.DEMO_LOGIN_URL, model.state.value.pendingBrowserUrl)
        assertEquals(FakeAppPlatform.DEMO_LOGIN_URL, model.takeBrowserUrl())
        assertNull(model.takeBrowserUrl())
        assertNull(model.state.value.pendingBrowserUrl)
    }

    @Test
    fun `a failed submit opens no browser`() = withModel { model, _ ->
        model.submit()
        assertNull(model.state.value.pendingBrowserUrl)
    }

    @Test
    fun `the login page can be opened again from the waiting step`() = withModel { model, platform ->
        val url = "https://nextcloud.example.org/login/v2/flow/abc"
        platform.setup.value = SetupView.WaitingForBrowser(url, Instant.EPOCH, relogin = false)
        assertNull(model.state.value.pendingBrowserUrl)
        model.reopenBrowser()
        assertEquals(url, model.takeBrowserUrl())
    }

    @Test
    fun `reopening outside the waiting step does nothing`() = withModel { model, _ ->
        model.reopenBrowser()
        assertNull(model.state.value.pendingBrowserUrl)
    }

    @Test
    fun `a browser that could not be opened is reported until the next try`() = withModel { model, _ ->
        model.onBrowserResult(opened = false)
        assertTrue(model.state.value.browserFailed)
        model.onBrowserResult(opened = true)
        assertFalse(model.state.value.browserFailed)
    }

    @Test
    fun `a new login address clears the browser failure`() = withModel { model, platform ->
        model.onBrowserResult(opened = false)
        platform.emitOpenBrowser("https://nextcloud.example.org/login/v2/flow/next")
        assertFalse(model.state.value.browserFailed)
    }

    @Test
    fun `the lifecycle calls reach the platform for the polling (7-2 step 6)`() = withModel { model, platform ->
        model.onBackground()
        assertFalse(platform.setupVisible)
        model.onForeground()
        assertTrue(platform.setupVisible)
        assertEquals(1, platform.setupBackgroundCalls)
        assertEquals(1, platform.setupForegroundCalls)
    }

    @Test
    fun `the state text keeps addresses and login urls out of logs (SE-02)`() = withModel { model, platform ->
        model.onAddressChange("secret.example.org")
        val text = model.state.value.toString() + model.entry.toString()
        assertFalse("secret.example.org" in text)
        platform.setup.value = SetupView.WaitingForBrowser("https://nextcloud.example.org/login/v2/flow/token123", Instant.EPOCH, relogin = false)
        assertFalse("token123" in model.state.value.toString())
    }

    // ---- Add mode (KO-08) ----

    private val firstAccount = AccountListItem(1, "https://nextcloud.example.org", "anna", "Anna Muster", active = true, authInvalid = false, userId = "anna")

    @Test
    fun `without an account being added there is no way back`() = withModel { model, _ ->
        assertNull(model.state.value.returnToName)
    }

    @Test
    fun `an account being added names the account to go back to`() = withModel(configure = { returnToAccount.value = firstAccount }) { model, platform ->
        assertEquals("Anna Muster", model.state.value.returnToName)
        // Without a display name the login name is shown.
        platform.returnToAccount.value = firstAccount.copy(displayName = null)
        assertEquals("anna", model.state.value.returnToName)
        platform.returnToAccount.value = null
        assertNull(model.state.value.returnToName)
    }

    @Test
    fun `the name of the account to go back to stays out of the state text (SE-02)`() =
        withModel(configure = { returnToAccount.value = firstAccount }) { model, _ ->
            assertFalse("Anna" in model.state.value.toString())
        }

    @Test
    fun `the add mode keeps the entry a first setup and a duplicate is a plain error (KO-08)`() =
        withModel(configure = { returnToAccount.value = firstAccount }) { model, platform ->
            assertEquals(SetupScreen.Entry("", relogin = false, error = null), model.screen)
            platform.setup.value = SetupView.EnterServer(server, SetupError.ACCOUNT_EXISTS, relogin = false)
            assertEquals(SetupError.ACCOUNT_EXISTS, model.entry.error)
            assertFalse(model.entry.addressConfirmation)
        }

    @Test
    fun `the one-time hints wait for the dialog of the app while an account is added`() = withModel(configure = {
        returnToAccount.value = firstAccount
        settings.value = AppSettings(wipeNoticePending = true, revokeFailedNoticePending = true)
    }) { model, platform ->
        assertTrue(model.state.value.notices.isEmpty())
        model.noticesShown()
        // Nothing was cleared: the app shows them as a dialog once an account is up.
        assertTrue(platform.settings.value.wipeNoticePending)
        assertTrue(platform.settings.value.revokeFailedNoticePending)
    }

}
