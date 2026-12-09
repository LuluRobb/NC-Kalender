package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.store.ConflictKind
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.dav.RemoteRights
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fixes from the review of AP-13a (M1 to M6, m1 to m18). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SyncReviewFixesTest {

    private fun SyncEnv.notices() = db.noticeQueries.selectOpenNotices().executeAsList()

    private fun SyncEnv.syncState() = db.syncStateQueries.selectSyncState().executeAsOneOrNull()

    // ---- M1 ----

    @Test
    fun `M1 an implausible list never changes rights and never gives up waiting changes`() = runTest {
        withUploadSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.run()
            val edited = s.localId("a.ics")
            s.store.applyLocalEdit(edited, event("a", "Mine"), ObjectDerived(), s.clock.now())
            val fresh = s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("new.ics"), "new", event("new", "New"), ObjectDerived(), s.clock.now())
            s.work.rights = RemoteRights.NONE
            s.server.listingServerError = true
            s.server.failOn("put", RemoteFailure.Unreachable, times = 5)

            s.run()

            assertTrue(s.row().can_modify && s.row().can_create && s.row().can_delete)
            assertEquals(ObjectState.PENDING, s.state("a.ics"))
            assertEquals(ObjectState.PENDING, s.state("new.ics"))
            assertEquals(emptyList(), s.notices())
            assertNotNull(s.store.storedObject(fresh))
        }
    }

    @Test
    fun `M1 a loss of rights on a plausible list is confirmed with a rights request before anything is dropped`() = runTest {
        withUploadSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.run()
            val edited = s.localId("a.ics")
            s.store.applyLocalEdit(edited, event("a", "Mine"), ObjectDerived(), s.clock.now())
            // The list says "read only" (missing privilege set), the rights request says the truth: all rights.
            s.work.listedRights = RemoteRights.NONE
            s.server.failOn("put", RemoteFailure.Unreachable, times = 1)

            s.run()

            assertEquals(1, s.server.callCount("calendarRights"))
            assertTrue(s.row().can_modify)
            assertEquals(ObjectState.PENDING, s.state("a.ics"))
            assertEquals(emptyList(), s.notices())
        }
    }

    @Test
    fun `M1 confirmed loss - new objects are rejected and kept, edits and tombstones go back to the server`() = runTest {
        withUploadSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.work.put("b.ics", event("b", "Beta"))
            s.run()
            val edited = s.localId("a.ics")
            s.store.applyLocalEdit(edited, event("a", "Mine"), ObjectDerived(), s.clock.now())
            s.store.deleteLocally(s.localId("b.ics"), s.clock.now())
            val fresh = s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("new.ics"), "new", event("new", "New"), ObjectDerived(), s.clock.now())
            s.work.rights = RemoteRights.NONE

            s.run()

            val notice = s.notices().single()
            assertEquals(NoticeKind.WRITE_REVOKED.name, notice.kind)
            assertEquals(3L, notice.count)
            assertEquals(ObjectState.REJECTED, s.state("new.ics"), "kept locally, visible in the sync details")
            assertNotNull(s.store.storedObject(fresh))
            assertEquals(ObjectState.CLEAN, s.state("a.ics"))
            assertTrue(s.store.objectContent(edited)!!.contains("Alpha"))
            assertFalse(s.local("b.ics")!!.deleted)
            assertFalse(s.row().can_modify)
        }
    }

    // ---- M2 ----

    @Test
    fun `M2 a cancelled caller of runUntilIdle does not lose the trigger`() = runTest {
        withSync { s ->
            val gate = CompletableDeferred<Unit>()
            var held = false
            s.server.onCall = { call ->
                if (call == "calendars" && !held) {
                    held = true
                    gate.await()
                }
            }
            val coordinator = s.coordinatorFor(backgroundScope)
            val caller = launch { coordinator.runUntilIdle(SyncTrigger.MANUAL) }
            runCurrent()
            assertEquals(1, s.server.callCount("calendars"))

            caller.cancel()
            runCurrent()
            gate.complete(Unit)
            runCurrent()

            assertEquals(2, s.server.callCount("calendars"), "the trigger was posted again and ran")
            assertNotNull(coordinator.lastReport.value)
        }
    }

    // ---- M3 ----

    @Test
    fun `M3 a cancelled run tells the reminder planning about what it wrote and keeps the state consistent`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            s.work.put("a.ics", event("a", "Alpha"))
            home.put("h.ics", event("h", "Home"))
            s.server.onCall = { call -> if (call == "syncCollection" && s.server.callCount("syncCollection") == 2) awaitCancellation() }
            val job = launch(Dispatchers.Unconfined) { s.run() }
            job.cancel()
            job.join()

            assertEquals(1, s.reminders.changedObjects.flatten().size, "what was written is reported even though the run was cancelled")
            assertNotNull(s.row().sync_token)
            assertNull(s.row(home).sync_token, "the interrupted calendar keeps its old state")
            assertNull(s.local("h.ics", home))
        }
    }

    @Test
    fun `M3 a run that ends after some calendars were applied reports them`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            s.work.put("a.ics", event("a", "Alpha"))
            home.put("h.ics", event("h", "Home"))
            s.server.failOn("syncCollection:${home.href}", RemoteFailure.AuthInvalid)
            s.auth.outcome = AuthRejectionOutcome.TRY_LATER

            val report = s.run()

            assertEquals(SyncOutcome.FAILED, report.outcome)
            assertEquals(1, s.reminders.changedObjects.flatten().size)
        }
    }

    // ---- M4 ----

    @Test
    fun `M4 a 500 on one calendar does not block the later ones, and the failed one is retried after 6 hours`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            val team = s.server.calendar("team")
            s.work.put("a.ics", event("a", "Alpha"))
            home.put("h.ics", event("h", "Home"))
            team.put("t.ics", event("t", "Team"))
            s.server.failOn("syncCollection:${home.href}", RemoteFailure.ServerError(500))

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(SyncProblem.SERVER_ERROR, report.problem)
            assertNotNull(s.local("a.ics"))
            assertNull(s.local("h.ics", home))
            assertNotNull(s.local("t.ics", team))

            // Within six hours a background run leaves the failed calendar alone.
            s.work.put("a2.ics", event("a2", "Alpha two"))
            s.clock.advance(Duration.ofHours(1))
            val before = s.server.callCount("syncCollection:${home.href}")
            val again = s.run()
            assertEquals(before, s.server.callCount("syncCollection:${home.href}"))
            assertEquals(SyncOutcome.PARTIAL, again.outcome)
            assertNotNull(s.local("a2.ics"))

            // A manual run tries it at once.
            s.run(SyncTrigger.MANUAL)
            assertNotNull(s.local("h.ics", home))
        }
    }

    @Test
    fun `M4 after six hours the failed calendar is tried again without a manual run`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            home.put("h.ics", event("h", "Home"))
            s.work.put("a.ics", event("a", "Alpha"))
            s.server.failOn("syncCollection:${home.href}", RemoteFailure.ServerError(502))
            s.run()
            s.clock.advance(Duration.ofHours(7))

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertNotNull(s.local("h.ics", home))
        }
    }

    @Test
    fun `M4 a 503 or 429 on a REPORT still ends the run`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            val team = s.server.calendar("team")
            s.work.put("a.ics", event("a", "Alpha"))
            home.put("h.ics", event("h", "Home"))
            team.put("t.ics", event("t", "Team"))
            s.server.failOn("syncCollection:${home.href}", RemoteFailure.ServerError(503))

            val report = s.run()

            assertEquals(SyncOutcome.FAILED, report.outcome)
            assertNull(s.local("t.ics", team))
        }
    }

    // ---- M5 ----

    @Test
    fun `M5 unreadable objects make the run partial and leave one notice per calendar`() = runTest {
        withSync { s ->
            s.work.put("good.ics", event("g", "Good"))
            s.work.put("bad1.ics", "not an iCalendar text")
            s.work.put("bad2.ics", "also not")

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(s.work.token, s.row().sync_token, "the token advances")
            val notice = s.notices().single()
            assertEquals(NoticeKind.OBJECT_REJECTED.name, notice.kind)
            assertEquals("Work", notice.calendar_name)
            assertNull(notice.event_title)
            assertEquals(2L, notice.count)

            // The same objects found again by a later full comparison do not repeat the notice.
            s.db.calendarQueries.updateCalendarForceFullSync(true, s.row().id)
            s.run()
            assertEquals(1, s.notices().size)
        }
    }

    @Test
    fun `M5 an object that fails permanently stops pinning the token after three runs`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.run()
            val token = s.row().sync_token
            s.work.put("a.ics", event("a", "Alpha two"))
            s.server.multigetFailed += s.work.hrefOf("a.ics")

            s.run()
            s.work.put("x1.ics", event("x1", "X1"))
            s.run()
            assertEquals(token, s.row().sync_token)
            s.work.put("x2.ics", event("x2", "X2"))
            val third = s.run()

            assertEquals(SyncOutcome.PARTIAL, third.outcome)
            assertEquals(s.work.token, s.row().sync_token, "after three runs the token moves on")
            assertEquals(1, s.notices().size)
        }
    }

    // ---- M6 ----

    @Test
    fun `M6 a server touch never undoes the delete of a rejected or conflicted tombstone`() = runTest {
        withSync { s ->
            s.work.put("r.ics", event("r", "Rejected tombstone"))
            s.work.put("c.ics", event("c", "Conflicted tombstone"))
            s.run()
            val r = s.localId("r.ics")
            val c = s.localId("c.ics")
            s.store.deleteLocally(r, s.clock.now())
            s.store.deleteLocally(c, s.clock.now())
            s.db.calendarObjectQueries.setObjectState("REJECTED", r.value)
            s.store.saveConflict(c, ConflictKind.MODIFIED_ON_SERVER, event("c", "Conflicted tombstone"), "\"x\"", s.clock.now())
            // A touch: the same content in other bytes (line ends), so only the ETag changes.
            s.work.put("r.ics", event("r", "Rejected tombstone").replace("\r\n", "\n"))
            s.work.put("c.ics", event("c", "Conflicted tombstone").replace("\r\n", "\n"))

            s.run()

            assertTrue(s.local("r.ics")!!.deleted)
            assertEquals(ObjectState.CONFLICT, s.state("r.ics"))
            assertEquals(QueueOp.DELETE, s.store.conflict(r)!!.localOp)
            assertTrue(s.local("c.ics")!!.deleted)
            assertEquals(ObjectState.CONFLICT, s.state("c.ics"))
        }
    }

    @Test
    fun `M6 a deletion on the server removes a rejected tombstone`() = runTest {
        withSync { s ->
            s.work.put("r.ics", event("r", "Rejected tombstone"))
            s.run()
            val r = s.localId("r.ics")
            s.store.deleteLocally(r, s.clock.now())
            s.db.calendarObjectQueries.setObjectState("REJECTED", r.value)
            s.work.remove("r.ics")

            s.run()

            assertNull(s.local("r.ics"))
        }
    }

    // ---- minor findings ----

    @Test
    fun `m1 a 404 on a listed calendar never removes it and is retried`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            home.put("h.ics", event("h", "Home"))
            s.run()
            s.server.failOn("syncCollection:${home.href}", RemoteFailure.NotFound, times = 2)
            home.put("h2.ics", event("h2", "Home two"))

            s.run()
            s.run(SyncTrigger.MANUAL)

            assertEquals(0L, s.row(home).missing_count)
            assertNotNull(s.db.calendarQueries.selectCalendarByHref(home.href).executeAsOneOrNull())
        }
    }

    @Test
    fun `m2 a download without an ETag takes the ETag of the listing`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.server.multigetWithoutEtag += s.work.hrefOf("a.ics")

            s.run()

            assertEquals(s.work.etagOf("a.ics"), s.local("a.ics")!!.etag)
        }
    }

    @Test
    fun `m4 runUntilIdle after stopAndBlock returns the stopped report, not an old one`() = runTest {
        withSync { s ->
            val coordinator = s.coordinatorFor(backgroundScope)
            val first = coordinator.runUntilIdle(SyncTrigger.MANUAL)
            assertEquals(SyncOutcome.SUCCESS, first.outcome)

            coordinator.stopAndBlock()
            val after = coordinator.runUntilIdle(SyncTrigger.MANUAL)

            assertEquals(SyncOutcome.FAILED, after.outcome)
        }
    }

    @Test
    fun `m6 an unexpected exception is a visible problem and not silent`() = runTest {
        withSync { s ->
            s.server.onCall = { error("boom") }

            val report = s.run()

            assertEquals(SyncOutcome.FAILED, report.outcome)
            assertNotNull(report.problem)
            assertNotNull(s.syncState()!!.problem)
        }
    }

    @Test
    fun `m7 an exception from the upload phase does not stop the download`() = runTest {
        val phase = UploadPhase { error("boom") }
        withSync(phase) { s ->
            s.work.put("a.ics", event("a", "Alpha"))

            val report = s.run()

            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(SyncProblem.PROTOCOL, report.problem)
            assertNotNull(s.local("a.ics"))
        }
    }

    @Test
    fun `m8 an offline run keeps the earlier problem and the earlier upload state`() = runTest {
        val phase = UploadPhase { UploadResult(problem = SyncProblem.STORAGE_FULL, lastUploadFailed = true) }
        withSync(phase) { s ->
            s.run()
            assertEquals("STORAGE_FULL", s.syncState()!!.problem)
            assertTrue(s.syncState()!!.last_upload_failed)

            s.connectivity.set(false)
            s.run()

            assertTrue(s.syncState()!!.offline)
            assertEquals("STORAGE_FULL", s.syncState()!!.problem)
            assertTrue(s.syncState()!!.last_upload_failed)
        }
    }

    @Test
    fun `m9 a 404 on the calendar home is a visible protocol problem, a refused principal is recorded`() = runTest {
        withSync { s ->
            s.server.failOn("calendars", RemoteFailure.NotFound)
            val report = s.run()
            assertEquals(SyncOutcome.FAILED, report.outcome)
            assertEquals(SyncProblem.PROTOCOL, report.problem)

            s.server.failOn("principal", RemoteFailure.Forbidden)
            s.clock.advance(Duration.ofDays(2))
            val second = s.run()
            assertEquals(SyncProblem.FORBIDDEN, second.problem)
            assertEquals(SyncOutcome.PARTIAL, second.outcome)
        }
    }

    @Test
    fun `m10 a conflict whose server version is unchanged is not fetched again by a full comparison`() = runTest {
        withUploadSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.run()
            val id = s.localId("a.ics")
            s.store.applyLocalEdit(id, event("a", "Mine"), ObjectDerived(), s.clock.now())
            s.work.put("a.ics", event("a", "Theirs"))
            s.run()
            assertEquals(ObjectState.CONFLICT, s.state("a.ics"))
            s.db.calendarQueries.updateCalendarForceFullSync(true, s.row().id)
            val before = s.server.multigetBatches.size

            s.run()

            assertEquals(before, s.server.multigetBatches.size)
        }
    }

    @Test
    fun `m11 a truncated sync-collection answer falls back to the full comparison`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.run()
            s.work.put("b.ics", event("b", "Beta"))
            s.server.failOn("syncCollection", RemoteFailure.Protocol("truncated"))

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertNotNull(s.local("b.ics"))
            assertEquals(1, s.server.callCount("objectEtags"))
        }
    }

    @Test
    fun `m12 an unsupported report is remembered for 7 days`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.server.failOn("syncCollection", RemoteFailure.Protocol("unsupported-report"))
            s.run()
            s.work.put("b.ics", event("b", "Beta"))
            s.clock.advance(Duration.ofHours(1))
            val calls = s.server.callCount("syncCollection")

            s.run()
            assertEquals(calls, s.server.callCount("syncCollection"))

            s.work.put("c.ics", event("c", "Gamma"))
            s.clock.advance(Duration.ofDays(8))
            s.run() // after the memory ran out one full comparison stores a token again
            s.work.put("d.ics", event("d", "Delta"))
            s.run()
            assertTrue(s.server.callCount("syncCollection") > calls)
        }
    }

    @Test
    fun `m14 a calendar is removed only 24 hours after it was first missing, and a mass disappearance is not trusted`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            home.put("h.ics", event("h", "Home"))
            s.work.put("a.ics", event("a", "Alpha"))
            s.run()
            s.server.hidden += home.href
            s.run()
            s.run()
            assertNotNull(s.db.calendarQueries.selectCalendarByHref(home.href).executeAsOneOrNull(), "two runs within a day are not enough")
            s.clock.advance(Duration.ofHours(25))
            s.run()
            assertNull(s.db.calendarQueries.selectCalendarByHref(home.href).executeAsOneOrNull())
        }
    }

    @Test
    fun `m14 more than half of the calendars vanishing in one list counts as an implausible list`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            val team = s.server.calendar("team")
            s.work.put("a.ics", event("a", "Alpha"))
            s.run()
            s.server.hidden += setOf(home.href, team.href)

            repeat(3) {
                s.clock.advance(Duration.ofHours(30))
                s.run()
            }

            assertEquals(0L, s.row(home).missing_count)
            assertEquals(0L, s.row(team).missing_count)
        }
    }

    @Test
    fun `m16 the overview starts with the real state and not with zeros`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.run()
            s.store.applyLocalEdit(s.localId("a.ics"), event("a", "Mine"), ObjectDerived(), s.clock.now())
            val coordinator = s.coordinatorFor(backgroundScope)

            val first = coordinator.overview.first()

            assertEquals(1, first.pendingCount)
        }
    }


    @Test
    fun `M5 a new app version forces one full comparison of every calendar`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.run()
            val versions = InMemorySyncVersionStore("1")
            val engine = SyncEngine(
                s.store, s.accounts, s.auth, { _, _, _ -> s.server }, s.occ.reader, s.reminders, s.connectivity, s.clock,
                UploadPhase.None, "2", versions,
            )
            s.server.calls.clear()

            engine.run(SyncRequest(SyncTrigger.PERIODIC))
            assertEquals(1, s.server.callCount("objectEtags"), "the first run with the new version compares fully")
            assertEquals("2", versions.lastSeen())

            s.server.calls.clear()
            engine.run(SyncRequest(SyncTrigger.PERIODIC))
            assertEquals(0, s.server.callCount("objectEtags"))
        }
    }

    @Test
    fun `m17 an already handled rejection reports a failed run to retry`() = runTest {
        withSync { s ->
            s.server.failOn("calendars", RemoteFailure.AuthInvalid)
            s.auth.outcome = AuthRejectionOutcome.ALREADY_HANDLED
            assertEquals(SyncOutcome.FAILED, s.run().outcome)
        }
    }

    @Test
    fun `m18 an own earlier upload found by a download is no conflict`() = runTest {
        withSync { s ->
            s.work.put("seed.ics", event("seed", "Seed"))
            s.run()
            val id = s.store.insertLocalObject(s.calendarId(), s.work.hrefOf("mine.ics"), "mine", event("mine", "Mine"), ObjectDerived(), s.clock.now())
            s.db.calendarObjectQueries.setObjectEverSent(id.value)
            // The upload reached the server, the answer was lost, and the object was changed there since.
            s.work.put("mine.ics", event("mine", "Changed elsewhere"))

            val report = s.run()

            assertEquals(0, report.newConflicts)
            assertEquals(ObjectState.PENDING, s.state("mine.ics"))
            assertEquals(s.work.etagOf("mine.ics"), s.local("mine.ics")!!.etag)
            assertEquals(QueueOp.PUT, s.store.queuedOp(id))
        }
    }

    @Test
    fun `a run cancelled between two batches is repeated without loss`() = runTest {
        withSync { s ->
            repeat(60) { s.work.put("n$it.ics", event("n$it", "N$it", "20260310")) }
            var batches = 0
            s.server.onCall = { call ->
                if (call == "multiget") {
                    batches++
                    if (batches == 2) awaitCancellation()
                }
            }
            val job = launch(start = CoroutineStart.UNDISPATCHED) { s.run() }
            runCurrent()
            job.cancel()
            runCurrent()
            s.server.onCall = {}
            assertEquals(50, s.objectCount())
            assertNull(s.row().sync_token)

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(10, report.downloaded)
            assertEquals(60, s.objectCount())
            assertEquals(s.work.token, s.row().sync_token)
        }
    }

}

private val seenOverview = java.util.WeakHashMap<SyncCoordinator, Array<SyncOverview?>>()

/** A coordinator for the test with a collector that remembers the latest overview. */
private fun SyncEnv.coordinatorFor(scope: kotlinx.coroutines.CoroutineScope): SyncCoordinator {
    val coordinator = SyncCoordinator(engine, store, connectivity, clock, scope)
    val holder = arrayOfNulls<SyncOverview>(1)
    seenOverview[coordinator] = holder
    scope.launch(Dispatchers.Unconfined) { coordinator.overview.collect { holder[0] = it } }
    return coordinator
}
