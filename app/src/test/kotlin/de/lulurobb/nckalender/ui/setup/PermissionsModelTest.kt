package de.lulurobb.nckalender.ui.setup

import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.state.testTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PermissionsModelTest {

    private fun withModel(block: suspend TestScope.(PermissionsModel, FakeAppPlatform) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime()).apply { account.value = TEST_ACCOUNT }
        block(PermissionsModel(platform, backgroundScope), platform)
    }

    @Test
    fun `the page shows both permissions and the account name (ER-07)`() = withModel { model, platform ->
        platform.permissions.value = PermissionState(notificationsAllowed = false, exactAlarmsAllowed = true)
        assertEquals(PermissionsUiState(notificationsAllowed = false, exactAlarmsAllowed = true, userName = "Anna Muster"), model.state.value)
        assertTrue(model.state.value.missing)
    }

    @Test
    fun `the page follows a permission that is granted`() = withModel { model, platform ->
        platform.permissions.value = PermissionState(notificationsAllowed = false, exactAlarmsAllowed = false)
        assertTrue(model.state.value.missing)
        platform.permissions.value = PermissionState(notificationsAllowed = true, exactAlarmsAllowed = false)
        assertTrue(model.state.value.notificationsAllowed)
        assertTrue(model.state.value.missing)
        platform.permissions.value = PermissionState(notificationsAllowed = true, exactAlarmsAllowed = true)
        assertFalse(model.state.value.missing)
    }

    @Test
    fun `refresh asks the platform to read the permissions again`() = withModel { model, platform ->
        model.refresh()
        model.refresh()
        assertEquals(2, platform.permissionRefreshes)
    }

    @Test
    fun `the name is the display name, else the login name, else none`() {
        val allowed = PermissionState(true, true)
        assertEquals("Anna Muster", permissionsUiState(allowed, TEST_ACCOUNT).userName)
        assertEquals("anna", permissionsUiState(allowed, TEST_ACCOUNT.copy(displayName = null)).userName)
        assertEquals("anna", permissionsUiState(allowed, TEST_ACCOUNT.copy(displayName = "  ")).userName)
        assertNull(permissionsUiState(allowed, null as AccountView?).userName)
    }

    @Test
    fun `a tap on notifications asks the runtime permission from Android 13 and opens the settings if it is granted already`() {
        assertEquals(NotificationStep.REQUEST_PERMISSION, notificationStep(33, runtimeGranted = false))
        assertEquals(NotificationStep.REQUEST_PERMISSION, notificationStep(36, runtimeGranted = false))
        assertEquals(NotificationStep.OPEN_SETTINGS, notificationStep(33, runtimeGranted = true))
        assertEquals(NotificationStep.OPEN_SETTINGS, notificationStep(32, runtimeGranted = false))
    }

    @Test
    fun `after a decline without a dialog the next tap opens the settings, not the dialog`() {
        assertEquals(NotificationStep.OPEN_SETTINGS, notificationStep(33, runtimeGranted = false, settingsNext = true))
        assertEquals(NotificationStep.REQUEST_PERMISSION, notificationStep(33, runtimeGranted = false, settingsNext = false))
    }

    @Test
    fun `toString hides the user name (SE-02)`() = withModel { model, _ ->
        assertFalse(model.state.value.toString().contains("Anna"))
        assertFalse(model.state.value.toString().contains("anna"))
    }

    @Test
    fun `the settings are due on the next tap only when the system will not ask again`() {
        assertFalse(settingsNextAfterRequest(granted = true, rationaleNeeded = false))
        assertFalse(settingsNextAfterRequest(granted = true, rationaleNeeded = true))
        // First "no": the user may be asked again with the next tap.
        assertFalse(settingsNextAfterRequest(granted = false, rationaleNeeded = true))
        // Refused for good (or the system did not show the dialog): the next tap opens the settings.
        assertTrue(settingsNextAfterRequest(granted = false, rationaleNeeded = false))
    }

    @Test
    fun `only https addresses are opened as the login page (SE-01)`() {
        assertTrue(isOpenableLoginUrl("https://nextcloud.example.org/index.php/login/v2/flow/abc"))
        assertTrue(isOpenableLoginUrl("HTTPS://nextcloud.example.org/login"))
        assertFalse(isOpenableLoginUrl("http://nextcloud.example.org/login"))
        assertFalse(isOpenableLoginUrl("https://"))
        assertFalse(isOpenableLoginUrl("javascript:alert(1)"))
        assertFalse(isOpenableLoginUrl(""))
    }
}
