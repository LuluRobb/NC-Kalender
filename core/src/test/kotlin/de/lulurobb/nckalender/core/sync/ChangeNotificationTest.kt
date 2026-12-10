package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.remote.dav.ActivityEntry
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.test.runTest
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ER-08, ER-09: what a sync run detects as a change by others, who did it, and what is shown. */
class ChangeNotificationTest {

    private class Recorder : ChangeNotifier {
        val shown = mutableListOf<List<ChangeNotice>>()
        override fun show(notices: List<ChangeNotice>) {
            shown += notices
        }
        val all get() = shown.flatten()
    }

    private val other = "/remote.php/dav/principals/users/anna/"

    /** A shared calendar "work" that was synced once; notifications are switched on afterwards. */
    private suspend fun SyncEnv.shared(on: Boolean = true) {
        work.ownerPrincipal = other
        work.put("a.ics", event("a", "Alpha", "20260310"))
        work.put("b.ics", event("b", "Beta", "20260311"))
        run()
        if (on) switchOn()
        clock.advance(Duration.ofHours(1))
    }

    private fun SyncEnv.switchOn(on: Boolean = true) = db.calendarQueries.updateCalendarNotifyChanges(on, row().id)

    private fun SyncEnv.activityBy(user: String, uid: String, id: Long = 1, minutesAfterStart: Long = 30, name: String? = "Anna Muster") =
        ActivityEntry(id, clock.now().toEpochMilli() - Duration.ofHours(1).toMillis() + minutesAfterStart * 60_000, user, name, listOf(uid), "t")

    private inline fun withNotes(block: (SyncEnv, Recorder) -> Unit) {
        val recorder = Recorder()
        SyncEnv(changeNotifier = recorder).use { block(it, recorder) }
    }

    @Test
    fun `ER-08 created, changed and deleted events of others are notified with the author from the Activity stream`() = runTest {
        withNotes { s, r ->
            s.shared()
            s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
            s.work.put("c.ics", event("c", "Gamma", "20260313"))
            s.work.remove("b.ics")
            s.server.activity = DavResult.Ok(listOf(s.activityBy("anna", "a", 3), s.activityBy("anna", "c", 4), s.activityBy("anna", "b", 5)))

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            val byUid = r.all.associateBy { it.uid }
            assertEquals(3, byUid.size)
            assertEquals(ChangeKind.CHANGED, byUid.getValue("a").kind)
            assertEquals("Alpha neu", byUid.getValue("a").title)
            assertEquals(ChangeKind.CREATED, byUid.getValue("c").kind)
            assertEquals(ChangeKind.DELETED, byUid.getValue("b").kind)
            assertEquals("Beta", byUid.getValue("b").title, "a deleted event keeps title and time for the text")
            assertNotNull(byUid.getValue("b").time)
            assertTrue(r.all.all { it.author == "Anna Muster" && it.calendarName == "Work" && it.calendarId == s.calendarId() })
            assertTrue(byUid.getValue("a").time is EventTime.Timed)
            assertEquals(1, r.shown.size, "one hand-over per run")
            assertEquals(1, s.server.callCount("calendarActivity"), "one lookup per run")
        }
    }

    @Test
    fun `ER-09 a change the user made himself on the web or another device is not notified`() = runTest {
        withNotes { s, r ->
            s.shared()
            s.work.put("a.ics", event("a", "Alpha web", "20260312"))
            s.server.activity = DavResult.Ok(listOf(ActivityEntry(7, s.clock.now().toEpochMilli(), "user", "Test User", listOf("a"), "Alpha web")))

            s.run()

            assertTrue(r.all.isEmpty())
            assertTrue(s.server.callCount("calendarActivity") == 1)
        }
    }

    @Test
    fun `an entry by somebody else wins over own entries of the same event, the newest foreign author counts`() = runTest {
        withNotes { s, r ->
            s.shared()
            s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
            s.server.activity = DavResult.Ok(
                listOf(
                    s.activityBy("user", "a", 9, name = "Test User"),
                    s.activityBy("anna", "a", 8, name = "Anna Muster"),
                    s.activityBy("ben", "a", 7, name = "Ben Beispiel"),
                ),
            )

            s.run()

            assertEquals(listOf("Anna Muster"), r.all.map { it.author })
        }
    }

    @Test
    fun `without the Activity app (404) or on any failure the change is notified without author, the run still succeeds`() = runTest {
        for (failure in listOf(RemoteFailure.NotFound, RemoteFailure.Forbidden, RemoteFailure.ServerError(500), RemoteFailure.Protocol("unreadable"))) {
            withNotes { s, r ->
                s.shared()
                s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
                s.server.activity = DavResult.Failed(failure)

                val report = s.run()

                assertEquals(SyncOutcome.SUCCESS, report.outcome)
                assertEquals(1, r.all.size)
                assertNull(r.all.single().author)
            }
        }
    }

    @Test
    fun `entries of other events or from before the previous sync do not decide, the change is notified without author`() = runTest {
        withNotes { s, r ->
            s.shared()
            s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
            val old = ActivityEntry(1, s.clock.now().toEpochMilli() - Duration.ofDays(3).toMillis(), "user", "Test User", listOf("a"), "x")
            s.server.activity = DavResult.Ok(listOf(old, s.activityBy("user", "b", 2)))

            s.run()

            assertEquals(1, r.all.size)
            assertNull(r.all.single().author)
        }
    }

    @Test
    fun `ER-09 what this device uploaded is never notified and needs no lookup`() = runTest {
        val recorder = Recorder()
        SyncEnv(realUpload = true, changeNotifier = recorder).use { s ->
            s.work.ownerPrincipal = other
            s.work.put("seed.ics", event("seed", "Seed", "20260301"))
            s.run()
            s.switchOn()
            s.clock.advance(Duration.ofHours(1))
            val fresh = s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("mine.ics"), "mine", event("mine", "Mine"), ObjectDerived(), s.clock.now())
            s.store.applyLocalEdit(s.localId("seed.ics"), event("seed", "Seed mine", "20260302"), ObjectDerived(), s.clock.now())
            s.server.activity = DavResult.Ok(emptyList())

            val report = s.run()
            s.clock.advance(Duration.ofHours(1))
            s.store.deleteLocally(fresh, s.clock.now())
            s.run()

            assertEquals(2, report.uploaded)
            assertTrue(recorder.all.isEmpty())
            assertEquals(0, s.server.callCount("calendarActivity"))
        }
    }

    @Test
    fun `ER-08 the default is off and an own calendar never notifies`() = runTest {
        withNotes { s, r ->
            s.shared(on = false)
            s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
            s.run()
            assertTrue(r.all.isEmpty())
            assertEquals(0, s.server.callCount("calendarActivity"))
        }
        withNotes { s, r ->
            s.work.put("a.ics", event("a", "Alpha", "20260310"))
            s.run()
            s.switchOn()
            s.clock.advance(Duration.ofHours(1))
            s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
            s.run()
            assertTrue(r.all.isEmpty(), "OWN calendar")
        }
    }

    @Test
    fun `the first sync of a calendar never notifies`() = runTest {
        withNotes { s, r ->
            s.work.ownerPrincipal = other
            s.work.put("a.ics", event("a", "Alpha", "20260310"))
            s.db.calendarQueries.upsertCalendar(s.work.href, "Work", null, 0, "SHARED", "USER", null, true, true, true, "VEVENT", true)
            s.switchOn()
            s.server.activity = DavResult.Ok(emptyList())

            s.run()

            assertEquals(1, s.objectCount())
            assertTrue(r.all.isEmpty())
            assertEquals(0, s.server.callCount("calendarActivity"))
        }
    }

    @Test
    fun `a full comparison after an invalid token is a real delta and notifies, the forced one after an update and the first sync do not`() = runTest {
        withNotes { s, r ->
            s.shared()
            s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
            s.work.purgeTokens()
            s.run()
            assertEquals("Alpha neu", s.store.storedObject(s.localId("a.ics"))!!.derived.summary, "the change was applied")
            assertEquals(listOf("a"), r.all.map { it.uid })
        }
        withNotes { s, r ->
            s.shared()
            s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
            s.db.calendarQueries.updateCalendarForceFullSync(true, s.row().id)
            s.run()
            assertEquals("Alpha neu", s.store.storedObject(s.localId("a.ics"))!!.derived.summary)
            assertTrue(r.all.isEmpty())
        }
    }

    @Test
    fun `ER-09 own is told by the account user id, and an entry of another calendar does not decide`() {
        val batch = CalendarChanges(
            de.lulurobb.nckalender.model.CalendarId(1), "Work", "/remote.php/dav/calendars/user/work/", java.time.Instant.parse("2026-01-15T10:00:00Z"),
            listOf(DetectedChange(de.lulurobb.nckalender.model.ObjectId(1), "a", ChangeKind.CHANGED, "Alpha", null, "")),
        )
        val at = java.time.Instant.parse("2026-01-15T10:30:00Z").toEpochMilli()
        fun notices(entries: List<ActivityEntry>, own: String? = "user") = ChangeNotificationService.buildNotices(listOf(batch), entries, own)
        assertTrue(notices(listOf(ActivityEntry(1, at, "user", "U", listOf("a"), "t"))).isEmpty())
        // Without the account's id nobody can be told to be the author: notify without author.
        assertEquals(null, notices(listOf(ActivityEntry(1, at, "user", "U", listOf("a"), "t")), own = null).single().author)
        // The same UID in another calendar by someone else does not make this change foreign: the own entry of this calendar counts.
        val other = ActivityEntry(2, at, "anna", "Anna", listOf("a"), "t", calendarNames = listOf("Other"))
        val mine = ActivityEntry(1, at, "user", "U", listOf("a"), "t", calendarNames = listOf("Work"))
        assertTrue(notices(listOf(other, mine)).isEmpty())
        // If no entry names this calendar the UID alone decides.
        assertEquals("Anna", notices(listOf(other)).single().author)
    }

    @Test
    fun `an aggregated entry with numbered events matches each of its UIDs, the stored name of a shared copy matches the owner's name`() {
        val at = java.time.Instant.parse("2026-01-15T10:30:00Z").toEpochMilli()
        fun change(uid: String, n: Long) = DetectedChange(de.lulurobb.nckalender.model.ObjectId(n), uid, ChangeKind.CHANGED, "T$uid", null, "")
        val batch = CalendarChanges(
            de.lulurobb.nckalender.model.CalendarId(1), "Family", "/remote.php/dav/calendars/user/family_shared_by_anna/",
            java.time.Instant.parse("2026-01-15T10:00:00Z"), listOf(change("a", 1), change("b", 2), change("c", 3)),
        )
        val aggregated = ActivityEntry(5, at, "anna", "Anna Example", listOf("a", "b"), "Ta", "7", listOf("Family"))
        val ownOther = ActivityEntry(6, at, "user", "U", listOf("c"), "Tc", "9", listOf("Family"))

        val notices = ChangeNotificationService.buildNotices(listOf(batch), listOf(aggregated, ownOther), "user")

        // "c" was changed by the user himself: no notice.
        assertEquals(mapOf("a" to "Anna Example", "b" to "Anna Example"), notices.associate { it.uid to it.author })
    }

    @Test
    fun `a calendar without sync-collection notifies from its full comparison`() = runTest {
        withNotes { s, r ->
            s.work.supportsSync = false
            s.shared()
            s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
            s.work.remove("b.ics")

            s.run()

            assertEquals(setOf(ChangeKind.CHANGED, ChangeKind.DELETED), r.all.map { it.kind }.toSet())
        }
    }

    @Test
    fun `nothing detected means no lookup and no notification, a notifier that fails does not fail the run`() = runTest {
        withNotes { s, r ->
            s.shared()
            s.run()
            assertEquals(0, s.server.callCount("calendarActivity"))
            assertTrue(r.shown.isEmpty())
        }
        val failing = ChangeNotifier { error("boom") }
        SyncEnv(changeNotifier = failing).use { s ->
            s.shared()
            s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
            assertEquals(SyncOutcome.SUCCESS, s.run().outcome)
            assertFalse(s.server.callCount("calendarActivity") == 0)
        }
    }

    @Test
    fun `one lookup serves all calendars of a run`() = runTest {
        withNotes { s, r ->
            val second = s.server.calendar("fam")
            second.ownerPrincipal = other
            second.put("x.ics", event("x", "Xylophon", "20260320"))
            s.shared()
            s.db.calendarQueries.updateCalendarNotifyChanges(true, s.row(second).id)
            s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
            second.put("x.ics", event("x", "Xylophon neu", "20260320"))

            s.run()

            assertEquals(2, r.all.size)
            assertEquals(setOf(s.calendarId(), s.calendarId(second)), r.all.map { it.calendarId }.toSet())
            assertEquals(1, s.server.callCount("calendarActivity"))
        }
    }

    @Test
    fun `ER-08 a shared calendar of share kind GROUP still captures the changes of others`() = runTest {
        withNotes { s, _ ->
            s.shared()
            val old = s.row()
            s.db.calendarQueries.upsertCalendar(
                old.href, old.display_name, old.server_color, old.sort_order, old.kind, ShareKind.GROUP.name, old.owner_display_name,
                old.can_create, old.can_modify, old.can_delete, old.components, old.sync_enabled,
            )
            s.work.put("a.ics", event("a", "Alpha neu", "20260312"))
            val state = RunState()

            CalendarDownloader(s.store, ObjectApplier(s.store, s.occ.reader, s.clock), s.clock).download(s.server, s.row(), s.work.remote(), state)

            assertEquals(ShareKind.GROUP.name, s.row().share_kind)
            assertEquals(CalendarKind.SHARED.name, s.row().kind)
            assertEquals(1, state.calendarChanges.size)
            assertEquals(1, state.calendarChanges.single().changes.size)
        }
    }
}
