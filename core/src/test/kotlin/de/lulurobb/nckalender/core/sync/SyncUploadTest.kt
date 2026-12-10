package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.occurrence.eventText
import de.lulurobb.nckalender.core.store.ConflictKind
import de.lulurobb.nckalender.core.store.DeleteOutcome
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.core.store.QueuePosition
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.dav.PutOutcome
import de.lulurobb.nckalender.remote.dav.DeleteOutcome as RemoteDeleteOutcome
import de.lulurobb.nckalender.remote.dav.RemoteRights
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The upload half of a run (7.5 step 3, 7.6, 7.7, 7.8; SY-04, SY-07, SY-08, TE-09, M4, M5, M6). */
class SyncUploadTest {

    private val march = Instant.parse("2026-03-01T00:00:00Z") to Instant.parse("2026-04-01T00:00:00Z")

    /** A synced environment: the calendar row exists, so local objects can be created. */
    private suspend fun SyncEnv.ready() {
        work.put("seed.ics", event("seed", "Seed", "20260301"))
        run()
    }

    private fun SyncEnv.newLocal(name: String, summary: String = name, day: String = "20260310") =
        store.insertLocalObject(calendarId(), work.hrefOf("$name.ics"), name, event(name, summary, day), ObjectDerived(), clock.now())

    private fun SyncEnv.putCalls(): List<String> = server.calls.filter { it.startsWith("put:") }.map { it.removePrefix("put:") }

    private fun SyncEnv.calendarRowExists(): Boolean = db.calendarQueries.selectCalendarByHref(work.href).executeAsOneOrNull() != null

    private fun SyncEnv.notices() = db.noticeQueries.selectOpenNotices().executeAsList()

    private fun SyncEnv.attempts(id: ObjectId): Long = db.pendingOpQueries.selectOpOfObject(id.value).executeAsOne().attempts

    // ---- order and coalescing (7.6) ----

    @Test
    fun `SY-04 the queue is uploaded strictly in order and the objects become clean`() = runTest {
        withUploadSync { s ->
            s.ready()
            val a = s.newLocal("a")
            s.newLocal("b")
            s.newLocal("c")

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(3, report.uploaded)
            assertEquals(listOf("a.ics", "b.ics", "c.ics").map { s.work.hrefOf(it) }, s.putCalls())
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
            assertEquals(s.work.etagOf("a.ics"), s.local("a.ics")!!.etag)
            assertNull(s.store.queuedOp(a))
            assertEquals(0L, s.occ.env.count("pending_op"))
            assertEquals(4, s.store.occurrences(march.first, march.second).size)
            // The echo of our own uploads is not downloaded again.
            assertTrue(s.server.multigetBatches.none { batch -> batch.any { it.endsWith("a.ics") } })
        }
    }

    @Test
    fun `SY-04 changes to one object are coalesced into one request with the latest text`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Existing"))
            s.run()
            val fresh = s.newLocal("fresh", "First text")
            s.store.applyLocalEdit(fresh, event("fresh", "Second text"), ObjectDerived(), s.clock.now())
            s.store.applyLocalEdit(fresh, event("fresh", "Third text"), ObjectDerived(), s.clock.now())
            val existing = s.localId("e.ics")
            s.store.applyLocalEdit(existing, event("e", "Edit one"), ObjectDerived(), s.clock.now())
            s.store.applyLocalEdit(existing, event("e", "Edit two"), ObjectDerived(), s.clock.now())

            val report = s.run()

            assertEquals(2, report.uploaded)
            assertEquals(2, s.putCalls().size)
            assertTrue(String(s.work.content(s.work.hrefOf("fresh.ics"))!!).contains("Third text"))
            assertTrue(String(s.work.content(s.work.hrefOf("e.ics"))!!).contains("Edit two"))
            // The existing object was sent with its ETag, the new one as a create (the fake server checks the precondition).
            assertEquals(ObjectState.CLEAN, s.state("e.ics"))
        }
    }

    @Test
    fun `TE-09 deleting a never sent object sends nothing`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("gone")
            assertEquals(DeleteOutcome.REMOVED, s.store.deleteLocally(id, s.clock.now()))

            val report = s.run()

            assertEquals(0, report.uploaded)
            assertEquals(emptyList(), s.putCalls())
            assertEquals(0, s.server.callCount("delete"))
        }
    }

    @Test
    fun `TE-09 deleting a synced object sends a DELETE with its ETag and removes the tombstone`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("old.ics", event("old", "Old"))
            s.run()
            val etag = s.local("old.ics")!!.etag
            s.store.deleteLocally(s.localId("old.ics"), s.clock.now())

            val report = s.run()

            assertEquals(1, report.uploaded)
            assertFalse(s.work.has("old.ics"))
            assertNull(s.local("old.ics"))
            assertNotNull(etag)
            assertEquals(0L, s.occ.env.count("pending_op"))
        }
    }

    // ---- local_version (SY-03, 7.5 step 3.3) ----

    @Test
    fun `SY-03 an edit made during the upload is not lost and is uploaded next with the new ETag`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("a", "First")
            var edited = false
            s.server.onCall = { call ->
                if (call == "put" && !edited) {
                    edited = true
                    s.store.applyLocalEdit(id, event("a", "Edited meanwhile"), ObjectDerived(), s.clock.now())
                }
            }

            val report = s.run()

            assertEquals(2, report.uploaded)
            assertEquals(0, report.newConflicts)
            assertEquals(2, s.putCalls().size)
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
            assertTrue(String(s.work.content(s.work.hrefOf("a.ics"))!!).contains("Edited meanwhile"))
            assertEquals(s.work.etagOf("a.ics"), s.local("a.ics")!!.etag)
        }
    }

    @Test
    fun `M4 a delete during a running PUT takes the ETag of the PUT and deletes at the server`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("a")
            var deleted = false
            s.server.onCall = { call ->
                if (call == "put" && !deleted) {
                    deleted = true
                    assertEquals(DeleteOutcome.TOMBSTONED, s.store.deleteLocally(id, s.clock.now()))
                }
            }

            val report = s.run()

            assertEquals(2, report.uploaded)
            assertFalse(s.work.has("a.ics"))
            assertNull(s.local("a.ics"))
            assertEquals(1, s.server.callCount("delete"))
        }
    }

    /** A tombstone without ETag: the PUT reached the server, the answer was lost, the object was deleted locally. */
    private suspend fun SyncEnv.tombstoneWithoutEtag(name: String = "a"): ObjectId {
        ready()
        val id = newLocal(name)
        server.failAfter("put", RemoteFailure.Unreachable)
        run()
        assertTrue(work.has("$name.ics"), "the PUT took effect at the server")
        assertNull(local("$name.ics")!!.etag)
        assertEquals(DeleteOutcome.TOMBSTONED, store.deleteLocally(id, clock.now()))
        server.calls.clear()
        return id
    }

    private fun SyncEnv.serverCalls(vararg names: String): List<String> =
        server.calls.map { it.substringBefore(':') }.filter { it in names }

    @Test
    fun `M4 a tombstone without ETag after a lost answer looks first with one multiget and then deletes`() = runTest {
        withUploadSync { s ->
            s.tombstoneWithoutEtag()

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertFalse(s.work.has("a.ics"))
            assertNull(s.local("a.ics"))
            assertEquals(listOf("multiget", "delete"), s.serverCalls("get", "multiget", "objectEtags", "delete"))
            assertEquals(listOf(listOf(s.work.hrefOf("a.ics"))), s.server.multigetBatches.takeLast(1))
        }
    }

    @Test
    fun `M4 a tombstone without ETag whose object is not at the server is simply removed`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("a")
            s.server.failOn("put:${s.work.hrefOf("a.ics")}", RemoteFailure.Unreachable)
            s.run()
            s.store.deleteLocally(id, s.clock.now())
            s.server.calls.clear()

            s.run()

            assertNull(s.local("a.ics"))
            assertEquals(0, s.server.callCount("delete"))
            assertEquals(0, s.db.noticeQueries.selectOpenNotices().executeAsList().size)
        }
    }

    @Test
    fun `M4 a tombstone without ETag whose GET has no usable ETag header deletes with the ETag of the multiget`() = runTest {
        withUploadSync { s ->
            s.tombstoneWithoutEtag()
            s.server.getWithoutEtag += s.work.hrefOf("a.ics")
            val etag = s.work.etagOf("a.ics")!!
            var deletedWith: String? = null
            s.server.onCall = { call -> if (call == "delete") deletedWith = s.work.etagOf("a.ics") }

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertFalse(s.work.has("a.ics"), "the object is deleted at the server")
            assertNull(s.local("a.ics"))
            assertEquals(etag, deletedWith, "the server held the version the multiget showed")
            assertEquals(1, s.server.callCount("delete"))
            assertEquals(0, s.server.callCount("objectEtags"), "no listing of the whole calendar")
            assertEquals(0, s.server.callCount("get"), "no separate GET")
        }
    }

    @Test
    fun `M4 a tombstone without ETag deletes with the ETag of the content that was checked - a change in between gives a conflict`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            // Another device edits the object after the multiget answered and before our DELETE arrives.
            s.server.onCall = { call -> if (call == "delete") s.work.put("a.ics", event("a", "Edited elsewhere")) }

            val report = s.run()

            assertEquals(1, report.newConflicts)
            assertEquals(QueueOp.DELETE, s.store.conflict(id)!!.localOp)
            assertEquals(ConflictKind.MODIFIED_ON_SERVER, s.store.conflict(id)!!.kind)
            assertTrue(s.work.has("a.ics"), "the newer version is not deleted")
            assertTrue(String(s.work.content(s.work.hrefOf("a.ics"))!!).contains("Edited elsewhere"))
            assertNotNull(s.local("a.ics"))
        }
    }

    @Test
    fun `M4 a tombstone without ETag whose address now holds another UID is dropped without a DELETE`() = runTest {
        withUploadSync { s ->
            s.tombstoneWithoutEtag()
            s.work.put("a.ics", event("someone-else", "Foreign"))

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(0L, s.occ.env.count("pending_op"), "the tombstone is gone")
            assertTrue(s.work.has("a.ics"), "the foreign object stays")
            assertEquals(0, s.server.callCount("delete"))
            // The download then shows the foreign object under that address; it is not ours and not a tombstone.
            assertEquals("someone-else", s.local("a.ics")!!.uid)
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
        }
    }

    @Test
    fun `M4 a tombstone without ETag whose object cannot be parsed is bounded and ends REJECTED, never dropped silently`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.work.put("a.ics", "this is not an iCalendar text")

            // The second notice is the download's: it cannot read the object either.
            s.assertBoundedUntilRejected(id, rejectNotices = 2)
        }
    }

    @Test
    fun `M4 a tombstone without ETag whose object carries no UID is counted, not dropped and not deleted`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.work.put("a.ics", "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nSUMMARY:No uid\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n")

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(SyncProblem.SERVER_ERROR, report.problem)
            assertEquals(1L, s.attempts(id), "the attempt is counted")
            assertNotNull(s.local("a.ics"), "the tombstone is not dropped")
            assertEquals(0, s.server.callCount("delete"))
            assertTrue(s.work.has("a.ics"))
        }
    }

    /** Runs until the tombstone is REJECTED: four runs keep it (attempts counted), the fifth rejects it with a notice. */
    private suspend fun SyncEnv.assertBoundedUntilRejected(id: ObjectId, waiting: String? = null, rejectNotices: Int = 1) {
        for (attempt in 1..4) {
            val report = run()
            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(SyncProblem.SERVER_ERROR, report.problem)
            assertEquals(attempt.toLong(), attempts(id), "attempt $attempt is counted")
            assertNotNull(local("a.ics"), "the tombstone is kept")
            assertEquals(ObjectState.PENDING, state("a.ics"))
            if (waiting != null) assertFalse(work.has("$waiting.ics"), "$waiting waits behind the tombstone while attempts 1-4 run")
        }
        val fifth = run()
        assertEquals(1, fifth.newRejected)
        assertEquals(ObjectState.REJECTED, state("a.ics"))
        if (waiting != null) assertTrue(work.has("$waiting.ics"), "after the rejection the next item is uploaded")
        assertEquals(rejectNotices, notices().count { it.kind == NoticeKind.OBJECT_REJECTED.name })
        assertTrue(work.has("a.ics"), "nothing was deleted at the server")
        assertEquals(0, server.callCount("delete"))
        assertEquals(0, server.callCount("objectEtags"), "never a listing of the whole calendar")
        // A rejected row is blocked: it stays REJECTED and nothing is deleted.
        run()
        assertEquals(ObjectState.REJECTED, state("a.ics"))
        assertEquals(0, server.callCount("delete"))
    }

    @Test
    fun `M4 a tombstone without ETag is bounded when the multiget keeps failing with a server error`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.server.failOn("multiget:${s.work.href}", RemoteFailure.ServerError(500), times = 50)

            s.assertBoundedUntilRejected(id)
        }
    }

    @Test
    fun `M4 a tombstone without ETag is bounded when the multiget keeps failing with a protocol problem`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            // A truncated or too large answer must neither end every upload run nor block the queue for good.
            s.server.failOn("multiget:${s.work.href}", RemoteFailure.Protocol("truncated"), times = 50)

            s.assertBoundedUntilRejected(id)
        }
    }

    @Test
    fun `M4 a tombstone without ETag is bounded when the multiget has no answer for the address`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.server.multigetUnknown += s.work.hrefOf("a.ics")

            s.assertBoundedUntilRejected(id)
        }
    }

    @Test
    fun `M4 a tombstone without ETag whose multiget shows the object without an ETag is not deleted and not dropped`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.server.multigetWithoutEtag += s.work.hrefOf("a.ics")

            s.run()

            assertEquals(0, s.server.callCount("delete"), "no DELETE without an ETag")
            assertTrue(s.work.has("a.ics"))
            assertNotNull(s.local("a.ics"), "the tombstone is not dropped")
            assertEquals(1L, s.attempts(id), "the attempt is counted")
        }
    }

    @Test
    fun `M4 a second queued item waits behind a failing tombstone and is uploaded after it is REJECTED`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.newLocal("b")
            s.server.failOn("multiget:${s.work.href}", RemoteFailure.ServerError(500), times = 50)

            s.assertBoundedUntilRejected(id, waiting = "b")
        }
    }

    @Test
    fun `M4 offline and 401 on the multiget of a tombstone still end the run and count nothing`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.newLocal("b")
            s.auth.outcome = AuthRejectionOutcome.MARKED_INVALID
            val failures = listOf(RemoteFailure.Unreachable to SyncOutcome.OFFLINE, RemoteFailure.AuthInvalid to SyncOutcome.AUTH_INVALID)
            for ((failure, outcome) in failures) {
                s.server.failOn("multiget:${s.work.href}", failure)
                val report = s.run()
                assertEquals(outcome, report.outcome, failure.toString())
                assertEquals(0L, s.attempts(id), "nothing is counted")
                assertEquals(ObjectState.PENDING, s.state("a.ics"))
                assertFalse(s.work.has("b.ics"))
            }
            assertEquals(0, s.server.callCount("delete"))
        }
    }

    @Test
    fun `M4 a tombstone without ETag whose calendar is confirmed gone (REPORT 404, missing from the list) is removed`() = runTest {
        withUploadSync { s ->
            s.tombstoneWithoutEtag()
            // The listing no longer shows the calendar (another one is listed, so the list is plausible): the run counts it as
            // missing before the upload starts, and the 404 on the REPORT confirms it.
            s.server.calendar("other")
            s.server.hidden += s.work.href
            s.server.failOn("multiget:${s.work.href}", RemoteFailure.NotFound)

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(0L, s.occ.env.count("pending_op"), "the tombstone is gone")
            assertEquals(0, s.server.callCount("delete"))
            assertEquals(0, s.notices().size)
        }
    }

    @Test
    fun `M4 a REPORT 404 for a calendar that is still listed is bounded and the tombstone is not removed`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.newLocal("b")
            s.server.failOn("multiget:${s.work.href}", RemoteFailure.NotFound, times = 50)

            s.assertBoundedUntilRejected(id, waiting = "b")
        }
    }

    @Test
    fun `M4 the only calendar deleted on the server - the first REPORT 404 is counted, the next run removes the tombstone`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            // The calendar is gone at the server: the listing is empty, so the list phase never counts it missing by itself.
            s.server.calendarList.remove(s.work.href)

            val first = s.run()

            assertEquals(SyncOutcome.PARTIAL, first.outcome)
            assertEquals(1L, s.attempts(id), "the first 404 counts one attempt")
            assertEquals(1L, s.row().missing_count, "and counts the calendar missing")
            assertNotNull(s.local("a.ics"), "nothing is removed in the same run")

            s.run()

            assertEquals(0L, s.occ.env.count("pending_op"), "the tombstone is removed")
            assertNull(s.local("a.ics"))
            assertEquals(0, s.server.callCount("delete"))
            assertEquals(0, s.notices().size)
        }
    }

    @Test
    fun `M4 a calendar deleted on the server next to another one - the tombstone goes, the calendar row waits for its 24 hours`() = runTest {
        withUploadSync { s ->
            s.tombstoneWithoutEtag()
            // Another calendar keeps the listing plausible and not empty, so the list phase counts the missing one itself.
            s.server.calendar("other")
            s.server.calendarList.remove(s.work.href)

            s.run()

            assertEquals(0L, s.occ.env.count("pending_op"), "listed missing and REPORT 404 - nothing is left to delete")
            assertNull(s.local("a.ics"))
            assertEquals(0, s.server.callCount("delete"))
            assertTrue(s.calendarRowExists(), "the calendar row is not removed in the first run")

            // A second miss counts, but the upload phase has not shortened the span: still not removed within 24 hours.
            s.run()
            assertTrue(s.calendarRowExists(), "the span of 24 hours is not shortened")

            s.clock.advance(java.time.Duration.ofHours(25))
            s.run()
            assertFalse(s.calendarRowExists())
        }
    }

    @Test
    fun `M4 a transient REPORT 404 for a listed calendar is counted and the next run deletes normally`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.server.failOn("multiget:${s.work.href}", RemoteFailure.NotFound)
            // The download of the same run must not see the object: it would turn the ETag-less tombstone into a conflict.
            s.server.failOn("syncCollection:${s.work.href}", RemoteFailure.ServerError(500))

            val first = s.run()

            assertEquals(SyncOutcome.PARTIAL, first.outcome)
            assertEquals(1L, s.attempts(id))
            assertEquals(1L, s.row().missing_count)
            assertTrue(s.work.has("a.ics"))

            s.run()

            assertFalse(s.work.has("a.ics"), "the object is deleted at the server")
            assertEquals(0L, s.occ.env.count("pending_op"))
            assertNull(s.local("a.ics"))
            assertEquals(0L, s.row().missing_count, "the listing reset the count")
        }
    }

    @Test
    fun `M4 throttled and 503 on the multiget of a tombstone end the run and count nothing`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.newLocal("b")
            for (failure in listOf(RemoteFailure.Throttled(10), RemoteFailure.ServerError(503))) {
                s.server.failOn("multiget:${s.work.href}", failure)
                val report = s.run()
                assertEquals(SyncOutcome.FAILED, report.outcome, failure.toString())
                assertEquals(0L, s.attempts(id), "nothing is counted")
                assertFalse(s.work.has("b.ics"))
            }
        }
    }

    @Test
    fun `M4 a 403 on the REPORT of a tombstone is bounded and never reaches the write revocation`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.work.rights = RemoteRights.NONE
            s.server.listingStaleRights = true
            s.server.failOn("multiget:${s.work.href}", RemoteFailure.Forbidden, times = 50)

            s.assertBoundedUntilRejected(id)

            assertEquals(403, s.local("a.ics")!!.reject_status?.toInt())
            assertEquals(0, s.server.callCount("calendarRights"), "a read says nothing about the write rights")
            assertTrue(s.row().can_modify, "the calendar rights are untouched")
            assertEquals(listOf(NoticeKind.OBJECT_REJECTED.name), s.notices().map { it.kind })
        }
    }

    @Test
    fun `M4 a client error on the REPORT of a tombstone is bounded, not rejected at once`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.server.failOn("multiget:${s.work.href}", RemoteFailure.Rejected(400), times = 50)

            s.assertBoundedUntilRejected(id)

            assertEquals(400, s.local("a.ics")!!.reject_status?.toInt())
        }
    }

    @Test
    fun `M4 a DELETE with 412 followed by an unreadable GET is bounded and ends REJECTED`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            // The multiget shows the object, then it is replaced by text that cannot be read before our DELETE arrives.
            s.server.onCall = { call -> if (call == "delete") s.work.put("a.ics", "this is not an iCalendar text") }

            val first = s.run()

            assertEquals(SyncOutcome.PARTIAL, first.outcome)
            assertEquals(1L, s.attempts(id), "the attempt is counted")
            assertEquals(1, s.server.callCount("get"), "the text was read back after the 412")
            s.server.onCall = {}
            for (attempt in 2..4) {
                assertEquals(SyncOutcome.PARTIAL, s.run().outcome)
                assertEquals(attempt.toLong(), s.attempts(id))
            }
            assertEquals(1, s.run().newRejected)
            assertEquals(ObjectState.REJECTED, s.state("a.ics"))
            assertTrue(s.work.has("a.ics"), "nothing was deleted at the server")
        }
    }

    @Test
    fun `M4 a DELETE with 412 followed by a failing GET with a protocol problem is counted, it does not abort the run`() = runTest {
        withUploadSync { s ->
            val id = s.tombstoneWithoutEtag()
            s.newLocal("b")
            // The DELETE answers 412 (the object changed in between), the read-back then fails (too large, bad encoding).
            s.server.scriptDelete(RemoteDeleteOutcome.PreconditionFailed)
            s.server.failOn("get:${s.work.hrefOf("a.ics")}", RemoteFailure.Protocol("too_large"))

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome, "a run level abort would be FAILED")
            assertEquals(SyncProblem.SERVER_ERROR, report.problem)
            assertEquals(1L, s.attempts(id), "the attempt is counted")
            assertNotNull(s.local("a.ics"), "the tombstone is not dropped")
            assertTrue(s.work.has("a.ics"), "nothing was deleted at the server")
            assertFalse(s.work.has("b.ics"), "the order is kept")
        }
    }

    // ---- lost answers (M5) ----

    @Test
    fun `M5 a lost answer on an edit with identical server content gives no conflict`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Original"))
            s.run()
            val id = s.localId("e.ics")
            s.store.applyLocalEdit(id, event("e", "Edited"), ObjectDerived(), s.clock.now())
            s.server.failAfter("put", RemoteFailure.Unreachable)
            assertEquals(SyncOutcome.OFFLINE, s.run().outcome)

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(0, report.newConflicts)
            assertEquals(ObjectState.CLEAN, s.state("e.ics"))
            assertEquals(s.work.etagOf("e.ics"), s.local("e.ics")!!.etag)
            assertNull(s.store.queuedOp(id))
        }
    }

    @Test
    fun `M5 a lost answer on a create with identical server content gives no conflict`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.newLocal("a")
            s.server.failAfter("put", RemoteFailure.Unreachable)
            s.run()

            val report = s.run()

            assertEquals(0, report.newConflicts)
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
            assertEquals(s.work.etagOf("a.ics"), s.local("a.ics")!!.etag)
        }
    }

    @Test
    fun `M5 a create that finds its own earlier upload changed by the server takes the ETag and is sent again`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.newLocal("a", "Mine")
            s.server.failAfter("put", RemoteFailure.Unreachable)
            s.run()
            // Somebody else changed the object that our lost upload created.
            s.work.put("a.ics", event("a", "Changed by somebody"))

            val report = s.run()

            assertEquals(0, report.newConflicts)
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
            assertTrue(String(s.work.content(s.work.hrefOf("a.ics"))!!).contains("Mine"), "our version counts")
        }
    }

    @Test
    fun `7-5 a PUT that stores without a usable ETag is read back`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("a", "Mine")
            s.server.putReturnsNoEtag = true

            val report = s.run()

            assertEquals(1, report.uploaded)
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
            assertEquals(s.work.etagOf("a.ics"), s.local("a.ics")!!.etag)
            assertNull(s.store.queuedOp(id))
            assertEquals(1, s.server.callCount("get"))
        }
    }

    /** Four runs keep the object (an attempt each, the queue behind it waits), the fifth rejects it, then the next item goes on. */
    private suspend fun SyncEnv.assertReadBackBounded(id: ObjectId, name: String, waiting: String, rejectNotices: Int = 1) {
        for (attempt in 1..4) {
            val report = run()
            assertEquals(SyncOutcome.PARTIAL, report.outcome, "attempt $attempt is no run level abort")
            assertEquals(SyncProblem.SERVER_ERROR, report.problem)
            assertEquals(attempt.toLong(), attempts(id), "attempt $attempt is counted")
            assertEquals(ObjectState.PENDING, state("$name.ics"))
            assertFalse(work.has("$waiting.ics"), "$waiting waits behind $name")
        }
        val fifth = run()
        assertEquals(1, fifth.newRejected)
        assertEquals(ObjectState.REJECTED, state("$name.ics"))
        assertTrue(work.has("$waiting.ics"), "after the rejection the next item is uploaded")
        assertEquals(rejectNotices, notices().count { it.kind == NoticeKind.OBJECT_REJECTED.name })
    }

    /** An edited, synced object e whose PUT answers 412 in each of five runs, and an item b that waits behind it. */
    private suspend fun SyncEnv.editedWithFailing412(): ObjectId {
        ready()
        work.put("e.ics", event("e", "Original"))
        run()
        val id = localId("e.ics")
        store.applyLocalEdit(id, event("e", "Mine"), ObjectDerived(), clock.now())
        newLocal("b")
        repeat(5) { server.scriptPut(PutOutcome.PreconditionFailed) }
        return id
    }

    @Test
    fun `7-5 a Protocol failure on the read back after a PUT without ETag is bounded and does not block the queue`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("a")
            s.newLocal("b")
            // The PUT of a answers "stored" without an ETag in each of the five runs (b is sent normally after the rejection).
            repeat(5) { s.server.scriptPut(PutOutcome.Stored(null)) }
            s.server.failOn("get:${s.work.hrefOf("a.ics")}", RemoteFailure.Protocol("too_large"), times = 50)

            s.assertReadBackBounded(id, "a", "b")
        }
    }

    @Test
    fun `7-5 a Protocol failure on the read back after a 412 on a PUT is bounded and does not block the queue`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Original"))
            s.run()
            val id = s.localId("e.ics")
            s.store.applyLocalEdit(id, event("e", "Mine"), ObjectDerived(), s.clock.now())
            s.newLocal("b")
            // The PUT of e answers 412 in each of the five runs (the object changed in between), the read-back then fails (encoding).
            repeat(5) { s.server.scriptPut(PutOutcome.PreconditionFailed) }
            s.server.failOn("get:${s.work.hrefOf("e.ics")}", RemoteFailure.Protocol("encoding"), times = 50)

            s.assertReadBackBounded(id, "e", "b")
        }
    }

    @Test
    fun `IM-04 a Protocol failure on the read of the address a 409 names is counted and does not abort the run`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("other.ics", event("same", "On the server"))
            s.run()
            val id = s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("mine.ics"), "same", event("same", "Imported"), ObjectDerived(), s.clock.now())
            s.newLocal("b")
            s.server.scriptPut(PutOutcome.UidConflict(s.work.hrefOf("other.ics")))
            s.store.removeObject(s.localId("other.ics"))
            s.server.failOn("get:${s.work.hrefOf("other.ics")}", RemoteFailure.Protocol("truncated"))

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome, "a run level abort would be FAILED")
            assertEquals(SyncProblem.SERVER_ERROR, report.problem)
            assertEquals(1L, s.attempts(id), "the attempt is counted")
            assertEquals(ObjectState.PENDING, s.state("mine.ics"))
            assertFalse(s.work.has("b.ics"), "the order is kept")
        }
    }

    @Test
    fun `offline on the read back after a PUT still ends the run and counts nothing`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("a")
            s.server.putReturnsNoEtag = true
            s.server.failOn("get:${s.work.hrefOf("a.ics")}", RemoteFailure.Unreachable)

            val report = s.run()

            assertEquals(SyncOutcome.OFFLINE, report.outcome)
            assertEquals(0L, s.attempts(id))
        }
    }

    @Test
    fun `7-5 a read back after a PUT that finds no object is bounded and the next item goes on`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("a")
            s.newLocal("b")
            // "Stored" without an ETag, but nothing is at the server: the GET answers 404.
            repeat(5) { s.server.scriptPut(PutOutcome.Stored(null)) }

            s.assertReadBackBounded(id, "a", "b")
        }
    }

    @Test
    fun `7-5 a read back after a PUT without a usable ETag header is counted, not accepted and not a silent loop`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("a")
            s.server.putReturnsNoEtag = true
            s.server.getWithoutEtag += s.work.hrefOf("a.ics")

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(SyncProblem.SERVER_ERROR, report.problem)
            assertEquals(1L, s.attempts(id), "the attempt is counted")
            assertEquals(0, report.uploaded)
        }
    }

    @Test
    fun `7-5 a 412 whose read back cannot be parsed is bounded and the next item goes on`() = runTest {
        withUploadSync { s ->
            val id = s.editedWithFailing412()
            s.work.put("e.ics", "this is not an iCalendar text")

            // The second notice is the download's: it cannot read the object either.
            s.assertReadBackBounded(id, "e", "b", rejectNotices = 2)
        }
    }

    @Test
    fun `7-5 a 412 whose read back holds our own content but no usable ETag is no conflict, it is counted`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Original"))
            s.run()
            val id = s.localId("e.ics")
            s.store.applyLocalEdit(id, event("e", "Mine"), ObjectDerived(), s.clock.now())
            // Our earlier upload did arrive, its answer was lost; a proxy now hides the ETag of the GET.
            s.work.put("e.ics", event("e", "Mine"))
            s.server.scriptPut(PutOutcome.PreconditionFailed)
            s.server.getWithoutEtag += s.work.hrefOf("e.ics")
            // The download would reconcile the equal content and remove the queue row: keep it away from the object.
            s.server.failOn("multiget:${s.work.href}", RemoteFailure.ServerError(500), times = 50)

            val report = s.run()

            assertEquals(0, report.newConflicts, "our own upload is no conflict")
            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(SyncProblem.SERVER_ERROR, report.problem)
            assertEquals(ObjectState.PENDING, s.state("e.ics"))
            assertEquals(1L, s.attempts(id), "the attempt is counted")
        }
    }

    @Test
    fun `IM-04 a 409 whose named address holds no object is bounded and the next item goes on`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("a.ics"), "same", event("same", "Imported"), ObjectDerived(), s.clock.now())
            s.newLocal("b")
            repeat(5) { s.server.scriptPut(PutOutcome.UidConflict(s.work.hrefOf("nowhere.ics"))) }

            s.assertReadBackBounded(id, "a", "b")
        }
    }

    @Test
    fun `7-5 a 403 on the read back after a 412 is bounded and never reaches the write revocation`() = runTest {
        withUploadSync { s ->
            val id = s.editedWithFailing412()
            s.work.rights = RemoteRights.NONE
            s.server.listingStaleRights = true
            s.server.failOn("get:${s.work.hrefOf("e.ics")}", RemoteFailure.Forbidden, times = 50)

            s.assertReadBackBounded(id, "e", "b")

            assertEquals(0, s.server.callCount("calendarRights"), "a read says nothing about the write rights")
            assertTrue(s.row().can_modify, "the calendar rights are untouched")
            assertEquals(403, s.local("e.ics")!!.reject_status?.toInt())
            assertEquals(listOf(NoticeKind.OBJECT_REJECTED.name), s.notices().map { it.kind })
        }
    }

    @Test
    fun `7-5 a 403 on the read back after a PUT without ETag is bounded and never reaches the write revocation`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("a")
            s.newLocal("b")
            repeat(5) { s.server.scriptPut(PutOutcome.Stored(null)) }
            s.work.rights = RemoteRights.NONE
            s.server.listingStaleRights = true
            s.server.failOn("get:${s.work.hrefOf("a.ics")}", RemoteFailure.Forbidden, times = 50)

            s.assertReadBackBounded(id, "a", "b")

            assertEquals(0, s.server.callCount("calendarRights"), "a read says nothing about the write rights")
            assertTrue(s.row().can_modify, "the calendar rights are untouched")
            assertEquals(403, s.local("a.ics")!!.reject_status?.toInt())
            assertEquals(listOf(NoticeKind.OBJECT_REJECTED.name), s.notices().map { it.kind })
        }
    }

    @Test
    fun `7-5 a create that gets a 412 and then finds no object is bounded and the next item goes on`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("a")
            s.newLocal("b")
            // The PUT says "exists" (If-None-Match failed), but the GET finds nothing: no retry loop without a count.
            repeat(5) { s.server.scriptPut(PutOutcome.PreconditionFailed) }

            s.assertReadBackBounded(id, "a", "b")
        }
    }

    @Test
    fun `7-5 a 400 on the read back after a 412 is bounded, not rejected at once`() = runTest {
        withUploadSync { s ->
            val id = s.editedWithFailing412()
            s.server.failOn("get:${s.work.hrefOf("e.ics")}", RemoteFailure.Rejected(400), times = 50)

            s.assertReadBackBounded(id, "e", "b")

            assertEquals(400, s.local("e.ics")!!.reject_status?.toInt())
        }
    }

    @Test
    fun `7-5 the attempts of a failing read back start again after a new local edit`() = runTest {
        withUploadSync { s ->
            val id = s.editedWithFailing412()
            s.server.failOn("get:${s.work.hrefOf("e.ics")}", RemoteFailure.Forbidden, times = 50)
            s.run()
            s.run()
            assertEquals(2L, s.attempts(id))

            s.store.applyLocalEdit(id, event("e", "Mine again"), ObjectDerived(), s.clock.now())

            assertEquals(0L, s.attempts(id), "a new edit is a fresh operation")
            assertEquals(ObjectState.PENDING, s.state("e.ics"))
        }
    }

    @Test
    fun `7-5 throttled, 503 and offline on the read back after a 412 still end the run`() = runTest {
        withUploadSync { s ->
            val id = s.editedWithFailing412()
            s.server.failOn("get:${s.work.hrefOf("e.ics")}", RemoteFailure.Throttled(10))
            s.server.failOn("get:${s.work.hrefOf("e.ics")}", RemoteFailure.ServerError(503))
            s.server.failOn("get:${s.work.hrefOf("e.ics")}", RemoteFailure.Unreachable)
            for (outcome in listOf(SyncOutcome.FAILED, SyncOutcome.FAILED, SyncOutcome.OFFLINE)) {
                assertEquals(outcome, s.run().outcome)
                assertEquals(0L, s.attempts(id))
            }
            assertFalse(s.work.has("b.ics"))
        }
    }

    // ---- 409 (7.5 step 3.5) ----

    @Test
    fun `IM-04 a 409 no-uid-conflict switches the object to the address the server names`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("other.ics", event("same", "On the server"))
            s.run()
            val id = s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("mine.ics"), "same", event("same", "Imported"), ObjectDerived(), s.clock.now())
            s.server.scriptPut(PutOutcome.UidConflict(s.work.hrefOf("other.ics")))
            // The local copy of other.ics would hold the address: take it away so the switch is possible (IM-04 imports find the object first).
            s.store.removeObject(s.localId("other.ics"))

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(s.work.hrefOf("other.ics"), s.store.database.calendarObjectQueries.selectObjectById(id.value).executeAsOne().href)
            assertEquals(ObjectState.CLEAN, s.state("other.ics"))
            assertTrue(String(s.work.content(s.work.hrefOf("other.ics"))!!).contains("Imported"))
            assertFalse(s.work.has("mine.ics"))
        }
    }

    @Test
    fun `IM-04 a 409 without an address, or with an address a local object holds, rejects the object`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("other.ics", event("same", "On the server"))
            s.run()
            val a = s.newLocal("a")
            val b = s.newLocal("b")
            s.server.scriptPut(PutOutcome.UidConflict(null))
            s.server.scriptPut(PutOutcome.UidConflict(s.work.hrefOf("other.ics")))

            val report = s.run()

            assertEquals(2, report.newRejected)
            assertEquals(ObjectState.REJECTED, s.state("a.ics"))
            assertEquals(ObjectState.REJECTED, s.state("b.ics"))
            assertEquals(409, s.local("a.ics")!!.reject_status?.toInt())
            assertNotNull(a)
            assertNotNull(b)
        }
    }

    // ---- 412 and the rows of 7.7 ----

    @Test
    fun `7-7 PENDING PUT with a changed server version becomes MODIFIED_ON_SERVER and keeps the local text`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Original"))
            s.run()
            val id = s.localId("e.ics")
            s.store.applyLocalEdit(id, event("e", "Mine"), ObjectDerived(), s.clock.now())
            s.work.put("e.ics", event("e", "Theirs"))
            // The calendar's ctag changed, but make the 412 happen in the upload: the download comes after it.

            val report = s.run()

            assertEquals(1, report.newConflicts)
            assertEquals(ObjectState.CONFLICT, s.state("e.ics"))
            assertEquals(ConflictKind.MODIFIED_ON_SERVER, s.store.conflict(id)!!.kind)
            assertTrue(s.store.conflictServerContent(id)!!.contains("Theirs"))
            assertTrue(s.store.objectContent(id)!!.contains("Mine"))
            assertEquals(QueueOp.PUT, s.store.queuedOp(id))
            assertEquals(1, s.putCalls().size, "a blocked object is not tried again")
        }
    }

    @Test
    fun `7-7 PENDING PUT with ETag and a 404 on the GET becomes DELETED_ON_SERVER`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Original"))
            s.run()
            val id = s.localId("e.ics")
            s.store.applyLocalEdit(id, event("e", "Mine"), ObjectDerived(), s.clock.now())
            s.work.remove("e.ics")

            val report = s.run()

            assertEquals(1, report.newConflicts)
            assertEquals(ConflictKind.DELETED_ON_SERVER, s.store.conflict(id)!!.kind)
            assertEquals(ObjectState.CONFLICT, s.state("e.ics"))
        }
    }

    @Test
    fun `7-7 PENDING DELETE with a changed server version becomes a conflict that remembers the delete`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Original"))
            s.run()
            val id = s.localId("e.ics")
            s.store.deleteLocally(id, s.clock.now())
            s.work.put("e.ics", event("e", "Theirs"))

            val report = s.run()

            assertEquals(1, report.newConflicts)
            assertEquals(QueueOp.DELETE, s.store.conflict(id)!!.localOp)
            assertEquals(ConflictKind.MODIFIED_ON_SERVER, s.store.conflict(id)!!.kind)
            assertTrue(s.work.has("e.ics"), "nothing was deleted at the server")
        }
    }

    @Test
    fun `7-7 PENDING DELETE of an object the server already deleted is removed`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Original"))
            s.run()
            val id = s.localId("e.ics")
            s.store.deleteLocally(id, s.clock.now())
            s.work.remove("e.ics")

            val report = s.run()

            assertEquals(0, report.newConflicts)
            assertNull(s.local("e.ics"))
        }
    }

    // ---- failures per object (7.8, M6) ----

    @Test
    fun `M6 a rejected object does not block the rest and the download still runs`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.newLocal("a", "Title of a")
            s.newLocal("b")
            s.newLocal("c")
            s.server.failOn("put:${s.work.hrefOf("a.ics")}", RemoteFailure.Rejected(422))
            s.work.put("x.ics", event("x", "From the server", "20260320"))

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(1, report.newRejected)
            assertEquals(2, report.uploaded)
            assertEquals(ObjectState.REJECTED, s.state("a.ics"))
            assertEquals(422, s.local("a.ics")!!.reject_status?.toInt())
            assertEquals(ObjectState.CLEAN, s.state("b.ics"))
            assertEquals(ObjectState.CLEAN, s.state("c.ics"))
            assertNotNull(s.local("x.ics"), "the download ran")
            val notice = s.notices().single()
            assertEquals(NoticeKind.OBJECT_REJECTED.name, notice.kind)
            assertEquals("Title of a", notice.event_title)
            assertEquals("Work", notice.calendar_name)
            // A rejected row is blocked: it is not sent again.
            s.server.calls.clear()
            s.run()
            assertEquals(emptyList(), s.putCalls())
        }
    }

    @Test
    fun `M6 every client error rejects at once`() = runTest {
        withUploadSync { s ->
            s.ready()
            val statuses = listOf(400, 405, 409, 413, 415, 422)
            statuses.forEachIndexed { index, status ->
                s.newLocal("o$index")
                s.server.failOn("put:${s.work.hrefOf("o$index.ics")}", RemoteFailure.Rejected(status))
            }
            val report = s.run()
            assertEquals(statuses.size, report.newRejected)
            statuses.forEachIndexed { index, status -> assertEquals(status, s.local("o$index.ics")!!.reject_status?.toInt()) }
        }
    }

    @Test
    fun `M6 500 five times gives REJECTED and until then the phase ends with the order kept`() = runTest {
        withUploadSync { s ->
            s.ready()
            val a = s.newLocal("a")
            s.newLocal("b")
            s.server.failOn("put:${s.work.hrefOf("a.ics")}", RemoteFailure.ServerError(500), times = 5)
            s.work.put("x.ics", event("x", "From the server", "20260320"))

            for (attempt in 1..4) {
                val report = s.run()
                assertEquals(SyncOutcome.PARTIAL, report.outcome)
                assertEquals(SyncProblem.SERVER_ERROR, report.problem)
                assertEquals(attempt.toLong(), s.attempts(a), "attempt $attempt is counted")
                assertFalse(s.work.has("b.ics"), "b waits behind a")
                assertEquals(ObjectState.PENDING, s.state("a.ics"))
            }
            assertTrue(s.db.syncStateQueries.selectSyncState().executeAsOne().last_upload_failed)
            assertNotNull(s.local("x.ics"), "the download runs although the upload phase ended")

            val fifth = s.run()

            assertEquals(1, fifth.newRejected)
            assertEquals(ObjectState.REJECTED, s.state("a.ics"))
            assertEquals(500, s.local("a.ics")!!.reject_status?.toInt())
            assertTrue(s.work.has("b.ics"), "after the rejection the rest goes on")
            assertEquals(NoticeKind.OBJECT_REJECTED.name, s.notices().single().kind)
        }
    }

    @Test
    fun `7-8 507 ends only the upload phase and counts nothing`() = runTest {
        withUploadSync { s ->
            s.ready()
            val a = s.newLocal("a")
            s.newLocal("b")
            s.server.failOn("put:${s.work.hrefOf("a.ics")}", RemoteFailure.InsufficientStorage)
            s.work.put("x.ics", event("x", "From the server", "20260320"))

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(SyncProblem.STORAGE_FULL, report.problem)
            assertEquals(0L, s.attempts(a))
            assertFalse(s.work.has("b.ics"))
            assertNotNull(s.local("x.ics"))
            assertEquals("STORAGE_FULL", s.db.syncStateQueries.selectSyncState().executeAsOne().problem)
            assertEquals(0, report.newRejected)
        }
    }

    @Test
    fun `7-8 offline, 429, 503 and a certificate error end the whole run and count nothing`() = runTest {
        withUploadSync { s ->
            s.ready()
            val a = s.newLocal("a")
            s.work.put("x.ics", event("x", "From the server", "20260320"))
            val failures = listOf(
                RemoteFailure.Unreachable to SyncOutcome.OFFLINE,
                RemoteFailure.Throttled(10) to SyncOutcome.FAILED,
                RemoteFailure.ServerError(503) to SyncOutcome.FAILED,
                RemoteFailure.Certificate to SyncOutcome.FAILED,
            )
            for ((failure, outcome) in failures) {
                s.server.failOn("put:${s.work.hrefOf("a.ics")}", failure)
                val report = s.run()
                assertEquals(outcome, report.outcome)
                assertEquals(0L, s.attempts(a))
                assertNull(s.local("x.ics"), "no download after a run level failure")
            }
            assertEquals(ObjectState.PENDING, s.state("a.ics"))
        }
    }

    @Test
    fun `KO-04 a 401 during the upload is reported to the account code`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.newLocal("a")
            s.server.failOn("put:${s.work.hrefOf("a.ics")}", RemoteFailure.AuthInvalid)
            s.auth.outcome = AuthRejectionOutcome.MARKED_INVALID

            val report = s.run()

            assertEquals(SyncOutcome.AUTH_INVALID, report.outcome)
            assertEquals(1, s.auth.rejected.size)
            assertEquals(ObjectState.PENDING, s.state("a.ics"))
        }
    }

    @Test
    fun `7-5 a 403 on a calendar that still allows writing rejects the object`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.newLocal("a")
            s.server.failOn("put:${s.work.hrefOf("a.ics")}", RemoteFailure.Forbidden)

            val report = s.run()

            assertEquals(1, report.newRejected)
            assertEquals(ObjectState.REJECTED, s.state("a.ics"))
            assertEquals(403, s.local("a.ics")!!.reject_status?.toInt())
        }
    }

    @Test
    fun `7-5 a 403 on a calendar without write access gives up the waiting changes as for a revoked right`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Server version"))
            s.run()
            val edited = s.localId("e.ics")
            s.store.applyLocalEdit(edited, event("e", "Mine"), ObjectDerived(), s.clock.now())
            s.newLocal("a")
            // The list still says "writable" (stale privileges), the PUT is refused, the rights call says read only.
            s.server.failOn("put:${s.work.hrefOf("e.ics")}", RemoteFailure.Forbidden)
            s.work.rights = RemoteRights.NONE
            s.server.listingStaleRights = true

            val report = s.run()

            assertEquals(0, report.newRejected)
            assertFalse(s.row().can_modify)
            assertEquals(NoticeKind.WRITE_REVOKED.name, s.notices().single().kind)
            assertEquals(ObjectState.REJECTED, s.state("a.ics"), "a new object is kept as rejected (M1)")
            assertEquals(1L, s.occ.env.count("pending_op"))
        }
    }

    @Test
    fun `7-6 editing a rejected object puts it back into the queue`() = runTest {
        withUploadSync { s ->
            s.ready()
            val a = s.newLocal("a")
            s.newLocal("b")
            s.server.failOn("put:${s.work.hrefOf("a.ics")}", RemoteFailure.Rejected(400))
            s.run()
            assertEquals(ObjectState.REJECTED, s.state("a.ics"))

            s.store.applyLocalEdit(a, event("a", "Fixed"), ObjectDerived(), s.clock.now())
            assertEquals(ObjectState.PENDING, s.state("a.ics"))
            assertEquals(QueueOp.PUT, s.store.queuedOp(a))
            val report = s.run()

            assertEquals(1, report.uploaded)
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
            assertTrue(String(s.work.content(s.work.hrefOf("a.ics"))!!).contains("Fixed"))
        }
    }

    @Test
    fun `7-5 suppress scheduling is passed on for imported invitations`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("inv.ics"), "inv", event("inv", "Invitation"), ObjectDerived(), s.clock.now(), suppressScheduling = true)
            s.newLocal("plain")

            s.run()

            assertEquals(listOf(s.work.hrefOf("inv.ics") to true, s.work.hrefOf("plain.ics") to false), s.server.puts.toList())
        }
    }

    @Test
    fun `M4 an object that is gone locally when its PUT is confirmed is deleted at the server again`() = runTest {
        withUploadSync { s ->
            s.ready()
            val id = s.newLocal("a")
            var removed = false
            s.server.onCall = { call ->
                if (call == "put" && !removed) {
                    removed = true
                    s.store.removeObject(id)
                }
            }

            s.run()

            assertFalse(s.work.has("a.ics"))
            assertEquals(1, s.server.callCount("delete"))
        }
    }

    // ---- ordered pairs (7.6) ----

    private fun siblingText(uid: String, summary: String, sibling: String, day: String = "20260310") =
        eventText(uid, "DTSTART:${day}T090000Z", "DTEND:${day}T100000Z", "SUMMARY:$summary", "RELATED-TO;RELTYPE=SIBLING:$sibling")

    @Test
    fun `7-6 a series split uploads the new series before the old one`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("old.ics", event("old", "Old series"))
            s.run()
            val oldId = s.localId("old.ics")
            val newId = s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("new.ics"), "new", siblingText("new", "New series", "old"), ObjectDerived(), s.clock.now())
            s.store.applyLocalEdit(oldId, siblingText("old", "Old series shortened", "new"), ObjectDerived(), s.clock.now(), QueuePosition.END)

            val report = s.run()

            assertEquals(2, report.uploaded)
            assertEquals(listOf("new.ics", "old.ics").map { s.work.hrefOf(it) }, s.putCalls())
            assertEquals(ObjectState.CLEAN, s.state("new.ics"))
            assertEquals(ObjectState.CLEAN, s.state("old.ics"))
            assertNotNull(newId)
        }
    }

    @Test
    fun `7-6 the old object of a split is not uploaded while the new one is rejected`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("old.ics", event("old", "Old series"))
            s.run()
            val oldId = s.localId("old.ics")
            s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("new.ics"), "new", siblingText("new", "New series", "old"), ObjectDerived(), s.clock.now())
            s.store.applyLocalEdit(oldId, siblingText("old", "Old series shortened", "new"), ObjectDerived(), s.clock.now(), QueuePosition.END)
            s.server.failOn("put:${s.work.hrefOf("new.ics")}", RemoteFailure.Rejected(400))

            val report = s.run()

            assertEquals(1, report.newRejected)
            assertEquals(listOf(s.work.hrefOf("new.ics")), s.putCalls(), "the old series was not touched")
            assertEquals(ObjectState.PENDING, s.state("old.ics"))
            assertTrue(String(s.work.content(s.work.hrefOf("old.ics"))!!).contains("Old series"))
        }
    }

    @Test
    fun `7-6 a calendar move does not delete the old object before the new one is uploaded`() = runTest {
        withUploadSync { s ->
            val home = s.server.calendar("home")
            s.ready()
            s.work.put("m.ics", event("m", "Moving"))
            home.put("seed.ics", event("hseed", "Home seed", "20260301"))
            s.run()
            val homeId = s.calendarId(home)
            val oldId = s.localId("m.ics")
            // The move: new object in the target calendar under the same UID, then the old one is deleted (the old one last).
            s.store.insertLocalObject(homeId, home.hrefOf("m.ics"), "m", event("m", "Moving"), ObjectDerived(), s.clock.now())
            s.store.deleteLocally(oldId, s.clock.now(), QueuePosition.END)
            s.server.failOn("put:${home.hrefOf("m.ics")}", RemoteFailure.Rejected(422))

            s.run()

            assertTrue(s.work.has("m.ics"), "the old object stays on the server")
            assertEquals(0, s.server.callCount("delete"))
            assertEquals(ObjectState.REJECTED, s.state("m.ics", home))

            // After the new object succeeded (retried), the old one goes.
            s.rejected.retry(s.localId("m.ics", home))
            s.run()
            assertTrue(home.has("m.ics"))
            assertFalse(s.work.has("m.ics"))
            assertNull(s.local("m.ics"))
        }
    }

    /** The undo of a split after the upload: the restored old series is queued after the DELETE of the new series (AP-15 m2). */
    private suspend fun SyncEnv.undoOfSplit(): Pair<ObjectId, ObjectId> {
        ready()
        work.put("old.ics", siblingText("old", "Old series shortened", "new"))
        work.put("new.ics", siblingText("new", "New series", "old"))
        run()
        val oldId = localId("old.ics")
        val newId = localId("new.ics")
        // Wrong order on purpose: the DELETE of the new series first, the restored old series after it.
        store.deleteLocally(newId, clock.now(), QueuePosition.END)
        store.applyLocalEdit(oldId, event("old", "Old series"), ObjectDerived(), clock.now(), QueuePosition.END)
        return oldId to newId
    }

    @Test
    fun `7-6 the tombstone of the new series of an undone split waits until the restored old series is uploaded`() = runTest {
        withUploadSync { s ->
            s.undoOfSplit()

            val report = s.run()

            assertEquals(2, report.uploaded)
            assertEquals(listOf(s.work.hrefOf("old.ics")), s.putCalls().takeLast(1))
            val calls = s.server.calls.filter { it.startsWith("put:") || it.startsWith("delete") }
            assertTrue(calls.indexOfFirst { it.startsWith("put:") && it.endsWith("old.ics") } < calls.indexOfFirst { it.startsWith("delete") })
            assertFalse(s.work.has("new.ics"))
        }
    }

    @Test
    fun `7-6 the tombstone of the new series is not sent while the restored old series is rejected`() = runTest {
        withUploadSync { s ->
            s.undoOfSplit()
            s.server.failOn("put:${s.work.hrefOf("old.ics")}", RemoteFailure.Rejected(400))

            s.run()

            assertEquals(0, s.server.callCount("delete"))
            assertTrue(s.work.has("new.ics"), "the new series stays on the server")
            assertEquals(ObjectState.REJECTED, s.state("old.ics"))
        }
    }

    /** AP-15 M3: an import onto a deleted copy is one object and one PUT with the ETag, never a second object with the same UID. */
    @Test
    fun `an import onto a tombstone is uploaded as one PUT with If-Match and leaves one object`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("t.ics", event("t", "Original"))
            s.run()
            val id = s.localId("t.ics")
            s.store.deleteLocally(id, s.clock.now())
            val importer = de.lulurobb.nckalender.core.importing.ImportService(
                s.store,
                de.lulurobb.nckalender.ical.importing.IcsImportSplitter(de.lulurobb.nckalender.ical.zone.TimeZoneResolver(de.lulurobb.nckalender.ical.zone.WindowsZoneMapper.NONE)),
                de.lulurobb.nckalender.core.calendar.DefaultCalendarChooser(s.store),
                de.lulurobb.nckalender.core.reminder.NoOpReminderRefresher,
                {},
                s.clock,
            )

            val preview = importer.preview(event("t", "Imported"), "t.ics", s.calendarId())
            importer.commit(preview.sessionId, s.calendarId())
            val report = s.run()

            assertEquals(1, report.uploaded)
            assertEquals(listOf(s.work.hrefOf("t.ics")), s.putCalls())
            assertEquals(0, s.server.callCount("delete"))
            assertTrue(String(s.work.content(s.work.hrefOf("t.ics"))!!).contains("Imported"))
            assertEquals(ObjectState.CLEAN, s.state("t.ics"))
            assertEquals(1, s.store.database.calendarObjectQueries.objectsByUid("t").executeAsList().size)
        }
    }

    // ---- services (7.7) ----

    @Test
    fun `7-7 the conflict view shows both versions and a local delete or a server delete as null`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Original"))
            s.work.put("d.ics", event("d", "To delete"))
            s.run()
            val e = s.localId("e.ics")
            s.store.applyLocalEdit(e, event("e", "Mine"), ObjectDerived(), s.clock.now())
            s.work.put("e.ics", event("e", "Theirs"))
            val d = s.localId("d.ics")
            s.store.applyLocalEdit(d, event("d", "Edited locally"), ObjectDerived(), s.clock.now())
            s.work.remove("d.ics")
            s.run()

            val view = s.conflicts.view(e)!!
            assertEquals("Mine", view.mine!!.title)
            assertEquals("Theirs", view.server!!.title)
            assertTrue(view.mine!!.hasConflict)
            val deleted = s.conflicts.view(d)!!
            assertEquals("Edited locally", deleted.mine!!.title)
            assertNull(deleted.server)
            assertEquals(2, s.conflicts.conflicts().size)
            assertEquals(setOf("Mine", "Edited locally"), s.conflicts.conflicts().map { it.title }.toSet())
            assertNull(s.conflicts.view(s.localId("seed.ics")))
        }
    }

    @Test
    fun `7-7 keep mine after a changed server version overwrites the server with the new ETag`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Original"))
            s.run()
            val id = s.localId("e.ics")
            s.store.applyLocalEdit(id, event("e", "Mine"), ObjectDerived(), s.clock.now())
            s.work.put("e.ics", event("e", "Theirs"))
            s.run()
            assertEquals(ObjectState.CONFLICT, s.state("e.ics"))

            assertTrue(s.conflicts.resolve(id, ConflictChoice.KEEP_MINE))
            assertEquals(listOf(SyncTrigger.LOCAL_CHANGE), s.scheduler.requests)
            val report = s.run()

            assertEquals(1, report.uploaded)
            assertEquals(ObjectState.CLEAN, s.state("e.ics"))
            assertTrue(String(s.work.content(s.work.hrefOf("e.ics"))!!).contains("Mine"))
            assertNull(s.store.conflict(id))
            assertFalse(s.conflicts.resolve(id, ConflictChoice.KEEP_MINE), "solved meanwhile")
        }
    }

    @Test
    fun `7-7 take server version replaces the local text`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Original"))
            s.run()
            val id = s.localId("e.ics")
            s.store.applyLocalEdit(id, event("e", "Mine"), ObjectDerived(), s.clock.now())
            s.work.put("e.ics", event("e", "Theirs"))
            s.run()

            assertTrue(s.conflicts.resolve(id, ConflictChoice.TAKE_SERVER))

            assertEquals(ObjectState.CLEAN, s.state("e.ics"))
            assertTrue(s.store.objectContent(id)!!.contains("Theirs"))
            assertEquals(s.work.etagOf("e.ics"), s.local("e.ics")!!.etag)
            assertNull(s.store.queuedOp(id))
            assertEquals("Theirs", s.store.storedObject(id)!!.derived.summary)
        }
    }

    @Test
    fun `7-7 deleted on the server - keep mine recreates it, take server removes it`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("keep.ics", event("keep", "Keep"))
            s.work.put("drop.ics", event("drop", "Drop"))
            s.run()
            val keep = s.localId("keep.ics")
            val drop = s.localId("drop.ics")
            s.store.applyLocalEdit(keep, event("keep", "Keep mine"), ObjectDerived(), s.clock.now())
            s.store.applyLocalEdit(drop, event("drop", "Drop mine"), ObjectDerived(), s.clock.now())
            s.work.remove("keep.ics")
            s.work.remove("drop.ics")
            s.run()
            assertEquals(ConflictKind.DELETED_ON_SERVER, s.store.conflict(keep)!!.kind)

            assertTrue(s.conflicts.resolve(keep, ConflictChoice.KEEP_MINE))
            assertTrue(s.conflicts.resolve(drop, ConflictChoice.TAKE_SERVER))
            s.run()

            assertNull(s.local("drop.ics"))
            assertTrue(s.work.has("keep.ics"), "created again")
            assertTrue(String(s.work.content(s.work.hrefOf("keep.ics"))!!).contains("Keep mine"))
            assertEquals(ObjectState.CLEAN, s.state("keep.ics"))
        }
    }

    @Test
    fun `7-7 the rejected actions - retry and take the server version`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Server version"))
            s.run()
            val edited = s.localId("e.ics")
            s.store.applyLocalEdit(edited, event("e", "My edit"), ObjectDerived(), s.clock.now())
            val fresh = s.newLocal("fresh")
            s.server.failOn("put:${s.work.hrefOf("e.ics")}", RemoteFailure.Rejected(400))
            s.server.failOn("put:${s.work.hrefOf("fresh.ics")}", RemoteFailure.Rejected(413))
            s.run()
            val list = s.rejected.observeRejected().first()
            assertEquals(2, list.size)
            assertEquals(setOf(400, 413), list.map { it.status }.toSet())
            assertEquals(setOf(true, false), list.map { it.knownToServer }.toSet())

            // Take the server version: with an ETag the server text comes back, without one the object goes.
            assertTrue(s.rejected.takeServerVersion(edited))
            assertTrue(s.rejected.takeServerVersion(fresh))
            assertNull(s.store.storedObject(fresh))
            s.run()
            assertEquals(ObjectState.CLEAN, s.state("e.ics"))
            assertTrue(s.store.objectContent(edited)!!.contains("Server version"))

            // Retry of an object that is not rejected is false.
            assertFalse(s.rejected.retry(edited))
        }
    }

    @Test
    fun `7-7 retry moves the rejected object to the end with fresh attempts`() = runTest {
        withUploadSync { s ->
            s.ready()
            val a = s.newLocal("a")
            s.newLocal("b")
            s.server.failOn("put:${s.work.hrefOf("a.ics")}", RemoteFailure.Rejected(400))
            s.run()
            assertEquals(ObjectState.REJECTED, s.state("a.ics"))

            assertTrue(s.rejected.retry(a))

            assertEquals(ObjectState.PENDING, s.state("a.ics"))
            assertEquals(0L, s.attempts(a))
            assertEquals(listOf(SyncTrigger.LOCAL_CHANGE), s.scheduler.requests)
            val report = s.run()
            assertEquals(1, report.uploaded)
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
        }
    }

    @Test
    fun `a CLEAN object without ETag that is gone at the server is removed by the full comparison`() = runTest {
        withUploadSync { s ->
            s.ready()
            s.work.put("e.ics", event("e", "Server version"))
            s.run()
            val id = s.localId("e.ics")
            s.store.resetToServer(id)
            s.work.removeSilently("e.ics")
            s.work.put("x.ics", event("x", "Other"))
            s.work.purgeTokens()

            s.run()

            assertNull(s.local("e.ics"))
        }
    }

}
