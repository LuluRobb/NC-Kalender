package de.lulurobb.nckalender.ui.settings

import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The log out flow (KO-06, 7.11): the count, the confirmation, the platform call and its failure. The platform is a
 * [FakeAppPlatform] behind a wrapper that can fail or wait.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LogoutModelTest {

    /** The fake with a `logout()` that can throw, or wait for the test. */
    private class Controlled(val fake: FakeAppPlatform) : AppPlatform by fake {
        var failLogout: Throwable? = null
        var failCount: Throwable? = null
        var gate: CompletableDeferred<Unit>? = null
        var logoutAttempts = 0

        override suspend fun pendingChangesForLogout(): Int {
            failCount?.let { throw it }
            return fake.pendingChangesForLogout()
        }

        override suspend fun logout() {
            logoutAttempts++
            gate?.await()
            failLogout?.let { throw it }
            fake.logout()
        }
    }

    private fun withModel(block: suspend TestScope.(LogoutModel, Controlled) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeAppPlatform()
        fake.account.value = TEST_ACCOUNT
        val platform = Controlled(fake)
        block(LogoutModel(platform, backgroundScope), platform)
    }

    private fun withModels(block: suspend TestScope.(SettingsModels, AppController, Controlled) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val fake = FakeAppPlatform()
        fake.account.value = TEST_ACCOUNT
        val platform = Controlled(fake)
        val source = object : LicenseSource {
            override fun readList(): String = ""
            override fun readText(spdx: String): String? = null
        }
        val models = SettingsModels(platform, backgroundScope, source, "NC Kalender")
        block(models, AppController(platform, backgroundScope), platform)
    }

    @Test
    fun `the dialog is shown over another open dialog and the other one is cancelled`() = withModels { models, controller, _ ->
        var otherCancelled = false
        val other = AppDialog(onCancel = { otherCancelled = true }) {}
        controller.showDialog(other)
        models.logout.request()
        showLogoutDialogIfDue(models, controller)
        val shown = controller.state.value.dialog
        assertNotNull(shown)
        assertNotSame(other, shown)
        assertTrue(otherCancelled)
        // Cancelling it leaves the flow: the state does not stick at Confirming.
        controller.cancelDialog()
        assertEquals(LogoutState.Idle, models.logout.state.value)
    }

    @Test
    fun `an open log out dialog is not replaced again when the screen is composed anew`() = withModels { models, controller, _ ->
        models.logout.request()
        showLogoutDialogIfDue(models, controller)
        val first = controller.state.value.dialog
        showLogoutDialogIfDue(models, controller)
        assertSame(first, controller.state.value.dialog)
        // The replacement would have cancelled the flow.
        assertEquals(LogoutState.Confirming(0), models.logout.state.value)
    }

    @Test
    fun `without a confirmation due no dialog is shown`() = withModels { models, controller, _ ->
        showLogoutDialogIfDue(models, controller)
        assertNull(controller.state.value.dialog)
    }

    @Test
    fun `the dialog is also due with no waiting changes`() = withModels { models, controller, platform ->
        platform.fake.pendingForLogout = 0
        models.logout.request()
        assertEquals(LogoutState.Confirming(0), models.logout.state.value)
        showLogoutDialogIfDue(models, controller)
        assertNotNull(controller.state.value.dialog)
    }

    @Test
    fun `the flow starts idle`() = withModel { model, _ ->
        assertEquals(LogoutState.Idle, model.state.value)
    }

    @Test
    fun `request counts the changes and asks for the confirmation`() = withModel { model, platform ->
        platform.fake.pendingForLogout = 3
        model.request()
        assertEquals(LogoutState.Confirming(3), model.state.value)
    }

    @Test
    fun `without waiting changes the count is zero`() = withModel { model, _ ->
        model.request()
        assertEquals(LogoutState.Confirming(0), model.state.value)
    }

    @Test
    fun `a count that fails gives an unknown count and still asks`() = withModel { model, platform ->
        platform.failCount = IllegalStateException("db")
        model.request()
        assertEquals(LogoutState.Confirming(null), model.state.value)
    }

    @Test
    fun `confirm logs out and the account is gone`() = withModel { model, platform ->
        platform.fake.pendingForLogout = 1
        model.request()
        model.confirm()
        assertEquals(1, platform.fake.logoutCalls)
        assertNull(platform.fake.account.value)
        assertEquals(SetupView.EnterServer("", null, relogin = false), platform.fake.setup.value)
        assertEquals(LogoutState.Idle, model.state.value)
    }

    @Test
    fun `confirm without a request does nothing`() = withModel { model, platform ->
        model.confirm()
        assertEquals(0, platform.logoutAttempts)
        assertEquals(LogoutState.Idle, model.state.value)
    }

    @Test
    fun `cancel leaves the flow without logging out`() = withModel { model, platform ->
        model.request()
        model.cancel()
        assertEquals(LogoutState.Idle, model.state.value)
        model.confirm()
        assertEquals(0, platform.logoutAttempts)
        assertEquals(TEST_ACCOUNT, platform.fake.account.value)
    }

    @Test
    fun `a failing logout ends in Failed and the account stays`() = withModel { model, platform ->
        platform.failLogout = IllegalStateException("TeardownIncomplete")
        model.request()
        model.confirm()
        assertEquals(LogoutState.Failed, model.state.value)
        assertEquals(TEST_ACCOUNT, platform.fake.account.value)
    }

    @Test
    fun `retry after a failure logs out`() = withModel { model, platform ->
        platform.failLogout = IllegalStateException("TeardownIncomplete")
        model.request()
        model.confirm()
        assertEquals(LogoutState.Failed, model.state.value)
        platform.failLogout = null
        model.confirm()
        assertEquals(2, platform.logoutAttempts)
        assertEquals(LogoutState.Idle, model.state.value)
        assertNull(platform.fake.account.value)
    }

    @Test
    fun `a new request after a failure counts again`() = withModel { model, platform ->
        platform.failLogout = IllegalStateException("x")
        model.request()
        model.confirm()
        platform.fake.pendingForLogout = 4
        model.request()
        assertEquals(LogoutState.Confirming(4), model.state.value)
    }

    @Test
    fun `dismissing the failure returns to idle`() = withModel { model, platform ->
        platform.failLogout = IllegalStateException("x")
        model.request()
        model.confirm()
        model.dismissFailure()
        assertEquals(LogoutState.Idle, model.state.value)
        model.dismissFailure()
        assertEquals(LogoutState.Idle, model.state.value)
    }

    @Test
    fun `a second confirm while logging out does not start another logout`() = withModel { model, platform ->
        platform.gate = CompletableDeferred()
        model.request()
        model.confirm()
        assertEquals(LogoutState.LoggingOut, model.state.value)
        model.confirm()
        model.request()
        model.cancel()
        assertEquals(1, platform.logoutAttempts)
        assertEquals(LogoutState.LoggingOut, model.state.value)
        platform.gate!!.complete(Unit)
        assertEquals(LogoutState.Idle, model.state.value)
    }

    @Test
    fun `cancel does not stop a running logout`() = withModel { model, platform ->
        platform.gate = CompletableDeferred()
        model.request()
        model.confirm()
        model.cancel()
        assertEquals(LogoutState.LoggingOut, model.state.value)
        platform.gate!!.complete(Unit)
        assertTrue(platform.fake.logoutCalls == 1)
    }
}
