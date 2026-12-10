package de.lulurobb.nckalender.ui.setup

import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.SetupStep
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.state.testTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The setup models together with the app controller and the fake platform: the route after each step (9.2, KO-02 to KO-04, ER-07). */
@OptIn(ExperimentalCoroutinesApi::class)
class SetupRouteTest {

    private class Parts(val platform: FakeAppPlatform, val controller: AppController, val setup: SetupModel, val permissions: PermissionsModel) {
        val route: AppRoute get() = controller.state.value.route
        val screen: SetupScreen get() = setup.state.value.screen
    }

    private fun withParts(rejectedAccount: Boolean = false, block: suspend TestScope.(Parts) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime())
        if (rejectedAccount) {
            platform.account.value = TEST_ACCOUNT.copy(state = AccountState.AUTH_INVALID)
        } else {
            platform.setup.value = SetupView.EnterServer("", null, relogin = false)
        }
        val controller = AppController(platform, backgroundScope, testTime())
        block(Parts(platform, controller, SetupModel(platform, backgroundScope), PermissionsModel(platform, backgroundScope)))
    }

    @Test
    fun `a first setup runs from the entry through waiting and discovery to the permission page and the calendar`() = withParts { parts ->
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), parts.route)
        parts.setup.onAddressChange("cloud.example.org")
        parts.setup.submit()
        assertEquals(AppRoute.Setup(SetupStep.WAITING), parts.route)
        assertTrue(parts.screen is SetupScreen.Waiting)
        parts.platform.setup.value = SetupView.Discovering
        assertEquals(AppRoute.Setup(SetupStep.WAITING), parts.route)
        parts.platform.completeLogin(TEST_ACCOUNT)
        assertEquals(AppRoute.Setup(SetupStep.PERMISSIONS), parts.route)
        assertEquals("Anna Muster", parts.permissions.state.value.userName)
        parts.controller.finishPermissions()
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), parts.route)
    }

    @Test
    fun `an error returns from the waiting step to the entry`() = withParts { parts ->
        parts.setup.onAddressChange("cloud.example.org")
        parts.setup.submit()
        parts.platform.failLogin(SetupError.EXPIRED)
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), parts.route)
        assertEquals(SetupScreen.Entry("cloud.example.org", relogin = false, error = SetupError.EXPIRED), parts.screen)
    }

    @Test
    fun `back on the waiting step cancels the login and shows the entry`() = withParts { parts ->
        parts.setup.onAddressChange("cloud.example.org")
        parts.setup.submit()
        assertTrue(parts.controller.onBack())
        assertEquals(1, parts.platform.cancelLoginCalls)
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), parts.route)
    }

    @Test
    fun `back on the first server entry leaves the app (9-2)`() = withParts { parts ->
        assertFalse(parts.controller.onBack())
        assertEquals(0, parts.platform.cancelLoginCalls)
    }

    @Test
    fun `a re-login shows the entry with the stored address, and a finished one returns to the main view without the permission page`() =
        withParts(rejectedAccount = true) { parts ->
            assertEquals(AppRoute.Main(MainTab.CALENDAR, null), parts.route)
            parts.controller.startRelogin()
            assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), parts.route)
            assertEquals(SetupScreen.Entry(TEST_ACCOUNT.server, relogin = true, error = null), parts.screen)
            parts.setup.submit()
            assertEquals(listOf(TEST_ACCOUNT.server), parts.platform.submittedServers)
            assertEquals(AppRoute.Setup(SetupStep.WAITING), parts.route)
            parts.platform.completeLogin(TEST_ACCOUNT)
            assertEquals(AppRoute.Main(MainTab.CALENDAR, null), parts.route)
        }

    @Test
    fun `back during a re-login returns to the main view and the account stays rejected (9-2)`() = withParts(rejectedAccount = true) { parts ->
        parts.controller.startRelogin()
        parts.setup.submit()
        assertTrue(parts.controller.onBack())
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), parts.route)
        assertEquals(AccountState.AUTH_INVALID, parts.platform.account.value?.state)
        // The sync hint starts it again.
        parts.controller.startRelogin()
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), parts.route)
    }

    @Test
    fun `the later button of a re-login is the back action`() = withParts(rejectedAccount = true) { parts ->
        parts.controller.startRelogin()
        assertTrue(parts.controller.onBack())
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), parts.route)
    }

    @Test
    fun `after a log out the entry shows again, empty and without a re-login`() = withParts { parts ->
        parts.platform.completeLogin(TEST_ACCOUNT)
        parts.controller.finishPermissions()
        parts.platform.logout()
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), parts.route)
        assertEquals(SetupScreen.Entry("", relogin = false, error = null), parts.screen)
    }
}
