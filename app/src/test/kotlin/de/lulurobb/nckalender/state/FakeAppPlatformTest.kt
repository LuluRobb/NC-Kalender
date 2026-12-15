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
import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.UndoToken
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
        kind = CalendarKind.OWN, shareKind = ShareKind.NONE, ownerName = null,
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

    private val platform get() = FakeAppPlatform(testTime())

    private suspend fun FakeAppPlatform.newEvent(title: String, calendar: CalendarId = CalendarId(1)): OccurrenceRef {
        val fields = newEventFields(LocalDateTime.of(2026, 12, 10, 14, 0), null, allDay = false).copy(title = title, calendarId = calendar)
        assertTrue(createEvent(fields) is ChangeResult.Saved)
        return occurrenceList.value.last().ref
    }

    @Test
    fun `a created event appears in the occurrences and the detail, and waits for the upload`() = runTest {
        val fake = platform
        fake.calendars.value = listOf(calendar)
        val ref = fake.newEvent("Teamrunde")
        assertEquals("Teamrunde", fake.occurrenceList.value.single().title)
        assertEquals("Teamrunde", fake.details.value.getValue(ref).title)
        assertEquals(1, fake.syncOverview.value.pendingCount)
    }

    @Test
    fun `update, move and delete change the lists and undo brings them back`() = runTest {
        val fake = platform
        fake.calendars.value = listOf(calendar)
        val ref = fake.newEvent("Teamrunde")
        val fields = fake.fieldsForEdit(ref, SeriesScope.ALL)!!.copy(title = "Neu")
        val updated = fake.updateEvent(ref, SeriesScope.ALL, fields) as ChangeResult.Saved
        assertEquals("Neu", fake.occurrenceList.value.single().title)
        val newTime = EventTime.Timed(Instant.parse("2026-12-11T09:00:00Z"), Instant.parse("2026-12-11T10:00:00Z"), "UTC")
        val moved = fake.moveEvent(ref, SeriesScope.THIS, newTime) as ChangeResult.Saved
        assertEquals(newTime, fake.occurrenceList.value.single().time)
        val deleted = fake.deleteEvent(ref, SeriesScope.ALL) as ChangeResult.Saved
        assertTrue(fake.occurrenceList.value.isEmpty())
        assertTrue(fake.details.value.isEmpty())

        assertTrue(fake.undo(deleted.undo!!) is ChangeResult.Saved)
        assertEquals(newTime, fake.occurrenceList.value.single().time)
        fake.undo(moved.undo!!)
        assertEquals("Neu", fake.occurrenceList.value.single().title)
        fake.undo(updated.undo!!)
        assertEquals("Teamrunde", fake.occurrenceList.value.single().title)
    }

    @Test
    fun `an unknown token and a used token are refused`() = runTest {
        val fake = platform
        assertEquals(ChangeResult.Rejected(ChangeRejection.NOT_FOUND), fake.undo(UndoToken(77)))
        val token = (fake.createEvent(fake.newEventFields(null, null, false)) as ChangeResult.Saved).undo!!
        assertTrue(fake.undo(token) is ChangeResult.Saved)
        assertEquals(ChangeResult.Rejected(ChangeRejection.NOT_FOUND), fake.undo(token))
    }

    @Test
    fun `changes are refused for a read only calendar, an unknown event and an end before the start`() = runTest {
        val fake = platform
        val readOnly = calendar.copy(id = CalendarId(2), rights = CalendarRights(canCreate = false, canModify = false, canDelete = false))
        fake.calendars.value = listOf(calendar, readOnly)
        val ref = fake.newEvent("Teamrunde")
        val fields = fake.newEventFields(null, null, false)
        assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), fake.createEvent(fields.copy(calendarId = CalendarId(2))))
        assertEquals(
            ChangeResult.Rejected(ChangeRejection.NOT_FOUND),
            fake.deleteEvent(OccurrenceRef(ObjectId(404), ""), SeriesScope.ALL),
        )
        val backwards = fields.copy(time = EventTime.Timed(Instant.parse("2026-12-11T10:00:00Z"), Instant.parse("2026-12-11T09:00:00Z"), "UTC"))
        assertEquals(ChangeResult.Rejected(ChangeRejection.END_BEFORE_START), fake.updateEvent(ref, SeriesScope.ALL, backwards))
        assertEquals(1, fake.occurrenceList.value.size)
    }

    @Test
    fun `the series scopes of delete follow the scope`() = runTest {
        val fake = platform
        val day1 = EventTime.Timed(Instant.parse("2026-12-10T10:00:00Z"), Instant.parse("2026-12-10T11:00:00Z"), "UTC")
        val day2 = EventTime.Timed(Instant.parse("2026-12-11T10:00:00Z"), Instant.parse("2026-12-11T11:00:00Z"), "UTC")
        val day3 = EventTime.Timed(Instant.parse("2026-12-12T10:00:00Z"), Instant.parse("2026-12-12T11:00:00Z"), "UTC")
        val refs = listOf("a", "b", "c").map { OccurrenceRef(ObjectId(5), it) }
        fake.occurrenceList.value = listOf(day1, day2, day3).mapIndexed { i, t ->
            Occurrence(refs[i], CalendarId(1), "Serie", null, t, 0, isRecurring = true, readOnly = false, hasConflict = false)
        }
        fake.deleteEvent(refs[1], SeriesScope.THIS)
        assertEquals(listOf(refs[0], refs[2]), fake.occurrenceList.value.map { it.ref })
        fake.deleteEvent(refs[2], SeriesScope.THIS_AND_FOLLOWING)
        assertEquals(listOf(refs[0]), fake.occurrenceList.value.map { it.ref })
        fake.deleteEvent(refs[0], SeriesScope.ALL)
        assertTrue(fake.occurrenceList.value.isEmpty())
    }

    @Test
    fun `allowed scopes honour recurrence and day shifts of custom rules`() = runTest {
        val fake = platform
        val single = OccurrenceRef(ObjectId(1), "")
        val series = OccurrenceRef(ObjectId(2), "x")
        fun occurrence(ref: OccurrenceRef, recurring: Boolean) = Occurrence(
            ref, CalendarId(1), "t", null, EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 9)), 0,
            isRecurring = recurring, readOnly = false, hasConflict = false,
        )
        fake.occurrenceList.value = listOf(occurrence(single, false), occurrence(series, true))
        assertEquals(setOf(SeriesScope.ALL), fake.allowedScopes(single, dayShift = false))
        assertEquals(SeriesScope.entries.toSet(), fake.allowedScopes(series, dayShift = true))
        fake.details.value = mapOf(
            series to EventDetail(
                series, CalendarId(1), "t", EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 9)), null, null,
                emptyList(), RecurrenceInfo.Custom("FREQ=MONTHLY;BYSETPOS=2"), canEdit = true, canDelete = true,
                isInvitation = false, hasConflict = false, uploadRejected = false,
            ),
        )
        assertEquals(setOf(SeriesScope.THIS, SeriesScope.THIS_AND_FOLLOWING), fake.allowedScopes(series, dayShift = true))
        assertEquals(SeriesScope.entries.toSet(), fake.allowedScopes(series, dayShift = false))
        fake.allowedScopeSet = setOf(SeriesScope.THIS)
        assertEquals(setOf(SeriesScope.THIS), fake.allowedScopes(series, dayShift = false))
    }

    @Test
    fun `an all day default is one day even late in the evening`() = runTest {
        val fake = platform
        val late = LocalDateTime.of(2026, 12, 9, 23, 30)
        assertEquals(EventTime.AllDay(late.toLocalDate(), late.toLocalDate()), fake.newEventFields(late, null, allDay = true).time)
        val explicit = fake.newEventFields(late, LocalDateTime.of(2026, 12, 11, 0, 0), allDay = true).time
        assertEquals(EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11)), explicit)
    }

    @Test
    fun `sync clears the waiting changes unless offline or rejected`() {
        val fake = platform
        fake.syncOverview.value = FakeAppPlatform.overviewWaiting(TEST_NOW, 120, pending = 2)
        fake.requestSync(SyncTrigger.MANUAL)
        assertEquals(0, fake.syncOverview.value.pendingCount)
        assertEquals(TEST_NOW, fake.syncOverview.value.lastSuccessAt)
        assertEquals(2, fake.lastSyncReport.value?.uploaded)
        fake.syncOverview.value = FakeAppPlatform.overviewWaiting(TEST_NOW, 120, pending = 2).copy(offline = true)
        fake.requestSync(SyncTrigger.MANUAL)
        assertEquals(2, fake.syncOverview.value.pendingCount)
        fake.syncOverview.value = FakeAppPlatform.overviewWaiting(TEST_NOW, 120, pending = 2).copy(authInvalid = true)
        fake.requestSync(SyncTrigger.MANUAL)
        assertEquals(2, fake.syncOverview.value.pendingCount)
    }

    @Test
    fun `retrying or taking the server version shrinks the rejected list`() = runTest {
        val fake = platform
        fun detail(id: Long) = EventDetail(
            OccurrenceRef(ObjectId(id), ""), CalendarId(1), "t", EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 9)),
            null, null, emptyList(), RecurrenceInfo.None, canEdit = true, canDelete = true, isInvitation = false,
            hasConflict = false, uploadRejected = true,
        )
        fake.rejectedList.value = listOf(RejectedEvent(detail(1), true), RejectedEvent(detail(2), false))
        fake.syncOverview.value = FakeAppPlatform.IDLE_OVERVIEW.copy(rejectedCount = 2)
        fake.retryRejected(ObjectId(1))
        assertEquals(listOf(ObjectId(2)), fake.rejectedList.value.map { it.detail.ref.objectId })
        assertEquals(1, fake.syncOverview.value.rejectedCount)
        assertEquals(1, fake.syncOverview.value.pendingCount)
        fake.takeServerVersion(ObjectId(2))
        assertTrue(fake.rejectedList.value.isEmpty())
        assertEquals(0, fake.syncOverview.value.rejectedCount)
    }

    @Test
    fun `the setup moves through realistic states`() = runTest {
        val fake = platform
        fake.setup.value = SetupView.EnterServer("", null, relogin = false)
        fake.submitServer("")
        assertEquals(SetupView.EnterServer("", SetupError.EMPTY_ADDRESS, relogin = false), fake.setup.value)
        fake.submitServer("http://nextcloud.example.org")
        assertEquals(SetupError.HTTPS_REQUIRED, (fake.setup.value as SetupView.EnterServer).error)
        fake.submitServer("https://nextcloud.example.org")
        val waiting = fake.setup.value as SetupView.WaitingForBrowser
        assertEquals(false, waiting.relogin)
        fake.cancelLogin()
        // Like SetupFlow.doCancel: the entry shows the address of the cancelled login again.
        assertEquals(SetupView.EnterServer("https://nextcloud.example.org", null, relogin = false), fake.setup.value)
        fake.completeLogin(TEST_ACCOUNT)
        assertEquals(SetupView.Done, fake.setup.value)
        assertEquals(TEST_ACCOUNT, fake.account.value)
    }

    @Test
    fun `a re-login keeps its flag through submit and cancel and logout resets everything`() = runTest {
        val fake = platform
        fake.account.value = TEST_ACCOUNT.copy(state = AccountState.AUTH_INVALID)
        fake.startRelogin()
        assertEquals(SetupView.EnterServer(TEST_ACCOUNT.server, null, relogin = true), fake.setup.value)
        fake.submitServer(TEST_ACCOUNT.server)
        assertEquals(true, (fake.setup.value as SetupView.WaitingForBrowser).relogin)
        fake.cancelLogin()
        assertEquals(SetupView.EnterServer(TEST_ACCOUNT.server, null, relogin = true), fake.setup.value)
        fake.calendars.value = listOf(calendar)
        fake.newEvent("x")
        fake.logout()
        assertEquals(null, fake.account.value)
        assertEquals(SetupView.EnterServer("", null, relogin = false), fake.setup.value)
        assertTrue(fake.calendars.value.isEmpty())
        assertTrue(fake.occurrenceList.value.isEmpty())
        assertEquals(FakeAppPlatform.IDLE_OVERVIEW, fake.syncOverview.value)
    }

    @Test
    fun `KO-12 the fake starts without pictures, takes new ones and counts the refresh requests`() {
        val fake = FakeAppPlatform()
        assertTrue(fake.accountAvatars.value.isEmpty())
        assertEquals(0, fake.avatarRefreshRequests)
        fake.accountAvatars.value = mapOf(1 to AccountAvatar(1, "/data/a1_avatar.png", 1))
        fake.refreshAccountAvatars()
        fake.refreshAccountAvatars()
        assertEquals(1, fake.accountAvatars.value.getValue(1).key)
        assertEquals(2, fake.avatarRefreshRequests)
    }
}
