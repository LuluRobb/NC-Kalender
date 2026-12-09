package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FakeAppPlatformTest {

    private val calendar = CalendarInfo(
        id = CalendarId(1), displayName = "Persönlich", color = 0xFF2D6FD6.toInt(), serverColor = 0xFF2D6FD6.toInt(),
        colorOverride = null, kind = CalendarKind.OWN, shareKind = ShareKind.NONE, ownerName = null,
        rights = CalendarRights(canCreate = true, canModify = true, canDelete = true),
        components = setOf(ComponentType.VEVENT), hidden = false, order = 0, isServerDefault = true,
    )

    private fun occurrence(id: Long, time: EventTime) = Occurrence(
        ref = OccurrenceRef(ObjectId(id), ""), calendarId = CalendarId(1), title = "Termin $id", location = null,
        time = time, color = calendar.color, isRecurring = false, readOnly = false, hasConflict = false,
    )

    @Test
    fun `occurrences are filtered by the requested range`() = runTest {
        val platform = FakeAppPlatform(testTime())
        val inside = occurrence(1, EventTime.Timed(Instant.parse("2026-12-09T10:00:00Z"), Instant.parse("2026-12-09T11:00:00Z"), "UTC"))
        val before = occurrence(2, EventTime.Timed(Instant.parse("2026-12-01T10:00:00Z"), Instant.parse("2026-12-01T11:00:00Z"), "UTC"))
        val allDay = occurrence(3, EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 9)))
        platform.occurrenceList.value = listOf(inside, before, allDay)
        val result = platform.occurrences(Instant.parse("2026-12-09T00:00:00Z"), Instant.parse("2026-12-10T00:00:00Z")).first()
        assertEquals(listOf(inside, allDay), result)
    }

    @Test
    fun `settings, calendar and notice actions change the state`() {
        val platform = FakeAppPlatform(testTime())
        platform.updateSettings { it.copy(showWeekNumbers = false) }
        assertEquals(false, platform.settings.value.showWeekNumbers)
        platform.calendars.value = listOf(calendar)
        platform.setCalendarHidden(CalendarId(1), true)
        assertTrue(platform.calendars.value.single().hidden)
        platform.setCalendarColor(CalendarId(1), 0xFFD6336C.toInt())
        assertEquals(0xFFD6336C.toInt(), platform.calendars.value.single().color)
        platform.setCalendarColor(CalendarId(1), null)
        assertEquals(calendar.serverColor, platform.calendars.value.single().color)
    }

    @Test
    fun `new event fields use the start, the end and the default duration`() = runTest {
        val platform = FakeAppPlatform(testTime())
        platform.calendars.value = listOf(calendar)
        val start = LocalDateTime.of(2026, 12, 10, 14, 0)
        val fields = platform.newEventFields(start, null, allDay = false)
        val time = fields.time as EventTime.Timed
        assertEquals(Instant.parse("2026-12-10T14:00:00Z"), time.start)
        assertEquals(Instant.parse("2026-12-10T15:00:00Z"), time.end)
        assertEquals(CalendarId(1), fields.calendarId)
        val allDay = platform.newEventFields(start, start, allDay = true).time
        assertEquals(EventTime.AllDay(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10)), allDay)
    }

    @Test
    fun `change calls are recorded and return the configured result`() = runTest {
        val platform = FakeAppPlatform(testTime())
        val fields = platform.newEventFields(null, null, allDay = false)
        assertTrue(platform.createEvent(fields) is ChangeResult.Saved)
        platform.rejectChanges(ChangeRejection.READ_ONLY)
        assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), platform.deleteEvent(OccurrenceRef(ObjectId(1), ""), SeriesScope.ALL))
        assertEquals(1, platform.createdEvents.size)
        assertEquals(1, platform.deletedEvents.size)
    }

    @Test
    fun `actions are recorded`() = runTest {
        val platform = FakeAppPlatform(testTime())
        platform.requestSync(SyncTrigger.MANUAL)
        platform.submitServer("nextcloud.example.org")
        platform.startRelogin()
        platform.checkForUpdate()
        platform.refreshPermissions()
        assertEquals(listOf(SyncTrigger.MANUAL), platform.syncRequests)
        assertEquals(listOf("nextcloud.example.org"), platform.submittedServers)
        assertEquals(1, platform.reloginCalls)
        assertEquals(1, platform.updateChecks)
        assertEquals(1, platform.permissionRefreshes)
        platform.account.value = TEST_ACCOUNT
        platform.logout()
        assertEquals(1, platform.logoutCalls)
        assertEquals(null, platform.account.value)
    }
}
