package de.lulurobb.nckalender.ui.settings

import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.state.testTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The entry points of the account sheet and what the dialog "Konto entfernen?" names (KO-07, KO-10, DESIGN 6.13a): opening the sheet closes
 * the drawer and asks for current profile pictures, "Konten verwalten" leaves the sheet for the page and back returns to the calendar,
 * the order of the account list, and the account head of the dialog.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountSheetTest {

    private val active = AccountListItem(1, "https://nextcloud.example.org", "anna", "Anna Muster", active = true, authInvalid = false, userId = "anna")
    private val second = AccountListItem(2, "https://work.example.org/nc", "ben", "Ben Beispiel", active = false, authInvalid = false, userId = "ben")
    private val third = AccountListItem(3, "https://club.example.org", "carla", null, active = false, authInvalid = true, userId = "carla")

    private class Env(val models: SettingsModels, val controller: AppController, val platform: FakeAppPlatform)

    private fun withEnv(
        loggedIn: Boolean = true,
        accounts: List<AccountListItem> = listOf(active, second, third),
        block: suspend TestScope.(Env) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime())
        if (loggedIn) platform.account.value = TEST_ACCOUNT
        platform.accounts.value = accounts
        val source = object : LicenseSource {
            override fun readList(): String = ""
            override fun readText(spdx: String): String? = null
        }
        val models = SettingsModels(platform, backgroundScope, source, "NC Kalender")
        block(Env(models, AppController(platform, backgroundScope, testTime()), platform))
    }

    @Test
    fun `opening the sheet closes the drawer, shows the titled sheet and asks for current pictures`() = withEnv { env ->
        env.controller.openDrawer()
        assertTrue(env.controller.state.value.drawerOpen)

        showAccountSheet("Konten", env.models, env.controller)

        assertFalse(env.controller.state.value.drawerOpen)
        val sheet = env.controller.state.value.sheet
        assertNotNull(sheet)
        assertEquals("Konten", sheet.title)
        assertEquals(1, env.platform.avatarRefreshRequests)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), env.controller.state.value.route)
    }

    @Test
    fun `the sheet is not shown without an account and asks for no pictures`() = withEnv(loggedIn = false) { env ->
        showAccountSheet("Konten", env.models, env.controller)
        assertNull(env.controller.state.value.sheet)
        assertEquals(0, env.platform.avatarRefreshRequests)
    }

    @Test
    fun `back closes the sheet and stays on the calendar`() = withEnv { env ->
        showAccountSheet("Konten", env.models, env.controller)
        assertTrue(env.controller.onBack())
        assertNull(env.controller.state.value.sheet)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), env.controller.state.value.route)
    }

    @Test
    fun `Konten verwalten closes the sheet and opens the page and back returns to the calendar`() = withEnv { env ->
        showAccountSheet("Konten", env.models, env.controller)

        env.controller.openAccountSettings()

        assertNull(env.controller.state.value.sheet)
        assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.ACCOUNT), env.controller.state.value.route)
        assertTrue(env.controller.onBack())
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), env.controller.state.value.route)
    }

    @Test
    fun `a tap on another account in the sheet switches to it and the model shows the overlay state`() = withEnv { env ->
        env.platform.accountCallDelayMillis = 10_000
        showAccountSheet("Konten", env.models, env.controller)

        env.models.accounts.switchTo(3)

        assertEquals(listOf(3), env.platform.switchRequests)
        assertEquals(third, env.models.accounts.state.value.switching)
        assertTrue(env.models.accounts.state.value.busy)
    }

    @Test
    fun `the list has the active account first and the others by key`() = withEnv(accounts = listOf(third, second, active)) { env ->
        val state = env.models.accounts.state.value
        assertEquals(active, state.active)
        assertEquals(listOf(second, third), state.others)
        assertEquals(listOf(1, 2, 3), state.all.map { it.key })
        // The active account is first also when it does not have the lowest key.
        env.platform.accounts.value = listOf(active.copy(active = false), second.copy(active = true), third)
        assertEquals(listOf(2, 1, 3), env.models.accounts.state.value.all.map { it.key })
    }

    @Test
    fun `without a list entry there is no active account and the list is empty`() = withEnv(accounts = emptyList()) { env ->
        assertNull(env.models.accounts.state.value.active)
        assertEquals(emptyList(), env.models.accounts.state.value.all)
    }

    @Test
    fun `user at server shows the login name and the server without scheme and trailing slash`() {
        assertEquals("anna@nextcloud.example.org", active.userAtServer())
        assertEquals("ben@work.example.org/nc", second.userAtServer())
        assertEquals("anna@nextcloud.example.org", TEST_ACCOUNT.userAtServer())
    }

    @Test
    fun `the dialog names the account of the list with its picture and the seed of the colour`() = withEnv { env ->
        val picture = AccountAvatar(2, "/data/a2_avatar.png", 5)
        env.platform.accountAvatars.value = mapOf(2 to picture)

        val other = logoutAccountOf(env.platform, 2)
        assertNotNull(other)
        assertEquals("Ben Beispiel", other.name)
        assertEquals("ben@work.example.org/nc", other.userAtServer)
        assertEquals("BB", other.initials)
        assertEquals("Ben Beispiel", other.seed)
        assertEquals(picture, other.avatar)

        // A name-less account shows its login name, the seed is the user id.
        val nameless = logoutAccountOf(env.platform, 3)
        assertNotNull(nameless)
        assertEquals("carla", nameless.name)
        assertEquals("carla", nameless.seed)
        assertNull(nameless.avatar)

        // No key: the active account.
        assertEquals("Anna Muster", logoutAccountOf(env.platform, null)?.name)
        assertNull(logoutAccountOf(env.platform, 99))
    }

    @Test
    fun `the dialog of the active account falls back to the platform view and is empty without an account`() = withEnv(accounts = emptyList()) { env ->
        val view = logoutAccountOf(env.platform, null)
        assertNotNull(view)
        assertEquals("Anna Muster", view.name)
        assertEquals("anna@nextcloud.example.org", view.userAtServer)
        env.platform.account.value = null
        assertNull(logoutAccountOf(env.platform, null))
    }

    @Test
    fun `the account description never contains names in its toString`() {
        val account = logoutAccountOf(FakeAppPlatform().apply { account.value = AccountView("https://x.example.org", "u", "Name", AccountState.ACTIVE) }, null)
        assertEquals("LogoutAccount", account.toString())
    }
}
