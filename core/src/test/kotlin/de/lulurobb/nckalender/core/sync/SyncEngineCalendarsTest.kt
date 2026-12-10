package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.remote.dav.RemoteRights
import kotlinx.coroutines.test.runTest
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The calendar list part of a run (7.3, 7.5 step 2, KA-01, KA-02, KA-03, TE-14, M7). */
class SyncEngineCalendarsTest {

    private val march = Instant.parse("2026-03-01T00:00:00Z") to Instant.parse("2026-04-01T00:00:00Z")

    private fun SyncEnv.exists(calendar: FakeDavServer.FakeCalendar): Boolean =
        db.calendarQueries.selectCalendarByHref(calendar.href).executeAsOneOrNull() != null

    private fun SyncEnv.missingCount(calendar: FakeDavServer.FakeCalendar): Long = row(calendar).missing_count

    private fun SyncEnv.notices() = db.noticeQueries.selectOpenNotices().executeAsList()

    @Test
    fun `KA-01 the list creates calendars with kind, rights, colour and components`() = runTest {
        withSync { s ->
            val shared = s.server.calendar("team", "Team")
            shared.ownerPrincipal = "/remote.php/dav/principals/users/other/"
            shared.rights = RemoteRights(canCreate = false, canModify = false, canDelete = false)
            s.work.put("a.ics", event("a", "Mine", "20260310"))
            shared.put("t.ics", event("t", "Theirs", "20260311"))

            s.run()

            val own = s.row()
            assertEquals(CalendarKind.OWN.name, own.kind)
            assertEquals(ShareKind.NONE.name, own.share_kind)
            assertTrue(own.can_create && own.can_modify && own.can_delete)
            assertEquals(0xFF3366CCL, own.server_color)
            assertEquals("VEVENT", own.components)
            assertTrue(own.sync_enabled)

            val team = s.row(shared)
            assertEquals(CalendarKind.SHARED.name, team.kind)
            assertEquals(ShareKind.UNKNOWN.name, team.share_kind)
            assertFalse(team.can_modify)
            val shown = s.store.occurrences(march.first, march.second).associateBy { it.title }
            assertFalse(shown.getValue("Mine").readOnly)
            assertTrue(shown.getValue("Theirs").readOnly, "TE-14: a read only calendar shows read only events")
        }
    }

    @Test
    fun `a shared calendar is stored without the owner suffix of the server, an own calendar keeps its name`() = runTest {
        withSync { s ->
            val shared = s.server.calendar("team", "Team (Anna Example)")
            shared.ownerPrincipal = "/remote.php/dav/principals/users/other/"
            shared.ownerDisplayName = "Anna Example"
            val other = s.server.calendar("plain", "Plain (Someone Else)")
            other.ownerPrincipal = "/remote.php/dav/principals/users/other/"
            other.ownerDisplayName = "Anna Example"
            s.work.displayName = "Trip (Test User)"
            s.work.ownerDisplayName = "Test User"

            s.run()

            assertEquals("Team", s.row(shared).display_name)
            assertEquals("Anna Example", s.row(shared).owner_display_name)
            assertEquals("Plain (Someone Else)", s.row(other).display_name, "another bracket group is a part of the name")
            assertEquals("Trip (Test User)", s.row().display_name, "an own calendar is never stripped")
        }
    }

    @Test
    fun `KA-02 hidden survives the update and sync leaves the legacy colour column alone, a hidden calendar keeps syncing`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Mine", "20260310"))
            s.run()
            s.db.calendarQueries.updateCalendarHidden(true, s.row().id)
            s.db.calendarQueries.updateCalendarColorOverride(0xFF112233L, s.row().id)
            s.work.displayName = "Work renamed"
            s.work.put("b.ics", event("b", "Second", "20260311"))

            s.run()

            val row = s.row()
            assertEquals("Work renamed", row.display_name)
            assertTrue(row.hidden)
            assertEquals(0xFF112233L, row.color_override, "the legacy column of older builds is left alone")
            assertEquals(0xFF3366CC.toInt(), s.store.calendar(de.lulurobb.nckalender.model.CalendarId(row.id))!!.color, "the shown colour is the server colour")
            assertNotNull(s.local("b.ics"), "hidden calendars keep syncing")
            assertTrue(s.store.occurrences(march.first, march.second).isEmpty(), "but the views do not show them")
        }
    }

    @Test
    fun `7-3 the principal data is refreshed once a day and on a manual run`() = runTest {
        withSync { s ->
            s.run()
            assertEquals(1, s.server.callCount("principal"))
            s.server.info = s.server.info.copy(userAddresses = listOf("mailto:new@example.org"))

            s.run()
            assertEquals(1, s.server.callCount("principal"), "not due within a day")

            s.clock.advance(Duration.ofHours(25))
            s.run()
            assertEquals(2, s.server.callCount("principal"))
            assertEquals(listOf("mailto:new@example.org"), s.accounts.account()!!.userAddresses)

            s.run(de.lulurobb.nckalender.model.sync.SyncTrigger.MANUAL)
            assertEquals(3, s.server.callCount("principal"))
        }
    }

    @Test
    fun `M7 an empty or incomplete list deletes nothing and counts nothing`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            s.work.put("a.ics", event("a", "Mine", "20260310"))
            home.put("h.ics", event("h", "Home", "20260311"))
            s.run()
            assertEquals(2, s.db.calendarQueries.selectAllCalendars().executeAsList().size)

            // A plausible but empty list while calendars exist locally.
            s.server.hidden += setOf(s.work.href, home.href)
            repeat(3) { assertEquals(SyncOutcome.SUCCESS, s.run().outcome) }
            assertEquals(0L, s.missingCount(s.work))

            // Lists that are not plausible: home missing, a server error status, an entry that could not be read.
            s.server.hidden.clear()
            s.server.hidden += home.href
            s.server.homeIncluded = false
            repeat(3) { s.run() }
            s.server.homeIncluded = true
            s.server.listingServerError = true
            repeat(3) { s.run() }
            s.server.listingServerError = false
            s.server.listingUnreadable = true
            repeat(3) { s.run() }

            assertTrue(s.exists(home))
            assertEquals(0L, s.missingCount(home))
            assertNotNull(s.local("h.ics", home))
            assertEquals(emptyList(), s.notices())
        }
    }

    @Test
    fun `M7 a calendar is removed only after the second plausible run without it`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            s.work.put("a.ics", event("a", "Mine", "20260310"))
            home.put("h.ics", event("h", "Home", "20260311"))
            s.run()
            s.server.hidden += home.href

            s.run()
            assertTrue(s.exists(home), "one run is not enough")
            assertEquals(1L, s.missingCount(home))
            assertEquals(2, s.store.occurrences(march.first, march.second).size)
            s.clock.advance(Duration.ofHours(25))
            s.run()
            assertFalse(s.exists(home))
            assertEquals(1, s.objectCount())
            assertEquals(listOf("Mine"), s.store.occurrences(march.first, march.second).map { it.title })
            assertEquals(emptyList(), s.notices(), "nothing was waiting in it, so no notice")
            assertTrue(s.reminders.allChangedCount > 0)
        }
    }

    @Test
    fun `M7 a calendar that shows up again between the two runs is kept`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            home.put("h.ics", event("h", "Home", "20260311"))
            s.run()
            s.server.hidden += home.href
            s.run()
            assertEquals(1L, s.missingCount(home))
            s.server.hidden.clear()
            s.run()
            assertEquals(0L, s.missingCount(home))
            s.server.hidden += home.href
            s.run()
            assertTrue(s.exists(home))
        }
    }

    @Test
    fun `M7 a calendar that shows up again in a list that is not trusted starts its 24 hours afresh`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            home.put("h.ics", event("h", "Home", "20260311"))
            s.run()
            // A trustworthy list without it: first seen missing now.
            s.server.hidden += home.href
            s.run()
            assertEquals(1L, s.missingCount(home))
            // It shows up again, but in a list that is not believed (home missing): removeMissing does not run.
            s.server.hidden.clear()
            s.server.homeIncluded = false
            s.run()
            s.server.homeIncluded = true
            // More than a day later it is missing once more. A 404 of the upload phase has counted it before (count 1 then
            // 2 by this list), but the span restarts with this miss: one miss is not enough.
            s.clock.advance(Duration.ofHours(25))
            while (s.missingCount(home) < 1L) s.db.calendarQueries.incrementMissingCount(s.calendarId(home).value)
            s.server.hidden += home.href
            s.run()

            assertTrue(s.exists(home), "the span of 24 hours starts with this miss")
            assertEquals(2L, s.missingCount(home))

            s.clock.advance(Duration.ofHours(25))
            s.run()
            assertFalse(s.exists(home))
        }
    }

    @Test
    fun `7-5 a removed calendar with waiting changes leaves a notice with the number`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            home.put("h.ics", event("h", "Home", "20260311"))
            s.run()
            val homeId = s.calendarId(home)
            s.store.applyLocalEdit(s.localId("h.ics", home), event("h", "Home edited"), ObjectDerived(), s.clock.now())
            s.store.insertLocalObject(homeId, home.hrefOf("new.ics"), "new", event("new", "New"), ObjectDerived(), s.clock.now())
            s.server.hidden += home.href

            s.run()
            s.clock.advance(Duration.ofHours(25))
            s.run()

            assertFalse(s.exists(home))
            val notice = s.notices().single()
            assertEquals(NoticeKind.CALENDAR_GONE.name, notice.kind)
            assertEquals("Home", notice.calendar_name)
            assertEquals(2L, notice.count)
            assertEquals(0L, s.env().count("pending_op"))
        }
    }

    private fun SyncEnv.env() = occ.env

    @Test
    fun `7-5 a calendar that answers 404 is retried and never counted as missing (m1)`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            home.put("h.ics", event("h", "Home", "20260311"))
            s.run()
            s.server.failOn("syncCollection:${home.href}", de.lulurobb.nckalender.remote.http.RemoteFailure.NotFound)
            home.put("h2.ics", event("h2", "Home two", "20260312"))
            val report = s.run()
            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            // The list showed it again in the same run: it is not missing, the 404 is a calendar level problem.
            assertEquals(0L, s.missingCount(home))
            assertNull(s.local("h2.ics", home))
        }
    }

    @Test
    fun `7-5 revoked write access drops the waiting changes, resets the server objects and tells the user`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Server alpha", "20260310"))
            s.work.put("b.ics", event("b", "Server beta", "20260311"))
            s.run()
            val now = s.clock.now()
            val edited = s.localId("a.ics")
            s.store.applyLocalEdit(edited, event("a", "My alpha"), ObjectDerived(), now)
            val fresh = s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("new.ics"), "new", event("new", "My new"), ObjectDerived(), now)
            assertEquals(QueueOp.PUT, s.store.queuedOp(edited))
            s.work.rights = RemoteRights.NONE

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            val notice = s.notices().single()
            assertEquals(NoticeKind.WRITE_REVOKED.name, notice.kind)
            assertEquals("Work", notice.calendar_name)
            assertEquals(2L, notice.count)
            assertEquals(1L, s.env().count("pending_op"))
            assertEquals(ObjectState.REJECTED, s.state("new.ics"), "a never confirmed new object is kept as rejected (M1)")
            assertNotNull(s.store.storedObject(fresh))
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
            // The full comparison of the same run fetched the server version again.
            assertEquals("Server alpha", s.store.storedObject(edited)!!.derived.summary)
            assertTrue(s.store.objectContent(edited)!!.contains("Server alpha"))
            assertFalse(s.row().force_full_sync)
            assertFalse(s.row().can_modify)
            assertTrue(s.store.occurrences(march.first, march.second).all { it.readOnly })
            assertEquals(1, report.downloaded)
        }
    }

    @Test
    fun `7-5 losing only a right nobody waits for changes nothing`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Server alpha", "20260310"))
            s.run()
            val id = s.localId("a.ics")
            s.store.applyLocalEdit(id, event("a", "My alpha"), ObjectDerived(), s.clock.now())
            s.work.rights = RemoteRights(canCreate = false, canModify = true, canDelete = true)

            s.run()

            assertEquals(emptyList(), s.notices())
            assertEquals(QueueOp.PUT, s.store.queuedOp(id))
            assertTrue(s.store.objectContent(id)!!.contains("My alpha"))
        }
    }
}
