package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.account.SetupView
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals

class AppRouteTest {

    private val idle = SetupView.Done
    private val someTime = Instant.parse("2026-12-09T10:00:00Z")

    private fun route(
        account: Boolean = true,
        setup: SetupView = idle,
        permissions: Boolean = false,
        stack: List<InAppScreen> = emptyList(),
        tab: MainTab = MainTab.CALENDAR,
        page: SettingsPage? = null,
        reloginDismissed: Boolean = false,
    ) = computeRoute(if (account) TEST_ACCOUNT else null, setup, permissions, stack, tab, page, reloginDismissed)

    @Test
    fun `without an account the setup starts with the server entry`() {
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), route(account = false))
        assertEquals(
            AppRoute.Setup(SetupStep.SERVER_ENTRY),
            route(account = false, setup = SetupView.EnterServer("", null, relogin = false)),
        )
    }

    @Test
    fun `the setup steps map to the setup screens`() {
        assertEquals(AppRoute.Setup(SetupStep.WAITING), route(account = false, setup = SetupView.CheckingServer))
        assertEquals(
            AppRoute.Setup(SetupStep.WAITING),
            route(account = false, setup = SetupView.WaitingForBrowser("https://login.example.org/x", someTime, relogin = false)),
        )
        assertEquals(AppRoute.Setup(SetupStep.WAITING), route(account = false, setup = SetupView.Discovering))
    }

    @Test
    fun `a re-login is a setup screen above everything else`() {
        val stack = listOf(InAppScreen.Detail(TEST_REF))
        assertEquals(
            AppRoute.Setup(SetupStep.SERVER_ENTRY),
            route(setup = SetupView.EnterServer("https://nextcloud.example.org", null, relogin = true), stack = stack),
        )
        assertEquals(
            AppRoute.Setup(SetupStep.WAITING),
            route(setup = SetupView.WaitingForBrowser("https://login.example.org/x", someTime, relogin = true), stack = stack),
        )
    }

    @Test
    fun `a plain server entry state with an account is idle`() {
        assertEquals(
            AppRoute.Main(MainTab.CALENDAR, null),
            route(setup = SetupView.EnterServer("", null, relogin = false)),
        )
    }

    @Test
    fun `the permission step of the first run comes before the stack and the main view`() {
        val stack = listOf(InAppScreen.Licenses)
        assertEquals(AppRoute.Setup(SetupStep.PERMISSIONS), route(permissions = true, stack = stack))
    }

    @Test
    fun `a running flow wins over the permission step`() {
        assertEquals(AppRoute.Setup(SetupStep.WAITING), route(setup = SetupView.Discovering, permissions = true))
    }

    @Test
    fun `the top of the stack is the route`() {
        val session = FormSessionId(7)
        val source = ImportSource("BEGIN:VCALENDAR", "x.ics")
        assertEquals(AppRoute.Detail(TEST_REF), route(stack = listOf(InAppScreen.Detail(TEST_REF))))
        assertEquals(
            AppRoute.Form(session),
            route(stack = listOf(InAppScreen.Detail(TEST_REF), InAppScreen.Form(session))),
        )
        assertEquals(AppRoute.Recurrence, route(stack = listOf(InAppScreen.Form(session), InAppScreen.Recurrence)))
        assertEquals(AppRoute.LocationPicker, route(stack = listOf(InAppScreen.Form(session), InAppScreen.LocationPicker)))
        assertEquals(AppRoute.Import(source), route(stack = listOf(InAppScreen.Import(source))))
        assertEquals(AppRoute.Licenses, route(stack = listOf(InAppScreen.Licenses)))
        assertEquals(
            AppRoute.LicenseDetail("okhttp"),
            route(stack = listOf(InAppScreen.Licenses, InAppScreen.LicenseDetail("okhttp"))),
        )
    }

    @Test
    fun `without a stack the main view shows the tab and on the settings tab the page`() {
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), route())
        assertEquals(AppRoute.Main(MainTab.SETTINGS, null), route(tab = MainTab.SETTINGS))
        assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.SYNC), route(tab = MainTab.SETTINGS, page = SettingsPage.SYNC))
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), route(tab = MainTab.CALENDAR, page = SettingsPage.SYNC))
        assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.PERMISSIONS), route(tab = MainTab.SETTINGS, page = SettingsPage.PERMISSIONS))
    }

    @Test
    fun `the depth orders screens for the transition direction`() {
        val main = AppRoute.Main(MainTab.CALENDAR, null)
        val detail = AppRoute.Detail(OccurrenceRef(ObjectId(1), ""))
        val form = AppRoute.Form(FormSessionId(1))
        assert(main.depth < detail.depth)
        assert(detail.depth < form.depth)
        assert(form.depth < AppRoute.Recurrence.depth)
        assert(form.depth < AppRoute.LocationPicker.depth)
        assertEquals(AppRoute.Setup(SetupStep.WAITING).depth, main.depth)
    }

    @Test
    fun `a dismissed re-login shows the main view while the platform shows its server entry`() {
        val entry = SetupView.EnterServer("https://nextcloud.example.org", null, relogin = true)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), route(setup = entry, reloginDismissed = true))
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), route(setup = entry, reloginDismissed = false))
    }

    @Test
    fun `a dismissed re-login does not hide the other flow states or the first setup`() {
        assertEquals(AppRoute.Setup(SetupStep.WAITING), route(setup = SetupView.Discovering, reloginDismissed = true))
        assertEquals(
            AppRoute.Setup(SetupStep.SERVER_ENTRY),
            route(account = false, setup = SetupView.EnterServer("", null, relogin = false), reloginDismissed = true),
        )
    }

    @Test
    fun `a screen of a call from another app shows over a running re-login`() {
        val screen = InAppScreen.Licenses
        val args = { over: Boolean, account: Boolean, stack: List<InAppScreen> ->
            computeRoute(if (account) TEST_ACCOUNT else null, SetupView.CheckingServer, false, stack, MainTab.CALENDAR, null, false, over)
        }
        assertEquals(AppRoute.Licenses, args(true, true, listOf(screen)))
        // not for the normal app, not without an account, not without a screen
        assertEquals(AppRoute.Setup(SetupStep.WAITING), args(false, true, listOf(screen)))
        assertEquals(AppRoute.Setup(SetupStep.WAITING), args(true, false, listOf(screen)))
        assertEquals(AppRoute.Setup(SetupStep.WAITING), args(true, true, emptyList()))
    }
}
