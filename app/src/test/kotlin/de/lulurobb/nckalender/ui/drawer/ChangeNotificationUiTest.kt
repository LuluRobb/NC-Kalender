package de.lulurobb.nckalender.ui.drawer

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.state.testTime
import de.lulurobb.nckalender.ui.calendars.CalendarAdminModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ER-08: the switch of the calendar settings (default off, shared and group calendars only). */
@OptIn(ExperimentalCoroutinesApi::class)
class ChangeNotificationUiTest {

    private fun withEnv(block: suspend TestScope.(DrawerModel, CalendarAdminModel, FakeAppPlatform) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime())
        platform.account.value = TEST_ACCOUNT
        platform.calendars.value = listOf(
            testCalendar(1, "Persoenlich"),
            testCalendar(2, "Familie", CalendarKind.SHARED, ShareKind.GROUP),
            testCalendar(3, "Ben", CalendarKind.SHARED, ShareKind.USER),
        )
        val controller = AppController(platform, backgroundScope, testTime())
        block(DrawerModel(platform, backgroundScope), CalendarAdminModel(platform, controller, backgroundScope), platform)
    }

    @Test
    fun `the settings switch is off by default and switches one shared or group calendar`() = withEnv { _, admin, _ ->
        assertTrue(listOf(1L, 2L, 3L).none { admin.current(CalendarId(it))!!.notifyChanges })
        admin.setNotifyChanges(CalendarId(2), true)
        assertTrue(admin.current(CalendarId(2))!!.notifyChanges)
        assertFalse(admin.current(CalendarId(3))!!.notifyChanges)
        admin.setNotifyChanges(CalendarId(2), false)
        assertFalse(admin.current(CalendarId(2))!!.notifyChanges)
    }

    @Test
    fun `an own calendar cannot be switched on`() = withEnv { _, admin, platform ->
        admin.setNotifyChanges(CalendarId(3), true)
        assertTrue(admin.current(CalendarId(3))!!.notifyChanges)
        admin.setNotifyChanges(CalendarId(1), true)
        assertFalse(admin.current(CalendarId(1))!!.notifyChanges)
        assertEquals(listOf(false, false, true), platform.calendars.value.map { it.notifyChanges })
    }
}
