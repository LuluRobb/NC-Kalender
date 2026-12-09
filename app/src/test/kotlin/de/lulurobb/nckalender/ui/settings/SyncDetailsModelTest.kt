package de.lulurobb.nckalender.ui.settings

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.sync.SyncReport
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.RejectedEvent
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TEST_NOW
import de.lulurobb.nckalender.state.testTime
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.state.TEST_CALENDAR
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The sync details (SY-05, SY-06, SY-10, 7.7, 7.10): overview, error kind, notices, rejected events and their actions. */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncDetailsModelTest {

    /** The fake where the two actions on rejected events can wait for the test. */
    private class Gated(val fake: FakeAppPlatform) : AppPlatform by fake {
        var gate: CompletableDeferred<Unit>? = null
        var fail: Throwable? = null

        /** The next this many calls of [rejectedEvents] return a flow that fails. */
        var rejectedFailures = 0

        override fun rejectedEvents(): Flow<List<RejectedEvent>> {
            if (rejectedFailures > 0) {
                rejectedFailures--
                return flow { throw IllegalStateException("db") }
            }
            return fake.rejectedEvents()
        }

        override suspend fun retryRejected(objectId: ObjectId) {
            gate?.await()
            fail?.let { throw it }
            fake.retryRejected(objectId)
        }

        override suspend fun takeServerVersion(objectId: ObjectId) {
            gate?.await()
            fail?.let { throw it }
            fake.takeServerVersion(objectId)
        }
    }

    private val messages = AppMessages()

    private fun withModel(block: suspend TestScope.(SyncDetailsModel, Gated) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val time = testTime()
        val fake = FakeAppPlatform(time)
        val platform = Gated(fake)
        block(SyncDetailsModel(platform, backgroundScope, time, messages), platform)
    }

    private fun overview(block: (SyncOverview) -> SyncOverview): SyncOverview = block(FakeAppPlatform.IDLE_OVERVIEW)

    private fun notice(id: Long, kind: NoticeKind, createdAt: Instant = TEST_NOW, acknowledged: Boolean = false, count: Int = 1) =
        Notice(id, kind, calendarName = "Verein", eventTitle = "Kundentermin", count = count, createdAt = createdAt, snackbarShown = true, acknowledged = acknowledged)

    private fun rejected(
        id: Long,
        title: String = "Kundentermin",
        time: EventTime = EventTime.Timed(Instant.parse("2026-12-14T13:00:00Z"), Instant.parse("2026-12-14T14:00:00Z"), "UTC"),
        known: Boolean = true,
    ) = RejectedEvent(
        EventDetail(
            ref = OccurrenceRef(ObjectId(id), ""),
            calendarId = TEST_CALENDAR,
            title = title,
            time = time,
            description = null,
            location = null,
            reminders = emptyList(),
            recurrence = RecurrenceInfo.None,
            canEdit = true,
            canDelete = true,
            isInvitation = false,
            hasConflict = false,
            uploadRejected = true,
        ),
        knownToServer = known,
    )

    // ---- Overview ----

    @Test
    fun `nothing happened yet`() = withModel { model, _ ->
        val state = model.state.value
        assertNull(state.lastSyncAt)
        assertEquals(0, state.pendingCount)
        assertEquals(SyncIssue.None, state.issue)
        assertNull(state.lastRun)
        assertEquals(SyncInterval.HOUR_1, state.interval)
        assertFalse(state.running)
        assertTrue(state.notices.isEmpty())
        assertTrue(state.rejected.isEmpty())
    }

    @Test
    fun `the last sync is told relative to the day`() = withModel { model, platform ->
        platform.fake.syncOverview.value = overview { it.copy(lastSuccessAt = TEST_NOW.minus(Duration.ofMinutes(5))) }
        val time = testTime()
        assertEquals(DayTime.Today(LocalTime.of(9, 55)), model.state.value.lastSyncAt?.let { dayTimeOf(it, time) })
        platform.fake.syncOverview.value = overview { it.copy(lastSuccessAt = TEST_NOW.minus(Duration.ofHours(15))) }
        assertEquals(DayTime.Yesterday(LocalTime.of(19, 0)), model.state.value.lastSyncAt?.let { dayTimeOf(it, time) })
        platform.fake.syncOverview.value = overview { it.copy(lastSuccessAt = TEST_NOW.minus(Duration.ofDays(3))) }
        assertEquals(DayTime.Earlier(LocalDate.of(2026, 12, 6), LocalTime.of(10, 0)), model.state.value.lastSyncAt?.let { dayTimeOf(it, time) })
    }

    @Test
    fun `pending and conflict counts are shown`() = withModel { model, platform ->
        platform.fake.syncOverview.value = overview { it.copy(pendingCount = 3, conflictCount = 1, rejectedCount = 2) }
        assertEquals(3, model.state.value.pendingCount)
        assertEquals(1, model.state.value.conflictCount)
    }

    @Test
    fun `the error row picks the most important cause`() {
        val base = FakeAppPlatform.IDLE_OVERVIEW
        assertEquals(SyncIssue.None, syncIssue(base))
        assertEquals(SyncIssue.UploadFailed, syncIssue(base.copy(lastUploadFailed = true)))
        assertEquals(SyncIssue.Offline, syncIssue(base.copy(offline = true, lastUploadFailed = true)))
        assertEquals(SyncIssue.Problem(SyncProblem.THROTTLED), syncIssue(base.copy(offline = true, problem = SyncProblem.THROTTLED)))
        assertEquals(SyncIssue.AuthRejected, syncIssue(base.copy(authInvalid = true, problem = SyncProblem.AUTH_INVALID, offline = true)))
    }

    @Test
    fun `the issue follows the platform`() = withModel { model, platform ->
        platform.fake.syncOverview.value = overview { it.copy(offline = true, pendingCount = 2) }
        assertEquals(SyncIssue.Offline, model.state.value.issue)
        platform.fake.syncOverview.value = overview { it.copy(problem = SyncProblem.SERVER_ERROR) }
        assertEquals(SyncIssue.Problem(SyncProblem.SERVER_ERROR), model.state.value.issue)
        platform.fake.syncOverview.value = FakeAppPlatform.IDLE_OVERVIEW
        assertEquals(SyncIssue.None, model.state.value.issue)
    }

    @Test
    fun `the last run summarizes the report`() = withModel { model, platform ->
        platform.fake.lastSyncReport.value = SyncReport(1, SyncTrigger.MANUAL, TEST_NOW, SyncOutcome.PARTIAL, null, uploaded = 2, downloaded = 5, newConflicts = 1, newRejected = 0)
        assertEquals(RunSummary(SyncOutcome.PARTIAL, 2, 5), model.state.value.lastRun)
    }

    // ---- Interval and sync now ----

    @Test
    fun `the interval is read and written through the settings`() = withModel { model, platform ->
        model.setInterval(SyncInterval.MIN_15)
        assertEquals(SyncInterval.MIN_15, platform.fake.settings.value.syncInterval)
        assertEquals(SyncInterval.MIN_15, model.state.value.interval)
        model.setInterval(SyncInterval.MANUAL)
        assertEquals(SyncInterval.MANUAL, model.state.value.interval)
    }

    @Test
    fun `sync now requests a manual run`() = withModel { model, platform ->
        platform.fake.syncOverview.value = FakeAppPlatform.overviewWaiting(TEST_NOW, seconds = 90, pending = 2)
        model.syncNow()
        assertEquals(listOf(SyncTrigger.MANUAL), platform.fake.syncRequests)
        assertEquals(0, model.state.value.pendingCount)
        assertEquals(TEST_NOW, model.state.value.lastSyncAt)
    }

    @Test
    fun `sync now does nothing while a run is going on`() = withModel { model, platform ->
        platform.fake.syncOverview.value = overview { it.copy(running = true) }
        assertTrue(model.state.value.running)
        model.syncNow()
        assertTrue(platform.fake.syncRequests.isEmpty())
    }

    // ---- Notices ----

    @Test
    fun `notices stay in the list until acknowledged and the newest comes first`() = withModel { model, platform ->
        platform.fake.notices.value = listOf(
            notice(1, NoticeKind.CALENDAR_GONE, createdAt = TEST_NOW.minus(Duration.ofHours(2))),
            notice(2, NoticeKind.WRITE_REVOKED, createdAt = TEST_NOW.minus(Duration.ofMinutes(5))),
            notice(3, NoticeKind.OBJECT_REJECTED, acknowledged = true),
        )
        assertEquals(listOf(2L, 1L), model.state.value.notices.map { it.id })
        model.acknowledge(2)
        assertEquals(listOf(1L), model.state.value.notices.map { it.id })
        assertTrue(platform.fake.notices.value.first { it.id == 2L }.acknowledged)
    }

    @Test
    fun `a note seen as snackbar is still listed`() = withModel { model, platform ->
        platform.fake.notices.value = listOf(notice(1, NoticeKind.CALENDAR_GONE))
        platform.fake.markNoticeShown(1)
        assertEquals(1, model.state.value.notices.size)
    }

    // ---- Rejected events ----

    @Test
    fun `a rejected event shows title, local time and calendar`() = withModel { model, platform ->
        platform.fake.calendars.value = listOf(calendarNamed(1, "Persönlich"))
        platform.fake.rejectedList.value = listOf(rejected(21))
        val row = model.state.value.rejected.single()
        assertEquals(ObjectId(21), row.objectId)
        assertEquals("Kundentermin", row.title)
        assertEquals(LocalDate.of(2026, 12, 14), row.date)
        assertEquals(LocalTime.of(13, 0), row.time)
        assertEquals("Persönlich", row.calendarName)
        assertFalse(row.busy)
        assertTrue(row.knownToServer)
    }

    @Test
    fun `an event the server never knew is marked`() = withModel { model, platform ->
        platform.fake.rejectedList.value = listOf(rejected(21, known = false), rejected(22))
        assertEquals(listOf(false, true), model.state.value.rejected.map { it.knownToServer })
    }

    @Test
    fun `toString hides titles, calendar names and notes (SE-02)`() = withModel { model, platform ->
        platform.fake.calendars.value = listOf(calendarNamed(1, "Geheimer Kalender"))
        platform.fake.rejectedList.value = listOf(rejected(21, "Geheimer Termin"))
        platform.fake.notices.value = listOf(notice(1, NoticeKind.OBJECT_REJECTED))
        val state = model.state.value
        assertFalse(state.toString().contains("Geheim"))
        assertFalse(state.toString().contains("Kundentermin"))
        assertFalse(state.rejected.single().toString().contains("Geheim"))
    }

    @Test
    fun `an all day rejected event has no time`() = withModel { model, platform ->
        platform.fake.rejectedList.value = listOf(rejected(22, time = EventTime.AllDay(LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 18))))
        val row = model.state.value.rejected.single()
        assertEquals(LocalDate.of(2026, 12, 18), row.date)
        assertNull(row.time)
        assertNull(row.calendarName)
    }

    @Test
    fun `retry hands the event to the platform and removes the row`() = withModel { model, platform ->
        platform.fake.rejectedList.value = listOf(rejected(21), rejected(22, "Zweiter"))
        platform.fake.syncOverview.value = overview { it.copy(rejectedCount = 2) }
        model.retry(ObjectId(21))
        assertEquals(listOf(ObjectId(21)), platform.fake.retriedObjects)
        assertEquals(listOf(ObjectId(22)), model.state.value.rejected.map { it.objectId })
        assertEquals(1, model.state.value.pendingCount)
    }

    @Test
    fun `take server version hands the event to the platform and removes the row`() = withModel { model, platform ->
        platform.fake.rejectedList.value = listOf(rejected(21))
        model.takeServerVersion(ObjectId(21))
        assertEquals(listOf(ObjectId(21)), platform.fake.takenServerVersions)
        assertTrue(model.state.value.rejected.isEmpty())
        assertTrue(platform.fake.retriedObjects.isEmpty())
    }

    @Test
    fun `a row is busy while its action runs and a double tap acts once`() = withModel { model, platform ->
        platform.fake.rejectedList.value = listOf(rejected(21), rejected(22, "Zweiter"))
        platform.gate = CompletableDeferred()
        model.retry(ObjectId(21))
        model.retry(ObjectId(21))
        model.takeServerVersion(ObjectId(21))
        assertEquals(listOf(true, false), model.state.value.rejected.map { it.busy })
        platform.gate!!.complete(Unit)
        assertEquals(listOf(ObjectId(21)), platform.fake.retriedObjects)
        assertTrue(platform.fake.takenServerVersions.isEmpty())
        assertEquals(listOf(ObjectId(22)), model.state.value.rejected.map { it.objectId })
    }

    @Test
    fun `a failing action frees the row again`() = withModel { model, platform ->
        platform.fake.rejectedList.value = listOf(rejected(21))
        platform.fail = IllegalStateException("db")
        model.retry(ObjectId(21))
        val row = model.state.value.rejected.single()
        assertFalse(row.busy)
        assertEquals(UiMessage.RejectedActionFailed, messages.message.value)
        platform.fail = null
        model.retry(ObjectId(21))
        assertTrue(model.state.value.rejected.isEmpty())
    }

    @Test
    fun `a failing take server version posts the failure message`() = withModel { model, platform ->
        platform.fake.rejectedList.value = listOf(rejected(21))
        platform.fail = IllegalStateException("db")
        model.takeServerVersion(ObjectId(21))
        assertEquals(UiMessage.RejectedActionFailed, messages.message.value)
        assertEquals(1, model.state.value.rejected.size)
    }

    @Test
    fun `a successful action posts nothing`() = withModel { model, platform ->
        platform.fake.rejectedList.value = listOf(rejected(21))
        model.retry(ObjectId(21))
        assertNull(messages.message.value)
    }

    @Test
    fun `a failing rejected flow is an error and not an empty list, and is read again on reload`() = runTest(UnconfinedTestDispatcher()) {
        val time = testTime()
        val fake = FakeAppPlatform(time)
        val platform = Gated(fake)
        platform.rejectedFailures = 1
        fake.rejectedList.value = listOf(rejected(21))
        val model = SyncDetailsModel(platform, backgroundScope, time, messages)
        assertTrue(model.state.value.rejectedLoadFailed)
        assertTrue(model.state.value.rejected.isEmpty())
        model.reloadRejected()
        assertFalse(model.state.value.rejectedLoadFailed)
        assertEquals(listOf(ObjectId(21)), model.state.value.rejected.map { it.objectId })
        // Nothing to repeat while the list works: no second subscription is needed.
        model.reloadRejected()
        assertFalse(model.state.value.rejectedLoadFailed)
    }

    private fun calendarNamed(id: Long, name: String) = CalendarInfo(
        id = CalendarId(id),
        displayName = name,
        color = 0xFF0878BA.toInt(),
        serverColor = null,
        colorOverride = null,
        kind = CalendarKind.OWN,
        shareKind = ShareKind.NONE,
        ownerName = null,
        rights = CalendarRights(canCreate = true, canModify = true, canDelete = true),
        components = setOf(ComponentType.VEVENT),
        hidden = false,
        order = 0,
        isServerDefault = true,
    )
}
