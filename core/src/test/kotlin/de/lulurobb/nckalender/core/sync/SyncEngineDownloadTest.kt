package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.store.ConflictKind
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.core.store.UploadConfirmation
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.test.runTest
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The download half of a run (7.5 step 4, SY-01, SY-02, SY-08). */
class SyncEngineDownloadTest {

    private val march = Instant.parse("2026-03-01T00:00:00Z") to Instant.parse("2026-04-01T00:00:00Z")

    private fun SyncEnv.syncedWithThree() {
        work.put("a.ics", event("a", "Alpha", "20260310"))
        work.put("b.ics", event("b", "Beta", "20260311"))
        work.put("c.ics", event("c", "Gamma", "20260312"))
    }

    @Test
    fun `SY-01 the first sync downloads a calendar completely`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertNull(report.problem)
            assertEquals(3, report.downloaded)
            assertEquals(1L, report.id)
            val row = s.row()
            assertEquals("Work", row.display_name)
            assertEquals(s.work.token, row.sync_token)
            assertEquals(s.work.ctag.toString(), row.ctag)
            assertNotNull(row.last_full_sync_at)
            assertFalse(row.force_full_sync)
            assertEquals(3, s.objectCount())
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
            assertEquals(s.work.etagOf("a.ics"), s.local("a.ics")!!.etag)
            assertTrue(s.server.calls.contains("token:-"), "the first request carries no token")

            // The views read the result at once: object, occurrences and derived columns came in the same transaction.
            val shown = s.store.occurrences(march.first, march.second)
            assertEquals(listOf("Alpha", "Beta", "Gamma"), shown.map { it.title })
            assertEquals("Alpha", s.store.storedObject(s.localId("a.ics"))!!.derived.summary)

            val sync = s.db.syncStateQueries.selectSyncState().executeAsOne()
            assertEquals(s.clock.now().toEpochMilli(), sync.last_success_at)
            assertFalse(sync.offline)
            assertNull(sync.problem)
            assertEquals(3, s.reminders.changedObjects.flatten().size)
        }
    }

    @Test
    fun `SY-02 a sync with a token fetches only what changed and applies deletions`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            val before = s.server.multigetBatches.size

            s.work.put("a.ics", event("a", "Alpha renamed", "20260310"))
            s.work.put("d.ics", event("d", "Delta", "20260313"))
            s.work.remove("b.ics")
            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(2, report.downloaded)
            assertEquals(1, s.server.multigetBatches.size - before)
            assertEquals(setOf(s.work.hrefOf("a.ics"), s.work.hrefOf("d.ics")), s.server.multigetBatches.last().toSet())
            assertNull(s.local("b.ics"))
            assertEquals(3, s.objectCount())
            assertEquals(s.work.token, s.row().sync_token)
            assertEquals(listOf("Alpha renamed", "Gamma", "Delta"), s.store.occurrences(march.first, march.second).map { it.title })
        }
    }

    @Test
    fun `SY-02 an unchanged calendar costs no report request`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            s.server.calls.clear()

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(0, report.downloaded)
            assertEquals(listOf("calendars"), s.server.calls.toList())
        }
    }

    @Test
    fun `SY-04 the echo of an own upload is not downloaded again`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            // The upload step (AP-13b) stored a new object at the server and confirmed it locally with the ETag it got.
            val ics = event("e", "Echo", "20260314")
            val id = s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("e.ics"), "e", ics, ObjectDerived(), s.clock.now())
            val etag = s.work.put("e.ics", ics).etag
            assertEquals(UploadConfirmation.APPLIED, s.store.confirmUpload(id, 1, etag))
            val before = s.server.multigetBatches.size

            val report = s.run()

            assertEquals(0, report.downloaded)
            assertEquals(before, s.server.multigetBatches.size)
            assertEquals(ObjectState.CLEAN, s.state("e.ics"))
            assertEquals(s.work.token, s.row().sync_token)
        }
    }

    @Test
    fun `SY-02 a deletion on the server meets every local state as 7-5 step 4-5 says`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.work.put("d.ics", event("d", "Delta", "20260313"))
            s.run()
            val now = s.clock.now()
            // b: CLEAN. a: edited locally (PENDING PUT with ETag). c: deleted locally (tombstone). d: untouched but also gone.
            s.store.applyLocalEdit(s.localId("a.ics"), event("a", "Alpha local"), ObjectDerived(), now)
            s.store.deleteLocally(s.localId("c.ics"), now)
            val never = s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("never.ics"), "never", event("never", "Never sent"), ObjectDerived(), now)
            listOf("a.ics", "b.ics", "c.ics", "d.ics").forEach { s.work.remove(it) }

            val report = s.run()

            assertNull(s.local("b.ics"))
            assertNull(s.local("c.ics"), "both sides agree on the deletion")
            assertNull(s.local("d.ics"))
            assertEquals(ObjectState.CONFLICT, s.state("a.ics"))
            assertEquals(ConflictKind.DELETED_ON_SERVER, s.store.conflict(s.localId("a.ics"))!!.kind)
            assertEquals(1, report.newConflicts)
            assertEquals(ObjectState.PENDING, s.state("never.ics"), "an object the server never confirmed is left alone")
            assertEquals(QueueOp.PUT, s.store.queuedOp(never))
            assertEquals(s.work.token, s.row().sync_token)
        }
    }

    @Test
    fun `SY-02 an invalid token is dropped and a full comparison follows`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            s.work.put("x.ics", event("x", "Extra", "20260315"))
            s.work.remove("b.ics")
            s.work.purgeTokens()
            s.server.calls.clear()

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            val calls = s.server.calls.filter { it.startsWith("syncCollection") || it.startsWith("objectEtags") }.map { it.substringBefore(':') }
            assertEquals(listOf("syncCollection", "objectEtags"), calls)
            assertEquals(1, report.downloaded)
            assertNull(s.local("b.ics"), "the full comparison finds the deletion")
            assertNotNull(s.local("x.ics"))
            assertEquals(s.work.token, s.row().sync_token)
            assertEquals(s.clock.now().toEpochMilli(), s.row().last_full_sync_at)
        }
    }

    @Test
    fun `SY-02 a calendar without sync token is compared fully every time`() = runTest {
        withSync { s ->
            s.work.supportsSync = false
            s.syncedWithThree()
            s.run()
            assertEquals(0, s.server.callCount("syncCollection"))
            assertEquals(1, s.server.callCount("objectEtags"))
            assertFalse(s.row().supports_sync_collection)
            assertNull(s.row().sync_token)
            assertEquals(3, s.objectCount())

            s.work.put("a.ics", event("a", "Alpha changed", "20260310"))
            s.work.remove("c.ics")
            val report = s.run()

            assertEquals(2, s.server.callCount("objectEtags"))
            assertEquals(0, s.server.callCount("syncCollection"))
            assertEquals(1, report.downloaded)
            assertNull(s.local("c.ics"))
            assertEquals(listOf("Alpha changed", "Beta"), s.store.occurrences(march.first, march.second).map { it.title })
        }
    }

    @Test
    fun `SY-02 a server that cannot do the report falls back to the full comparison`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.server.failOn("syncCollection", RemoteFailure.Protocol("unsupported-report"))
            val report = s.run()
            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(3, report.downloaded)
            assertFalse(s.row().supports_sync_collection)
        }
    }

    @Test
    fun `SY-02 the safety net compares fully after 14 days even if the ctag is unchanged`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()

            s.clock.advance(Duration.ofDays(13))
            s.server.calls.clear()
            s.run()
            assertEquals(0, s.server.callCount("syncCollection") + s.server.callCount("objectEtags") + s.server.callCount("multiget"))

            // The server lost a deletion in its history: only the full comparison can find it.
            s.work.removeSilently("b.ics")
            s.work.purgeTokens()
            s.clock.advance(Duration.ofDays(2))
            s.server.calls.clear()
            val report = s.run()

            assertEquals(1, s.server.callCount("objectEtags"))
            assertNull(s.local("b.ics"))
            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(s.clock.now().toEpochMilli(), s.row().last_full_sync_at)
        }
    }

    @Test
    fun `SY-02 a calendar not synced for 30 days is compared fully because the token may be gone`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            val now = s.clock.now()
            // A full comparison one day ago, but the last sync of any kind is older than the token lifetime.
            s.db.calendarQueries.updateCalendarFullSyncResult(s.row().ctag, s.row().sync_token, now.minus(Duration.ofDays(1)).toEpochMilli(), s.row().id)
            s.db.calendarQueries.updateCalendarSyncResult(s.row().ctag, s.row().sync_token, now.minus(Duration.ofDays(31)).toEpochMilli(), s.row().id)
            s.server.calls.clear()

            s.run()

            assertEquals(1, s.server.callCount("objectEtags"))
        }
    }

    @Test
    fun `SY-02 sixty new objects come in batches of fifty`() = runTest {
        withSync { s ->
            repeat(60) { s.work.put("n$it.ics", event("n$it", "N$it", "20260310")) }
            val report = s.run()
            assertEquals(60, report.downloaded)
            assertEquals(listOf(50, 10), s.server.multigetBatches.map { it.size })
        }
    }

    @Test
    fun `SY-02 Unknown and Failed entries never delete and the token does not advance`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            val token = s.row().sync_token
            s.work.put("a.ics", event("a", "Alpha two", "20260310"))
            s.work.put("b.ics", event("b", "Beta two", "20260311"))
            s.work.put("c.ics", event("c", "Gamma two", "20260312"))
            s.server.multigetUnknown += s.work.hrefOf("a.ics")
            s.server.multigetFailed += s.work.hrefOf("b.ics")

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(SyncProblem.PROTOCOL, report.problem)
            assertEquals(1, report.downloaded)
            assertNotNull(s.local("a.ics"))
            assertNotNull(s.local("b.ics"))
            assertEquals(token, s.row().sync_token, "the same range is asked for again next time")
            assertEquals(listOf("Alpha", "Beta", "Gamma two"), s.store.occurrences(march.first, march.second).map { it.title })

            s.server.multigetUnknown.clear()
            s.server.multigetFailed.clear()
            val next = s.run()
            assertEquals(SyncOutcome.SUCCESS, next.outcome)
            assertEquals(listOf("Alpha two", "Beta two", "Gamma two"), s.store.occurrences(march.first, march.second).map { it.title })
            assertEquals(s.work.token, s.row().sync_token)
        }
    }

    @Test
    fun `SY-02 only a 404 answer of the multiget deletes locally`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            s.work.put("a.ics", event("a", "Alpha two", "20260310"))
            // The object turns invisible between the report and the multiget (a private event for a sharee).
            s.server.onCall = { if (it == "multiget") s.work.removeSilently("a.ics") }

            s.run()

            assertNull(s.local("a.ics"))
            assertNotNull(s.local("b.ics"))
        }
    }

    @Test
    fun `SY-07 a truncated or failed sync-collection never advances the token`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            val token = s.row().sync_token
            s.work.put("x.ics", event("x", "Extra", "20260315"))

            s.server.failOn("syncCollection", RemoteFailure.Protocol("unreadable"))
            val truncated = s.run()
            assertEquals(SyncOutcome.PARTIAL, truncated.outcome)
            assertEquals(SyncProblem.PROTOCOL, truncated.problem)
            assertEquals(token, s.row().sync_token)
            assertNull(s.local("x.ics"))
            s.clock.advance(Duration.ofHours(7))
            s.server.failOn("syncCollection", RemoteFailure.ServerError(503))
            s.clock.advance(Duration.ofMinutes(5))
            val maintenance = s.run()
            assertEquals(SyncOutcome.FAILED, maintenance.outcome)
            assertEquals(SyncProblem.SERVER_ERROR, maintenance.problem)
            assertEquals(token, s.row().sync_token)
            // An aborted run is no success.
            assertEquals(truncated.finishedAt.toEpochMilli(), s.db.syncStateQueries.selectSyncState().executeAsOne().last_success_at)

            val good = s.run()
            assertEquals(SyncOutcome.SUCCESS, good.outcome)
            assertNotNull(s.local("x.ics"))
            assertEquals(s.work.token, s.row().sync_token)
        }
    }

    @Test
    fun `a failed full comparison does not move the token or delete anything`() = runTest {
        withSync { s ->
            s.work.supportsSync = false
            s.syncedWithThree()
            s.run()
            s.work.remove("a.ics")
            s.server.failOn("objectEtags", RemoteFailure.Protocol("truncated"))

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertNotNull(s.local("a.ics"))
        }
    }

    // ---- local changes meet a download (7.7) ----

    @Test
    fun `SY-08 a download meeting a pending local change creates a conflict and keeps the local text`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            val id = s.localId("a.ics")
            val mine = event("a", "Alpha mine")
            s.store.applyLocalEdit(id, mine, ObjectDerived(), s.clock.now())
            val theirs = event("a", "Alpha theirs")
            s.work.put("a.ics", theirs)

            val report = s.run()

            assertEquals(1, report.newConflicts)
            assertEquals(ObjectState.CONFLICT, s.state("a.ics"))
            assertEquals(mine, s.store.objectContent(id))
            assertEquals(ConflictKind.MODIFIED_ON_SERVER, s.store.conflict(id)!!.kind)
            assertTrue(s.store.conflictServerContent(id)!!.contains("Alpha theirs"))
            assertEquals(QueueOp.PUT, s.store.queuedOp(id))
            assertEquals(s.work.etagOf("a.ics"), s.store.conflict(id)!!.serverEtag)

            // A second server change only updates the stored server version.
            s.work.put("a.ics", event("a", "Alpha theirs again"))
            val again = s.run()
            assertEquals(0, again.newConflicts)
            assertTrue(s.store.conflictServerContent(id)!!.contains("theirs again"))
        }
    }

    @Test
    fun `SY-08 a download with the same content as the pending change makes it clean (M5)`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            val id = s.localId("a.ics")
            val same = event("a", "Alpha same")
            s.store.applyLocalEdit(id, same, ObjectDerived(), s.clock.now())
            // The same change was made in the web client, or our own upload arrived and its answer was lost.
            s.work.put("a.ics", same)

            val report = s.run()

            assertEquals(0, report.newConflicts)
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
            assertNull(s.store.queuedOp(id))
            assertEquals(s.work.etagOf("a.ics"), s.local("a.ics")!!.etag)
        }
    }

    @Test
    fun `SY-08 a changed server version meets a local delete and becomes a conflict with the delete remembered`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            val id = s.localId("a.ics")
            s.store.deleteLocally(id, s.clock.now())
            s.work.put("a.ics", event("a", "Alpha changed"))

            val report = s.run()

            assertEquals(1, report.newConflicts)
            assertEquals(ObjectState.CONFLICT, s.state("a.ics"))
            assertEquals(QueueOp.DELETE, s.store.conflict(id)!!.localOp)
            assertTrue(s.local("a.ics")!!.deleted)
        }
    }

    @Test
    fun `SY-08 a rejected object meets a changed server version as a conflict`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            val id = s.localId("a.ics")
            s.store.applyLocalEdit(id, event("a", "Alpha mine"), ObjectDerived(), s.clock.now())
            s.db.calendarObjectQueries.setObjectState("REJECTED", id.value)
            s.work.put("a.ics", event("a", "Alpha theirs"))

            s.run()

            assertEquals(ObjectState.CONFLICT, s.state("a.ics"))
        }
    }

    @Test
    fun `SY-08 a conflict that becomes equal on both sides resolves itself`() = runTest {
        withSync { s ->
            s.syncedWithThree()
            s.run()
            val id = s.localId("a.ics")
            val mine = event("a", "Alpha mine")
            s.store.applyLocalEdit(id, mine, ObjectDerived(), s.clock.now())
            s.work.put("a.ics", event("a", "Alpha theirs"))
            s.run()
            assertEquals(ObjectState.CONFLICT, s.state("a.ics"))

            s.work.put("a.ics", mine)
            s.run()

            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
            assertNull(s.store.conflict(id))
            assertNull(s.store.queuedOp(id))
        }
    }

    @Test
    fun `an object that is no iCalendar text is not stored and does not block the calendar`() = runTest {
        withSync { s ->
            s.work.put("good.ics", event("g", "Good"))
            s.work.put("bad.ics", "this is not an iCalendar text")

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(1, report.downloaded)
            assertNull(s.local("bad.ics"))
            assertEquals(s.work.token, s.row().sync_token)
        }
    }

    @Test
    fun `the text of a download is the text the writer produces and unchanged lines stay byte identical`() = runTest {
        withSync { s ->
            val text = "BEGIN:VCALENDAR\nVERSION:2.0\nBEGIN:VEVENT\nUID:lf\nDTSTART:20260310T090000Z\nDTEND:20260310T100000Z\nSUMMARY:LF only\nX-KEEP;PARAM=1:keep me\nEND:VEVENT\nEND:VCALENDAR\n"
            s.work.put("lf.ics", text)
            s.run()
            val stored = s.store.objectContent(s.localId("lf.ics"))!!
            assertTrue(stored.contains("X-KEEP;PARAM=1:keep me"))
            assertTrue(stored.contains("SUMMARY:LF only"))
        }
    }
}
