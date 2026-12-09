package de.lulurobb.nckalender.core.store

import de.lulurobb.nckalender.core.DAY_MS
import de.lulurobb.nckalender.core.HOUR_MS
import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.core.addAccount
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.addOccurrence
import de.lulurobb.nckalender.core.calendar.CalendarPalette
import de.lulurobb.nckalender.core.withEnv
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.model.sync.SyncProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Rows to `:model` types (3.3) and the flows the UI observes (SY-03, SY-09). */
class LocalStoreMappingTest {

    private val derived = ObjectDerived(summary = "Object title", location = "Object place")
    private val rangeFrom = T0.minusSeconds(3600)
    private val rangeTo = T0.plusSeconds(86_400)

    private fun de.lulurobb.nckalender.core.TestEnv.event(cal: Long, name: String, state: String = "CLEAN"): ObjectId {
        val id = store.insertServerObject(CalendarId(cal), "/cal/$name.ics", "uid-$name", ComponentType.VEVENT, "\"$name\"", "text", derived, T0)
        if (state != "CLEAN") db.calendarObjectQueries.setObjectState(state, id.value)
        return id
    }

    @Test
    fun `KA-01 a calendar row becomes a CalendarInfo with rights, kind and components`() = withEnv { env ->
        val id = env.db.addCalendar(
            href = "/cal/team/", name = "Team", serverColor = 0xFF123456, sortOrder = 3, kind = "SHARED",
            canCreate = false, canModify = true, canDelete = false, components = "VEVENT,VTODO",
        )
        val info = env.store.calendar(CalendarId(id))!!
        assertEquals("Team", info.displayName)
        assertEquals(CalendarKind.SHARED, info.kind)
        assertEquals(ShareKind.UNKNOWN, info.shareKind)
        assertEquals(CalendarRights(canCreate = false, canModify = true, canDelete = false), info.rights)
        assertEquals(setOf(ComponentType.VEVENT, ComponentType.VTODO), info.components)
        assertEquals(3, info.order)
        assertFalse(info.hidden)
        assertFalse(info.isServerDefault)
    }

    @Test
    fun `an empty component list means everything is allowed`() = withEnv { env ->
        val id = env.db.addCalendar(components = "")
        assertEquals(
            setOf(ComponentType.VEVENT, ComponentType.VTODO, ComponentType.VJOURNAL),
            env.store.calendar(CalendarId(id))!!.components,
        )
    }

    @Test
    fun `KA-03 the colour is the server colour, else the palette colour`() = withEnv { env ->
        val withServer = CalendarId(env.db.addCalendar(href = "/cal/a/", serverColor = 0xFF123456))
        val withoutServer = CalendarId(env.db.addCalendar(href = "/cal/b/", serverColor = null))
        assertEquals(0xFF123456.toInt(), env.store.calendar(withServer)!!.color)
        assertEquals(0xFF123456.toInt(), env.store.calendar(withServer)!!.serverColor)
        assertEquals(CalendarPalette.colorFor(withoutServer.value), env.store.calendar(withoutServer)!!.color)
        assertNull(env.store.calendar(withoutServer)!!.serverColor)
    }

    @Test
    fun `a legacy override from older builds is ignored`() = withEnv { env ->
        val withServer = env.db.addCalendar(href = "/cal/a/", serverColor = 0xFF123456)
        val withoutServer = env.db.addCalendar(href = "/cal/b/", serverColor = null)
        env.db.calendarQueries.updateCalendarColorOverride(0xFFD6336CL, withServer)
        env.db.calendarQueries.updateCalendarColorOverride(0xFFD6336CL, withoutServer)
        // The calendar shows the server colour, or the palette colour without one.
        assertEquals(0xFF123456.toInt(), env.store.calendar(CalendarId(withServer))!!.color)
        assertEquals(CalendarPalette.colorFor(withoutServer), env.store.calendar(CalendarId(withoutServer))!!.color)
        // So do its occurrences in a range.
        val one = env.event(withServer, "e1")
        val two = env.event(withoutServer, "e2")
        val start = T0.toEpochMilli()
        env.db.addOccurrence(one.value, withServer, start, start + HOUR_MS)
        env.db.addOccurrence(two.value, withoutServer, start, start + HOUR_MS)
        val colors = env.store.occurrences(rangeFrom, rangeTo).associate { it.ref.objectId to it.color }
        assertEquals(0xFF123456.toInt(), colors[one])
        assertEquals(CalendarPalette.colorFor(withoutServer), colors[two])
    }

    @Test
    fun `palette colours repeat by calendar number`() {
        assertEquals(CalendarPalette.COLORS[0], CalendarPalette.colorFor(1))
        assertEquals(CalendarPalette.COLORS[7], CalendarPalette.colorFor(8))
        assertEquals(CalendarPalette.COLORS[0], CalendarPalette.colorFor(9))
    }

    @Test
    fun `TE-15 the default calendar of the account is marked, ignoring a trailing slash`() = withEnv { env ->
        val a = CalendarId(env.db.addCalendar(href = "/cal/a/"))
        val b = CalendarId(env.db.addCalendar(href = "/cal/b/"))
        assertFalse(env.store.calendar(a)!!.isServerDefault)
        env.db.addAccount(defaultCalendarHref = "/cal/b")
        assertEquals(listOf(false, true), env.store.calendars().map { it.isServerDefault })
        assertEquals(b, env.store.calendars().single { it.isServerDefault }.id)
    }

    @Test
    fun `the calendar list is ordered by sort order`() = withEnv { env ->
        env.db.addCalendar(href = "/cal/z/", name = "Z", sortOrder = 1)
        env.db.addCalendar(href = "/cal/a/", name = "A", sortOrder = 5)
        env.db.addCalendar(href = "/cal/m/", name = "M", sortOrder = 2)
        assertEquals(listOf("Z", "M", "A"), env.store.calendars().map { it.displayName })
    }

    @Test
    fun `SY-03 the calendar flow emits again after a change`() = runTest {
        withEnv { env ->
            val seen = mutableListOf<List<String>>()
            val job = backgroundScope.launch(Dispatchers.Unconfined) { env.store.observeCalendars().collect { list -> seen += list.map { it.displayName } } }
            val id = env.db.addCalendar(href = "/cal/a/", name = "First")
            env.db.calendarQueries.updateCalendarHidden(true, id)
            env.db.addAccount(defaultCalendarHref = "/cal/a/")
            job.cancel()
            assertEquals(listOf(0, 1, 1, 1), seen.map { it.size })
            assertEquals(listOf("First"), seen.last())
        }
    }

    @Test
    fun `an occurrence row becomes an Occurrence with colour, flags and times`() = withEnv { env ->
        val cal = env.db.addCalendar(serverColor = 0xFF23824A)
        val id = env.event(cal, "e1")
        val start = T0.toEpochMilli()
        env.db.addOccurrence(id.value, cal, start, start + HOUR_MS, zoneId = "Europe/Berlin")

        val list = env.store.occurrences(rangeFrom, rangeTo)
        assertEquals(
            listOf(
                Occurrence(
                    ref = OccurrenceRef(id, ""),
                    calendarId = CalendarId(cal),
                    title = "Object title",
                    location = "Object place",
                    time = EventTime.Timed(T0, T0.plusSeconds(3600), "Europe/Berlin"),
                    color = 0xFF23824A.toInt(),
                    isRecurring = false,
                    readOnly = false,
                    hasConflict = false,
                ),
            ),
            list,
        )
    }

    @Test
    fun `an all-day occurrence uses the epoch days`() = withEnv { env ->
        val cal = env.db.addCalendar()
        val id = env.event(cal, "e1")
        val day = LocalDate.of(2026, 1, 15).toEpochDay()
        env.db.addOccurrence(id.value, cal, day * DAY_MS, (day + 2) * DAY_MS, allDay = true, startDay = day, endDay = day + 1)
        val time = env.store.occurrences(rangeFrom, rangeTo).single().time
        assertEquals(EventTime.AllDay(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 16)), time)
    }

    @Test
    fun `TE-14 occurrences of a read-only calendar and invitations are read only`() = withEnv { env ->
        val ro = env.db.addCalendar(href = "/cal/ro/", canModify = false, canCreate = false, canDelete = false)
        val rw = env.db.addCalendar(href = "/cal/rw/")
        val a = env.event(ro, "a")
        val b = env.event(rw, "b")
        val c = env.store.insertServerObject(CalendarId(rw), "/cal/rw/c.ics", "uid-c", ComponentType.VEVENT, "\"c\"", "t", derived.copy(isInvitation = true), T0)
        val start = T0.toEpochMilli()
        for ((n, id) in listOf(a, b, c).withIndex()) env.db.addOccurrence(id.value, if (id == a) ro else rw, start + n, start + HOUR_MS)

        val byObject = env.store.occurrences(rangeFrom, rangeTo).associateBy { it.ref.objectId }
        assertTrue(byObject.getValue(a).readOnly)
        assertFalse(byObject.getValue(b).readOnly)
        assertTrue(byObject.getValue(c).readOnly)
    }

    @Test
    fun `SY-08 an occurrence of a conflicted object is flagged`() = withEnv { env ->
        val cal = env.db.addCalendar()
        val id = env.event(cal, "e", state = "CONFLICT")
        env.db.addOccurrence(id.value, cal, T0.toEpochMilli(), T0.toEpochMilli() + HOUR_MS)
        assertTrue(env.store.occurrences(rangeFrom, rangeTo).single().hasConflict)
    }

    @Test
    fun `an occurrence takes the title of its override and an empty location becomes null`() = withEnv { env ->
        val cal = env.db.addCalendar()
        val id = env.event(cal, "e")
        val start = T0.toEpochMilli()
        env.db.occurrenceQueries.insertOccurrence(
            id.value, "20260115T100000Z", cal, start, start + HOUR_MS, false, start / DAY_MS, start / DAY_MS, false,
            zoneId = null, summary = "Override title", location = "", isOverride = true,
        )
        val occurrence = env.store.occurrences(rangeFrom, rangeTo).single()
        assertEquals("Override title", occurrence.title)
        assertNull(occurrence.location)
        assertEquals("20260115T100000Z", occurrence.ref.recurrenceKey)
    }

    @Test
    fun `KA-02 hidden calendars and tombstones do not show`() = withEnv { env ->
        val shown = env.db.addCalendar(href = "/cal/a/")
        val hidden = env.db.addCalendar(href = "/cal/b/", hidden = true)
        val a = env.event(shown, "a")
        val b = env.event(hidden, "b")
        val c = env.event(shown, "c")
        val start = T0.toEpochMilli()
        env.db.addOccurrence(a.value, shown, start, start + HOUR_MS)
        env.db.addOccurrence(b.value, hidden, start, start + HOUR_MS)
        env.db.addOccurrence(c.value, shown, start, start + HOUR_MS)
        env.db.calendarObjectQueries.setObjectDeletedFlag(true, c.value)
        assertEquals(listOf(a), env.store.occurrences(rangeFrom, rangeTo).map { it.ref.objectId })
    }

    @Test
    fun `SY-03 the occurrence flow follows hiding and showing a calendar`() = runTest {
        withEnv { env ->
            val cal = env.db.addCalendar()
            val id = env.event(cal, "e")
            env.db.addOccurrence(id.value, cal, T0.toEpochMilli(), T0.toEpochMilli() + HOUR_MS)
            val counts = mutableListOf<Int>()
            val job = backgroundScope.launch(Dispatchers.Unconfined) {
                env.store.observeOccurrences(rangeFrom, rangeTo).collect { counts += it.size }
            }
            env.db.calendarQueries.updateCalendarHidden(true, cal)
            env.db.calendarQueries.updateCalendarHidden(false, cal)
            job.cancel()
            assertEquals(listOf(1, 0, 1), counts)
        }
    }

    @Test
    fun `an unknown calendar kind falls back to OWN and unknown components are skipped`() = withEnv { env ->
        val id = env.db.addCalendar(kind = "FUTURE_KIND", components = "VEVENT,VFUTURE")
        val info = env.store.calendar(CalendarId(id))!!
        assertEquals(CalendarKind.OWN, info.kind)
        assertEquals(setOf(ComponentType.VEVENT), info.components)
    }

    // ---- sync overview, notices, account ----

    @Test
    fun `SY-09 the overview starts empty and follows queue, conflicts and rejections`() = runTest {
        withEnv { env ->
            val cal = CalendarId(env.db.addCalendar())
            val seen = mutableListOf<SyncOverview>()
            val job = backgroundScope.launch(Dispatchers.Unconfined) { env.store.observeSyncOverview().collect { seen += it } }
            assertEquals(
                SyncOverview(false, false, 0, 0, 0, false, null, null, null, false),
                seen.last(),
            )

            val a = env.store.insertLocalObject(cal, "/cal/a.ics", "a", "t", derived, T0.plusSeconds(5))
            assertEquals(1, seen.last().pendingCount)
            assertEquals(T0.plusSeconds(5), seen.last().oldestPendingAt)

            env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "s", "\"s\"", T0)
            assertEquals(1, seen.last().conflictCount)
            assertEquals(0, seen.last().pendingCount, "a blocked conflict is not a waiting upload")
            assertNull(seen.last().oldestPendingAt)

            val b = env.store.insertLocalObject(cal, "/cal/b.ics", "b", "t", derived, T0)
            env.db.calendarObjectQueries.markObjectRejectedIfVersion(500, b.value, 1)
            assertEquals(1, seen.last().rejectedCount)

            env.store.removeObject(a)
            assertEquals(0, seen.last().conflictCount)
            job.cancel()
        }
    }

    @Test
    fun `SY-09 the overview reports the stored sync state and the account state`() = runTest {
        withEnv { env ->
            env.db.addAccount()
            val seen = mutableListOf<SyncOverview>()
            val job = backgroundScope.launch(Dispatchers.Unconfined) { env.store.observeSyncOverview().collect { seen += it } }
            assertFalse(seen.last().authInvalid)

            env.db.syncStateQueries.recordSyncAttempt(attemptAt = 5, offline = true, lastUploadFailed = true, problem = "THROTTLED", problemSince = 5)
            env.db.syncStateQueries.recordSyncSuccess(successAt = 4_000)
            val s = seen.last()
            assertTrue(s.offline)
            assertTrue(s.lastUploadFailed)
            assertEquals(SyncProblem.THROTTLED, s.problem)
            assertEquals(Instant.ofEpochMilli(4_000), s.lastSuccessAt)

            env.db.accountQueries.updateAccountState(AccountState.AUTH_INVALID.name)
            assertTrue(seen.last().authInvalid)
            assertFalse(seen.last().running)

            env.db.syncStateQueries.recordSyncAttempt(attemptAt = 9, offline = false, lastUploadFailed = false, problem = "SOMETHING_NEW", problemSince = null)
            assertNull(seen.last().problem, "an unknown problem text is not a known problem")
            job.cancel()
        }
    }

    @Test
    fun `SY-07 open notices are mapped and leave the list when acknowledged`() = runTest {
        withEnv { env ->
            val seen = mutableListOf<List<de.lulurobb.nckalender.model.sync.Notice>>()
            val job = backgroundScope.launch(Dispatchers.Unconfined) { env.store.observeOpenNotices().collect { seen += it } }
            env.db.noticeQueries.insertNotice("CALENDAR_GONE", "Old calendar", null, 3, 1_000)
            env.db.noticeQueries.insertNotice("FUTURE_KIND", null, null, 1, 2_000)
            env.db.noticeQueries.insertNotice("OBJECT_REJECTED", "Work", "Event title", 1, 3_000)

            val open = seen.last()
            assertEquals(listOf(NoticeKind.CALENDAR_GONE, NoticeKind.OBJECT_REJECTED), open.map { it.kind })
            assertEquals("Old calendar", open[0].calendarName)
            assertEquals(3, open[0].count)
            assertEquals(Instant.ofEpochMilli(1_000), open[0].createdAt)
            assertFalse(open[0].acknowledged)

            env.db.noticeQueries.acknowledgeAllNotices()
            assertEquals(emptyList(), seen.last())
            job.cancel()
        }
    }

    @Test
    fun `the account view carries the server, user and state`() = withEnv { env ->
        assertNull(env.store.accountView())
        env.db.addAccount()
        val view = env.store.accountView()!!
        assertEquals("user", view.loginName)
        assertEquals("Test User", view.displayName)
        assertEquals(AccountState.ACTIVE, view.state)
        assertNull(env.store.lastUsedCalendarHref())
    }
}
