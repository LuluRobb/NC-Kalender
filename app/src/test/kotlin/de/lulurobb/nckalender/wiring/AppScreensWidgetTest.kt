package de.lulurobb.nckalender.wiring

import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.FormSessionId
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.state.TEST_REF
import de.lulurobb.nckalender.state.testTime
import de.lulurobb.nckalender.ui.settings.LicenseSource
import de.lulurobb.nckalender.ui.settings.SettingsModels
import de.lulurobb.nckalender.widget.WidgetTarget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a tap on a widget does inside the app (WI-04): detail, day view and month view. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppScreensWidgetTest {

    private object NoLicenses : LicenseSource {
        override fun readList(): String = ""
        override fun readText(spdx: String): String? = null
    }

    private fun withScreens(
        account: Boolean = true,
        block: suspend TestScope.(AppScreens, FakeAppPlatform) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val time = testTime()
        val platform = FakeAppPlatform(time)
        if (account) {
            platform.account.value = TEST_ACCOUNT
            platform.setup.value = SetupView.Done
        } else {
            platform.setup.value = SetupView.EnterServer("", null, false)
        }
        val controller = AppController(platform, backgroundScope, time)
        val screens = AppScreens(
            controller = controller,
            scope = backgroundScope,
            time = time,
            settingsModels = { p, scope -> SettingsModels(p, scope, NoLicenses, "NC Kalender", time) },
            computeDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        block(screens, platform)
    }

    @Test
    fun `a tap on an event opens its detail`() = withScreens { screens, _ ->
        screens.openTarget(WidgetTarget.Occurrence(TEST_REF))
        assertEquals(AppRoute.Detail(TEST_REF), screens.controller.state.value.route)
    }

    @Test
    fun `a tap on a day opens the day view of that day`() = withScreens { screens, _ ->
        val day = LocalDate.of(2026, 12, 24)
        screens.openTarget(WidgetTarget.Day(day))
        advanceTimeBy(5_000)
        assertEquals(CalendarMode.Day(day), screens.controller.state.value.calendarMode)
        assertEquals(CalendarMode.Day(day), screens.calendar.state.value.mode)
    }

    @Test
    fun `a tap on the month title opens the month view with the date selected`() = withScreens { screens, _ ->
        val day = LocalDate.of(2027, 2, 3)
        screens.openTarget(WidgetTarget.Month(day))
        advanceTimeBy(5_000)
        assertEquals(CalendarMode.Month(YearMonth.of(2027, 2), day), screens.controller.state.value.calendarMode)
    }

    @Test
    fun `a day tap closes an open detail and leaves the settings tab`() = withScreens { screens, _ ->
        screens.controller.selectTab(MainTab.SETTINGS)
        screens.controller.openSettingsPage(SettingsPage.ABOUT)
        screens.controller.openDetail(TEST_REF)

        val day = LocalDate.of(2026, 12, 14)
        screens.openTarget(WidgetTarget.Day(day))
        advanceTimeBy(5_000)

        val state = screens.controller.state.value
        assertEquals(emptyList<InAppScreen>(), state.stack)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), state.route)
        assertEquals(CalendarMode.Day(day), state.calendarMode)
    }

    @Test
    fun `a day tap keeps an open form unchanged and opens after the form was closed`() = withScreens { screens, _ ->
        screens.controller.openForm(FormSessionId(1))
        val before = screens.controller.state.value.stack
        val day = LocalDate.of(2026, 12, 14)

        screens.openTarget(WidgetTarget.Day(day))
        advanceTimeBy(5_000)

        assertEquals(before, screens.controller.state.value.stack)
        assertTrue(screens.controller.state.value.calendarMode !is CalendarMode.Day)

        screens.controller.popScreen()
        advanceTimeBy(5_000)
        assertEquals(CalendarMode.Day(day), screens.controller.state.value.calendarMode)
    }

    @Test
    fun `an event tap does not open over an open form but after it`() = withScreens { screens, _ ->
        screens.controller.openForm(FormSessionId(1))
        val before = screens.controller.state.value.stack

        screens.openTarget(WidgetTarget.Occurrence(TEST_REF))
        assertEquals(before, screens.controller.state.value.stack)

        screens.controller.popScreen()
        assertEquals(AppRoute.Detail(TEST_REF), screens.controller.state.value.route)
    }

    @Test
    fun `a day tap waits for the account`() = withScreens(account = false) { screens, platform ->
        val day = LocalDate.of(2026, 12, 14)
        screens.openTarget(WidgetTarget.Day(day))
        assertTrue(screens.controller.state.value.route is AppRoute.Setup)

        platform.account.value = TEST_ACCOUNT
        platform.setup.value = SetupView.EnterServer("", null, false)
        advanceTimeBy(5_000)

        assertEquals(CalendarMode.Day(day), screens.controller.state.value.calendarMode)
    }
}
