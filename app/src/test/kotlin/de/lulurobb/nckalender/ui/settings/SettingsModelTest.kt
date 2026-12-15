package de.lulurobb.nckalender.ui.settings

import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.model.update.UpdateState
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TEST_ACCOUNT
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
class SettingsModelTest {

    private fun withModel(block: suspend TestScope.(SettingsModel, FakeAppPlatform) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform()
        platform.account.value = TEST_ACCOUNT
        platform.versionName = "0.1.0"
        block(SettingsModel(platform, backgroundScope), platform)
    }

    @Test
    fun `the state shows the stored values and the defaults of the requirements`() = withModel { model, _ ->
        val state = model.state.value
        assertEquals(WeekStart.MONDAY, state.settings.weekStart)
        assertTrue(state.settings.showWeekNumbers)
        assertEquals(60, state.settings.defaultDurationMinutes)
        assertEquals(DefaultTimedReminder.MINUTES_15, state.settings.defaultTimedReminder)
        assertEquals(DefaultAllDayReminder.DAY_BEFORE_18, state.settings.defaultAllDayReminder)
        assertEquals(ThemeMode.SYSTEM, state.settings.themeMode)
        assertEquals(AccentSource.NEXTCLOUD, state.settings.accentSource)
        assertEquals(TEST_ACCOUNT, state.account)
        assertEquals("0.1.0", state.versionName)
    }

    @Test
    fun `KO-12 the state carries the picture and the colour seed of the active account`() = withModel { model, platform ->
        assertNull(model.state.value.accountAvatar)
        assertNull(model.state.value.accountAvatarSeed)
        platform.accounts.value = listOf(
            AccountListItem(1, "https://a.example.org", "anna", "Anna Muster", active = true, authInvalid = false, userId = "amuster"),
            AccountListItem(2, "https://b.example.org", "ben", null, active = false, authInvalid = false, userId = "ben"),
        )
        assertEquals("Anna Muster", model.state.value.accountAvatarSeed)
        val picture = AccountAvatar(1, "/data/a1_avatar.png", 1)
        platform.accountAvatars.value = mapOf(1 to picture, 2 to AccountAvatar(2, "/data/a2_avatar.png", 1))
        assertEquals(picture, model.state.value.accountAvatar)
        // Without a display name the user id (not the login name) is the seed.
        platform.accounts.value = platform.accounts.value.map { it.copy(displayName = null, active = it.key == 2) }
        assertEquals("ben", model.state.value.accountAvatarSeed)
        assertEquals(2, model.state.value.accountAvatar?.key)
        assertEquals("amuster", platform.accounts.value.first().avatarSeed())
    }

    @Test
    fun `every setter writes through updateSettings and the state follows`() = withModel { model, platform ->
        model.setThemeMode(ThemeMode.DARK)
        model.setAccentSource(AccentSource.WALLPAPER)
        model.setWeekStart(WeekStart.SUNDAY)
        model.setShowWeekNumbers(false)
        model.setDefaultDuration(90)
        model.setDefaultTimedReminder(DefaultTimedReminder.HOUR_1)
        model.setDefaultAllDayReminder(DefaultAllDayReminder.SAME_DAY_9)
        val stored = platform.settings.value
        assertEquals(ThemeMode.DARK, stored.themeMode)
        assertEquals(AccentSource.WALLPAPER, stored.accentSource)
        assertEquals(WeekStart.SUNDAY, stored.weekStart)
        assertEquals(false, stored.showWeekNumbers)
        assertEquals(90, stored.defaultDurationMinutes)
        assertEquals(DefaultTimedReminder.HOUR_1, stored.defaultTimedReminder)
        assertEquals(DefaultAllDayReminder.SAME_DAY_9, stored.defaultAllDayReminder)
        assertEquals(stored, model.state.value.settings)
    }

    @Test
    fun `a setting change keeps the other settings`() = withModel { model, platform ->
        platform.updateSettings { it.copy(hourHeightDp = 80, defaultDurationMinutes = 90) }
        model.setWeekStart(WeekStart.SATURDAY)
        assertEquals(80, platform.settings.value.hourHeightDp)
        assertEquals(90, platform.settings.value.defaultDurationMinutes)
    }

    @Test
    fun `only the durations of ES-04 are accepted`() = withModel { model, platform ->
        for (minutes in DURATION_OPTIONS) {
            model.setDefaultDuration(minutes)
            assertEquals(minutes, platform.settings.value.defaultDurationMinutes)
        }
        model.setDefaultDuration(50)
        model.setDefaultDuration(0)
        model.setDefaultDuration(-15)
        assertEquals(120, platform.settings.value.defaultDurationMinutes)
        assertEquals(listOf(15, 30, 45, 60, 90, 120), DURATION_OPTIONS)
    }

    @Test
    fun `the option lists hold the choices of the requirements in order`() {
        assertEquals(listOf(WeekStart.MONDAY, WeekStart.SATURDAY, WeekStart.SUNDAY), WEEK_START_OPTIONS)
        assertEquals(listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK), THEME_OPTIONS)
        assertEquals(listOf(AccentSource.NEXTCLOUD, AccentSource.WALLPAPER, AccentSource.DEFAULT), ACCENT_SOURCE_OPTIONS)
        assertEquals(8, TIMED_REMINDER_OPTIONS.size)
        assertEquals(DefaultTimedReminder.NONE, TIMED_REMINDER_OPTIONS.first())
        assertEquals(DefaultTimedReminder.DAY_1, TIMED_REMINDER_OPTIONS.last())
        assertEquals(4, ALL_DAY_REMINDER_OPTIONS.size)
    }

    @Test
    fun `permissions and the update state follow the platform`() = withModel { model, platform ->
        assertEquals(PermissionState(true, true), model.state.value.permissions)
        platform.permissions.value = PermissionState(notificationsAllowed = false, exactAlarmsAllowed = true)
        assertEquals(false, model.state.value.permissions.notificationsAllowed)
        platform.update.value = UpdateState.Available("0.2.0", null)
        assertEquals(UpdateState.Available("0.2.0", null), model.state.value.update)
    }

    @Test
    fun `refreshPermissions asks the platform`() = withModel { model, platform ->
        model.refreshPermissions()
        model.refreshPermissions()
        assertEquals(2, platform.permissionRefreshes)
    }

    @Test
    fun `the account follows login rejection and logout`() = withModel { model, platform ->
        platform.account.value = TEST_ACCOUNT.copy(state = AccountState.AUTH_INVALID)
        assertEquals(AccountState.AUTH_INVALID, model.state.value.account?.state)
        platform.account.value = null
        assertNull(model.state.value.account)
    }

    @Test
    fun `toString hides the account (SE-02)`() = withModel { model, _ ->
        val text = model.state.value.toString()
        assertFalse(text.contains(TEST_ACCOUNT.server))
        assertFalse(text.contains(TEST_ACCOUNT.loginName))
        assertTrue(text.contains("account=present"))
    }

    @Test
    fun `the permission summary names what is missing`() {
        assertEquals(PermissionSummary.ALL_ALLOWED, permissionSummary(PermissionState(notificationsAllowed = true, exactAlarmsAllowed = true)))
        assertEquals(PermissionSummary.NOTIFICATIONS_MISSING, permissionSummary(PermissionState(notificationsAllowed = false, exactAlarmsAllowed = true)))
        assertEquals(PermissionSummary.EXACT_ALARMS_MISSING, permissionSummary(PermissionState(notificationsAllowed = true, exactAlarmsAllowed = false)))
        assertEquals(PermissionSummary.BOTH_MISSING, permissionSummary(PermissionState(notificationsAllowed = false, exactAlarmsAllowed = false)))
    }

    @Test
    fun `initials come from the display name or the login name`() {
        assertEquals("AM", accountInitials("Anna Muster", "anna"))
        assertEquals("A", accountInitials("Anna", "anna"))
        assertEquals("AM", accountInitials("anna maria beispiel", "x"))
        assertEquals("DN", accountInitials(null, "demo-nutzer"))
        assertEquals("AE", accountInitials(" ", "anna@example.org"))
        assertEquals("?", accountInitials(null, ""))
        assertEquals("Anna Muster", TEST_ACCOUNT.shownName())
        assertEquals("anna", TEST_ACCOUNT.copy(displayName = null).shownName())
        assertEquals("anna", TEST_ACCOUNT.copy(displayName = "  ").shownName())
    }
}
