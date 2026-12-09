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

/** ER-08: the bell of the drawer and the switch of the calendar settings (default off, shared and group calendars only). */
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

    private fun DrawerState.row(id: Long) = calendar(CalendarId(id))!!

    @Test
    fun `the bell is only on shared and group rows and is off by default`() = withEnv { drawer, _, _ ->
        assertFalse(drawer.state.value.row(1).canNotify)
        assertTrue(drawer.state.value.row(2).canNotify)
        assertTrue(drawer.state.value.row(3).canNotify)
        assertTrue(drawer.state.value.groups.flatMap { it.calendars }.none { it.notifyChanges })
    }

    @Test
    fun `the bell switches one calendar on and off`() = withEnv { drawer, _, _ ->
        drawer.setNotify(CalendarId(2), true)
        assertTrue(drawer.state.value.row(2).notifyChanges)
        assertFalse(drawer.state.value.row(3).notifyChanges)
        drawer.setNotify(CalendarId(2), false)
        assertFalse(drawer.state.value.row(2).notifyChanges)
    }

    @Test
    fun `the settings switch and the bell show the same state, an own calendar cannot be switched on`() = withEnv { drawer, admin, platform ->
        admin.setNotifyChanges(CalendarId(3), true)
        assertTrue(admin.current(CalendarId(3))!!.notifyChanges)
        assertTrue(drawer.state.value.row(3).notifyChanges)
        admin.setNotifyChanges(CalendarId(1), true)
        assertFalse(admin.current(CalendarId(1))!!.notifyChanges)
        assertEquals(listOf(false, false, true), platform.calendars.value.map { it.notifyChanges })
    }
}
