package de.lulurobb.nckalender.wiring

import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.RestoredNavigation
import de.lulurobb.nckalender.state.SetupStep
import de.lulurobb.nckalender.state.SyncHint
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.state.TEST_REF
import de.lulurobb.nckalender.state.testTime
import de.lulurobb.nckalender.ui.drawer.modifiedConflict
import de.lulurobb.nckalender.ui.settings.LicenseSource
import de.lulurobb.nckalender.ui.settings.SettingsModels
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The wiring of the activity's state holders (AP-22a, AP-26) with a fake platform. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppScreensTest {

    private object NoLicenses : LicenseSource {
        override fun readList(): String = ""
        override fun readText(spdx: String): String? = null
    }

    private fun withScreens(
        account: Boolean = true,
        restored: RestoredNavigation? = null,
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
        val controller = AppController(platform, backgroundScope, time, restored = restored)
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
    fun `the day view reaches the controller and back leaves to the month of the day shown`() = withScreens { screens, _ ->
        val day = LocalDate.of(2026, 12, 14)
        screens.calendar.openDay(day)
        advanceTimeBy(5_000)
        assertEquals(CalendarMode.Day(day), screens.controller.state.value.calendarMode)

        // A swipe in the day view moves the model to the next day; the controller follows (AN-05).
        screens.calendar.setMode(CalendarMode.Day(day.plusDays(1)))
        assertEquals(CalendarMode.Day(day.plusDays(1)), screens.controller.state.value.calendarMode)

        assertTrue(screens.controller.onBack())

        val month = CalendarMode.Month(YearMonth.of(2026, 12), day.plusDays(1))
        assertEquals(month, screens.controller.state.value.calendarMode)
        assertEquals(month, screens.calendar.state.value.mode)
    }

    @Test
    fun `the undo of the snackbar is wired to the calendar model`() = withScreens { screens, _ ->
        assertEquals<Any>(screens.calendar::onChangeUndone, screens.controller.onChangeUndone)
    }

    @Test
    fun `the sync hint starts a re-login or opens the conflict dialog`() = withScreens { screens, platform ->
        screens.onSyncHint(SyncHint.AuthRejected)
        assertEquals(1, platform.reloginCalls)

        platform.conflictList.value = listOf(modifiedConflict(7))
        screens.onSyncHint(SyncHint.Conflict)
        assertNotNull(screens.controller.state.value.dialog)

        screens.controller.cancelDialog()
        screens.onSyncHint(SyncHint.Waiting(2))
        assertNull(screens.controller.state.value.dialog)
    }

    @Test
    fun `Loesen in the detail view opens the conflict dialog`() = withScreens { screens, platform ->
        platform.conflictList.value = listOf(modifiedConflict(1))
        screens.events.openDetail(TEST_REF)

        screens.events.resolveConflict(TEST_REF)

        assertNotNull(screens.controller.state.value.dialog)
    }

    @Test
    fun `a notification tap waits for the account and then opens the detail`() = withScreens(account = false) { screens, platform ->
        screens.openOccurrence(TEST_REF)
        assertTrue(screens.controller.state.value.route is AppRoute.Setup)

        platform.account.value = TEST_ACCOUNT
        platform.setup.value = SetupView.EnterServer("", null, false)

        assertEquals(AppRoute.Detail(TEST_REF), screens.controller.state.value.route)
    }

    @Test
    fun `a second tap on the same notification does not stack the detail twice`() = withScreens { screens, _ ->
        screens.openOccurrence(TEST_REF)
        screens.openOccurrence(TEST_REF)

        assertEquals(listOf<InAppScreen>(InAppScreen.Detail(TEST_REF)), screens.controller.state.value.stack)
    }

    @Test
    fun `lifecycle calls reach the platform, a rotation is no stop`() = withScreens { screens, platform ->
        screens.onStarted()
        screens.onResumed()
        assertEquals(1, platform.appStarts)
        assertEquals(1, platform.appResumes)
        assertEquals(1, platform.permissionRefreshes)

        screens.onStopped(changingConfigurations = true)
        assertEquals(0, platform.appStops)

        screens.onStopped(changingConfigurations = false)
        assertEquals(1, platform.appStops)
    }

    @Test
    fun `a restored process without an account shows the setup and starts fresh after the first run`() =
        withScreens(account = false, restored = RestoredNavigation(MainTab.SETTINGS, CalendarMode.Day(LocalDate.of(2026, 12, 1)))) { screens, platform ->
            assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), screens.controller.state.value.route)

            platform.setup.value = SetupView.Discovering
            platform.completeLogin(TEST_ACCOUNT)

            val state = screens.controller.state.value
            assertEquals(AppRoute.Setup(SetupStep.PERMISSIONS), state.route)
            assertEquals(MainTab.CALENDAR, state.tab)
            assertTrue(state.calendarMode !is CalendarMode.Day)
            assertEquals(state.calendarMode, screens.calendar.state.value.mode)
        }

    @Test
    fun `the start and resume of the recreated activity after a rotation do not count`() = withScreens { screens, platform ->
        screens.onStarted()
        screens.onResumed()
        screens.onStopped(changingConfigurations = true)
        screens.onStarted()
        screens.onResumed()
        assertEquals(1, platform.appStarts)
        assertEquals(1, platform.appResumes)

        screens.onStopped(changingConfigurations = false)
        screens.onStarted()
        screens.onResumed()
        assertEquals(2, platform.appStarts)
        assertEquals(2, platform.appResumes)
    }

    @Test
    fun `a waiting notification tap is dropped at a logout`() = withScreens { screens, platform ->
        // a re-login step is on screen, so the tap waits
        platform.setup.value = SetupView.CheckingServer
        screens.openOccurrence(TEST_REF)
        platform.account.value = null
        platform.setup.value = SetupView.EnterServer("", null, false)

        platform.account.value = TEST_ACCOUNT
        platform.setup.value = SetupView.Done

        assertTrue(screens.controller.state.value.stack.isEmpty())
    }
}
