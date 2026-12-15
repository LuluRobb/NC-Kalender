package de.lulurobb.nckalender.ui.settings

import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.ui.common.UiMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The account list of the page "Konten" (KO-07, KO-08, KO-10): the other accounts, the switch with its overlay, the add, the logout of
 * another account with the warning about changes that were not uploaded, and the messages for a refused or failed operation. The platform
 * is a [FakeAppPlatform] behind a wrapper that can fail or wait.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountsModelTest {

    private val active = AccountListItem(1, "https://nextcloud.example.org", "anna", "Anna Muster", active = true, authInvalid = false, userId = "anna")
    private val second = AccountListItem(2, "https://work.example.org", "ben", "Ben Beispiel", active = false, authInvalid = false, userId = "ben")
    private val third = AccountListItem(3, "https://club.example.org", "carla", null, active = false, authInvalid = true, userId = "carla")

    /** The fake with account calls that can throw or wait for the test. */
    private class Controlled(val fake: FakeAppPlatform) : AppPlatform by fake {
        var failWith: Throwable? = null
        var failCount: Throwable? = null
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun switchAccount(key: Int): AccountActionResult {
            gate?.await()
            failWith?.let { throw it }
            return fake.switchAccount(key)
        }

        override suspend fun addAccount(): AccountActionResult {
            gate?.await()
            failWith?.let { throw it }
            return fake.addAccount()
        }

        override suspend fun pendingChangesForLogout(key: Int): Int {
            failCount?.let { throw it }
            return fake.pendingChangesForLogout(key)
        }

        override suspend fun logoutAccount(key: Int): AccountActionResult {
            gate?.await()
            failWith?.let { throw it }
            return fake.logoutAccount(key)
        }
    }

    private class Env(val model: AccountsModel, val platform: Controlled, val messages: AppMessages)

    private fun withModel(accounts: List<AccountListItem> = listOf(active, second, third), block: suspend TestScope.(Env) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val fake = FakeAppPlatform().apply {
                account.value = TEST_ACCOUNT
                this.accounts.value = accounts
            }
            val platform = Controlled(fake)
            val messages = AppMessages()
            block(Env(AccountsModel(platform, backgroundScope, messages), platform, messages))
        }

    @Test
    fun `the list holds the accounts that are not active`() = withModel { env ->
        assertEquals(listOf(second, third), env.model.state.value.others)
        assertFalse(env.model.state.value.busy)
    }

    @Test
    fun `the list follows the platform`() = withModel { env ->
        env.platform.fake.accounts.value = listOf(active)
        assertEquals(emptyList(), env.model.state.value.others)
        env.platform.fake.accounts.value = listOf(active, third)
        assertEquals(listOf(third), env.model.state.value.others)
    }

    @Test
    fun `a platform without an account list has no other accounts`() = runTest(UnconfinedTestDispatcher()) {
        val model = AccountsModel(FakeAppPlatform().apply { account.value = TEST_ACCOUNT }, backgroundScope)
        assertEquals(emptyList(), model.state.value.others)
    }

    @Test
    fun `a tap on a row shows the overlay and asks the platform to switch, the overlay stays while the app restarts`() = withModel { env ->
        env.model.switchTo(2)
        assertEquals(listOf(2), env.platform.fake.switchRequests)
        val state = env.model.state.value
        assertEquals(second, state.switching)
        assertTrue(state.busy)
        assertNull(env.messages.message.value)
    }

    @Test
    fun `the overlay shows while the platform call is under way`() = withModel { env ->
        env.platform.gate = CompletableDeferred()
        env.model.switchTo(3)
        assertEquals(third, env.model.state.value.switching)
        env.platform.gate!!.complete(Unit)
        // RESTARTING: nothing is reset.
        assertEquals(third, env.model.state.value.switching)
    }

    @Test
    fun `an unknown account or the active one is not switched to`() = withModel { env ->
        env.model.switchTo(99)
        env.model.switchTo(1)
        assertEquals(emptyList(), env.platform.fake.switchRequests)
        assertFalse(env.model.state.value.busy)
    }

    @Test
    fun `a second tap while a switch runs is ignored`() = withModel { env ->
        env.model.switchTo(2)
        env.model.switchTo(3)
        env.model.addAccount()
        env.model.requestLogout(3)
        assertEquals(listOf(2), env.platform.fake.switchRequests)
        assertEquals(0, env.platform.fake.addRequests)
        assertEquals(second, env.model.state.value.switching)
        assertEquals(OtherLogoutState.Idle, env.model.state.value.logout)
    }

    @Test
    fun `a busy platform ends the overlay with a message`() = withModel { env ->
        env.platform.fake.switchResult = AccountActionResult.BUSY
        env.model.switchTo(2)
        assertNull(env.model.state.value.switching)
        assertEquals(UiMessage.AccountBusy, env.messages.message.value)
    }

    @Test
    fun `a failed switch ends the overlay with a message`() = withModel { env ->
        env.platform.fake.switchResult = AccountActionResult.FAILED
        env.model.switchTo(2)
        assertFalse(env.model.state.value.busy)
        assertEquals(UiMessage.AccountFailed, env.messages.message.value)
    }

    @Test
    fun `a platform that throws counts as a failed switch`() = withModel { env ->
        env.platform.failWith = IllegalStateException("registry")
        env.model.switchTo(2)
        assertFalse(env.model.state.value.busy)
        assertEquals(UiMessage.AccountFailed, env.messages.message.value)
    }

    @Test
    fun `done means the account is active already and needs no message`() = withModel { env ->
        env.platform.fake.switchResult = AccountActionResult.DONE
        env.model.switchTo(2)
        assertFalse(env.model.state.value.busy)
        assertNull(env.messages.message.value)
    }

    @Test
    fun `add starts the platform and keeps the page locked while the app restarts`() = withModel { env ->
        env.model.addAccount()
        assertEquals(1, env.platform.fake.addRequests)
        assertTrue(env.model.state.value.adding)
        assertTrue(env.model.state.value.busy)
        assertNull(env.messages.message.value)
    }

    @Test
    fun `a refused add frees the page and says so`() = withModel { env ->
        env.platform.fake.addResult = AccountActionResult.BUSY
        env.model.addAccount()
        assertFalse(env.model.state.value.adding)
        assertEquals(UiMessage.AccountBusy, env.messages.message.value)
    }

    @Test
    fun `logout of another account counts the changes and asks`() = withModel { env ->
        env.platform.fake.pendingByAccount = mapOf(2 to 4)
        env.model.requestLogout(2)
        assertEquals(OtherLogoutState.Confirming(2, 4), env.model.state.value.logout)
        assertTrue(env.model.state.value.busy)
    }

    @Test
    fun `a count that fails gives an unknown count and still asks`() = withModel { env ->
        env.platform.failCount = IllegalStateException("db")
        env.model.requestLogout(3)
        assertEquals(OtherLogoutState.Confirming(3, null), env.model.state.value.logout)
    }

    @Test
    fun `the logout of an account that is not in the list is not asked for`() = withModel { env ->
        env.model.requestLogout(1)
        env.model.requestLogout(42)
        assertEquals(OtherLogoutState.Idle, env.model.state.value.logout)
    }

    @Test
    fun `confirm logs out that account, the list shortens and the page is free`() = withModel { env ->
        env.model.requestLogout(2)
        env.model.confirmLogout()
        assertEquals(listOf(2), env.platform.fake.accountLogoutRequests)
        assertEquals(listOf(third), env.model.state.value.others)
        assertEquals(OtherLogoutState.Idle, env.model.state.value.logout)
        assertNull(env.messages.message.value)
        // The active account is untouched.
        assertEquals(0, env.platform.fake.logoutCalls)
    }

    @Test
    fun `the logout runs locked until the platform answers`() = withModel { env ->
        env.platform.gate = CompletableDeferred()
        env.model.requestLogout(3)
        env.model.confirmLogout()
        assertEquals(OtherLogoutState.LoggingOut(3), env.model.state.value.logout)
        env.model.cancelLogout()
        assertEquals(OtherLogoutState.LoggingOut(3), env.model.state.value.logout)
        env.platform.gate!!.complete(Unit)
        assertEquals(OtherLogoutState.Idle, env.model.state.value.logout)
        assertEquals(listOf(second), env.model.state.value.others)
    }

    @Test
    fun `a refused or failed logout says so and keeps the account`() = withModel { env ->
        env.platform.fake.logoutAccountResult = AccountActionResult.BUSY
        env.model.requestLogout(2)
        env.model.confirmLogout()
        assertEquals(UiMessage.AccountBusy, env.messages.message.value)
        assertEquals(listOf(second, third), env.model.state.value.others)

        env.platform.fake.logoutAccountResult = AccountActionResult.FAILED
        env.model.requestLogout(2)
        env.model.confirmLogout()
        assertEquals(UiMessage.AccountFailed, env.messages.message.value)
        assertEquals(OtherLogoutState.Idle, env.model.state.value.logout)
    }

    @Test
    fun `cancel leaves the flow before the logout started`() = withModel { env ->
        env.model.requestLogout(2)
        env.model.cancelLogout()
        assertEquals(OtherLogoutState.Idle, env.model.state.value.logout)
        assertEquals(emptyList(), env.platform.fake.accountLogoutRequests)
    }

    @Test
    fun `confirm without a confirmation due does nothing`() = withModel { env ->
        env.model.confirmLogout()
        assertEquals(emptyList(), env.platform.fake.accountLogoutRequests)
    }

    // ---- The dialog of the route ----

    private fun withModels(block: suspend TestScope.(SettingsModels, AppController, Controlled) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeAppPlatform().apply {
            account.value = TEST_ACCOUNT
            accounts.value = listOf(active, second)
        }
        val platform = Controlled(fake)
        val source = object : LicenseSource {
            override fun readList(): String = ""
            override fun readText(spdx: String): String? = null
        }
        val models = SettingsModels(platform, backgroundScope, source, "NC Kalender")
        block(models, AppController(platform, backgroundScope), platform)
    }

    @Test
    fun `the log out dialog of another account is shown once and cancelling it leaves the flow`() = withModels { models, controller, _ ->
        models.accounts.requestLogout(2)
        showOtherLogoutDialogIfDue(models, controller)
        val shown = controller.state.value.dialog
        assertNotNull(shown)
        // A composed-anew screen does not replace it (the replacement would cancel the flow).
        showOtherLogoutDialogIfDue(models, controller)
        assertSame(shown, controller.state.value.dialog)
        assertEquals(OtherLogoutState.Confirming(2, 0), models.accounts.state.value.logout)

        controller.cancelDialog()
        assertEquals(OtherLogoutState.Idle, models.accounts.state.value.logout)
    }

    @Test
    fun `without a confirmation due no dialog of another account is shown`() = withModels { models, controller, _ ->
        showOtherLogoutDialogIfDue(models, controller)
        assertNull(controller.state.value.dialog)
    }
}
