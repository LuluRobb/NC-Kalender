package de.lulurobb.nckalender.ui.drawer

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.ShareKind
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

@OptIn(ExperimentalCoroutinesApi::class)
class DrawerModelTest {

    private fun withModel(block: suspend TestScope.(DrawerModel, FakeAppPlatform) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime())
        platform.account.value = TEST_ACCOUNT
        block(DrawerModel(platform, backgroundScope), platform)
    }

    private fun DrawerState.names(kind: DrawerGroupKind): List<String> =
        groups.first { it.kind == kind }.calendars.map { it.name }

    @Test
    fun `own calendars and all kinds of shares are grouped, shares need no share kind`() = withModel { model, platform ->
        platform.calendars.value = listOf(
            testCalendar(1, "Persönlich"),
            testCalendar(2, "Familie", CalendarKind.SHARED, ShareKind.GROUP),
            testCalendar(3, "Ben", CalendarKind.SHARED, ShareKind.USER),
            testCalendar(4, "Verein", CalendarKind.SHARED, ShareKind.UNKNOWN),
            testCalendar(5, "Arbeit"),
        )
        val state = model.state.value
        assertEquals(listOf(DrawerGroupKind.OWN, DrawerGroupKind.SHARED), state.groups.map { it.kind })
        assertEquals(listOf("Persönlich", "Arbeit"), state.names(DrawerGroupKind.OWN))
        assertEquals(listOf("Familie", "Ben", "Verein"), state.names(DrawerGroupKind.SHARED))
    }

    @Test
    fun `FR-04 subscriptions have their own group and empty groups are left out`() = withModel { model, platform ->
        platform.calendars.value = listOf(
            testCalendar(1, "Persönlich"),
            testCalendar(2, "Schulferien", CalendarKind.SUBSCRIPTION, ShareKind.NONE, readOnly = true),
        )
        val state = model.state.value
        assertEquals(listOf(DrawerGroupKind.OWN, DrawerGroupKind.SUBSCRIPTIONS), state.groups.map { it.kind })
        assertTrue(state.calendar(CalendarId(2))!!.subscription)
        assertNull(state.calendar(CalendarId(9)))
    }

    @Test
    fun `no calendars means no groups`() = withModel { model, _ ->
        assertTrue(model.state.value.groups.isEmpty())
    }

    @Test
    fun `calendars keep the order of the server, then the name`() = withModel { model, platform ->
        platform.calendars.value = listOf(
            testCalendar(1, "Zeta", order = 2),
            testCalendar(2, "beta", order = 1),
            testCalendar(3, "Alpha", order = 1),
        )
        assertEquals(listOf("Alpha", "beta", "Zeta"), model.state.value.names(DrawerGroupKind.OWN))
    }

    @Test
    fun `read only comes from the rights and not from the name or the kind`() = withModel { model, platform ->
        platform.calendars.value = listOf(
            testCalendar(1, "Nur lesen im Namen"),
            testCalendar(2, "Verein", CalendarKind.SHARED, readOnly = true),
            testCalendar(3, "Familie", CalendarKind.SHARED),
        )
        val state = model.state.value
        assertFalse(state.calendar(CalendarId(1))!!.readOnly)
        assertTrue(state.calendar(CalendarId(2))!!.readOnly)
        assertFalse(state.calendar(CalendarId(3))!!.readOnly)
    }

    @Test
    fun `the switch hides and shows a calendar on this device`() = withModel { model, platform ->
        platform.calendars.value = listOf(testCalendar(1, "Persönlich"), testCalendar(2, "Arbeit"))
        assertFalse(model.state.value.calendar(CalendarId(1))!!.hidden)

        model.setVisible(CalendarId(1), false)
        assertTrue(model.state.value.calendar(CalendarId(1))!!.hidden)
        assertFalse(model.state.value.calendar(CalendarId(2))!!.hidden)
        assertTrue(platform.calendars.value.first { it.id == CalendarId(1) }.hidden)

        model.setVisible(CalendarId(1), true)
        assertFalse(model.state.value.calendar(CalendarId(1))!!.hidden)
    }

    @Test
    fun `a hidden calendar stays in the list`() = withModel { model, platform ->
        platform.calendars.value = listOf(testCalendar(1, "Verein", hidden = true))
        val row = model.state.value.calendar(CalendarId(1))
        assertNotNull(row)
        assertTrue(row.hidden)
    }

    @Test
    fun `a colour is set for this device and can be taken back`() = withModel { model, platform ->
        val server = 0xFF23824A.toInt()
        platform.calendars.value = listOf(testCalendar(1, "Persönlich", color = server))
        assertFalse(model.state.value.calendar(CalendarId(1))!!.hasColorOverride)

        val chosen = 0xFFD6336C.toInt()
        model.setColor(CalendarId(1), chosen)
        val changed = model.state.value.calendar(CalendarId(1))!!
        assertEquals(chosen, changed.color)
        assertTrue(changed.hasColorOverride)

        model.resetColor(CalendarId(1))
        val reset = model.state.value.calendar(CalendarId(1))!!
        assertEquals(server, reset.color)
        assertFalse(reset.hasColorOverride)
    }

    @Test
    fun `the account head shows initials, name and the host`() = withModel { model, platform ->
        platform.account.value = AccountView("https://nextcloud.example.org/", "anna", "Anna Muster", AccountState.ACTIVE)
        assertEquals(DrawerAccount("AM", "Anna Muster", "nextcloud.example.org"), model.state.value.account)
    }

    @Test
    fun `without a display name the login name is used`() = withModel { model, platform ->
        platform.account.value = AccountView("https://cloud.example.org/nc", "anna", "  ", AccountState.ACTIVE)
        assertEquals(DrawerAccount("A", "anna", "cloud.example.org/nc"), model.state.value.account)
    }

    @Test
    fun `initials of different names`() {
        assertEquals("AM", initialsOf("Anna Muster"))
        assertEquals("AB", initialsOf("anna maria beispiel"))
        assertEquals("A", initialsOf("anna"))
        assertEquals("?", initialsOf("   "))
    }

    @Test
    fun `the server is shown without scheme and trailing slash`() {
        assertEquals("nextcloud.example.org", serverWithoutScheme("https://nextcloud.example.org/"))
        assertEquals("nextcloud.example.org", serverWithoutScheme("HTTPS://nextcloud.example.org"))
        assertEquals("example.org/nextcloud", serverWithoutScheme(" https://example.org/nextcloud/ "))
    }

    @Test
    fun `the account head opens the account settings and closes the drawer`() = withModel { _, platform ->
        val controller = AppController(platform, backgroundScope, testTime())
        controller.openDrawer()
        assertTrue(controller.state.value.drawerOpen)

        controller.openAccountSettings()

        assertFalse(controller.state.value.drawerOpen)
        assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.ACCOUNT), controller.state.value.route)
    }
}
