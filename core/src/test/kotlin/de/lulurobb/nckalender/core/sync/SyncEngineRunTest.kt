package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.test.runTest
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Preconditions, run level failures, the wrap-up and the seam for the upload (7.5 steps 1, 3 and 5, 7.8, KO-04, SY-07). */
class SyncEngineRunTest {

    private fun SyncEnv.syncState() = db.syncStateQueries.selectSyncState().executeAsOneOrNull()

    // ---- preconditions (step 1) ----

    @Test
    fun `7-5 without credentials but with an account the run ends as authentication invalid and asks nothing`() = runTest {
        withSync { s ->
            s.auth.credentials = null
            val report = s.run()
            assertEquals(SyncOutcome.AUTH_INVALID, report.outcome)
            assertEquals(emptyList(), s.server.calls.toList())
            assertNull(s.syncState())
        }
    }

    @Test
    fun `7-5 without an account the run ends as no account`() = runTest {
        withSync { s ->
            s.auth.credentials = null
            s.db.accountQueries.deleteAccount()
            val report = s.run()
            assertEquals(SyncOutcome.NO_ACCOUNT, report.outcome)
            assertEquals(emptyList(), s.server.calls.toList())
        }
    }

    @Test
    fun `KO-03 credentials that cannot be read right now change nothing`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.auth.unavailable = true

            val report = s.run()

            assertEquals(SyncOutcome.FAILED, report.outcome)
            assertNull(report.problem)
            assertEquals(emptyList(), s.server.calls.toList())
            assertNull(s.syncState())
            assertEquals(0L, s.occ.env.count("calendar"))
            assertEquals(0, s.auth.rejected.size)

            s.auth.unavailable = false
            assertEquals(SyncOutcome.SUCCESS, s.run().outcome)
        }
    }

    @Test
    fun `7-5 an account that is not active is not synced`() = runTest {
        withSync { s ->
            s.db.accountQueries.updateAccountState("AUTH_INVALID")
            assertEquals(SyncOutcome.AUTH_INVALID, s.run().outcome)
            assertEquals(emptyList(), s.server.calls.toList())
        }
    }

    // ---- offline (SY-07) ----

    @Test
    fun `SY-07 a device without network ends the run quietly as offline`() = runTest {
        withSync { s ->
            s.connectivity.set(false)

            val report = s.run()

            assertEquals(SyncOutcome.OFFLINE, report.outcome)
            assertNull(report.problem)
            assertEquals(emptyList(), s.server.calls.toList())
            val state = s.syncState()!!
            assertTrue(state.offline)
            assertNull(state.problem)
            assertNull(state.last_success_at)
        }
    }

    @Test
    fun `SY-07 an unreachable server is offline, not an error, and the next good run clears it`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            s.server.failOn("calendars", RemoteFailure.Unreachable)

            val report = s.run()

            assertEquals(SyncOutcome.OFFLINE, report.outcome)
            assertNull(report.problem)
            assertTrue(s.syncState()!!.offline)
            assertEquals(0, report.downloaded)

            val next = s.run()
            assertEquals(SyncOutcome.SUCCESS, next.outcome)
            assertFalse(s.syncState()!!.offline)
            assertNotNull(s.syncState()!!.last_success_at)
        }
    }

    @Test
    fun `7-8 an unreachable server in the middle ends the run and keeps what was applied`() = runTest {
        withSync { s ->
            val home = s.server.calendar("home")
            s.work.put("a.ics", event("a", "Alpha"))
            home.put("h.ics", event("h", "Home"))
            s.server.failOn("syncCollection:${home.href}", RemoteFailure.Unreachable)

            val report = s.run()

            assertEquals(SyncOutcome.OFFLINE, report.outcome)
            assertNotNull(s.local("a.ics"))
            assertNull(s.row(home).sync_token, "the calendar that failed keeps its old state")
            assertNull(s.local("h.ics", home))
            assertEquals(1, s.reminders.changedObjects.flatten().size, "what was applied is reported to the reminder planning")
        }
    }

    @Test
    fun `7-8 certificate, throttling and server errors end the run with their problem`() = runTest {
        withSync { s ->
            s.server.failOn("calendars", RemoteFailure.Certificate)
            assertEquals(SyncProblem.CERTIFICATE, s.run().problem)
            assertEquals("CERTIFICATE", s.syncState()!!.problem)
            assertNotNull(s.syncState()!!.problem_since)

            s.server.failOn("calendars", RemoteFailure.Throttled(30))
            val throttled = s.run()
            assertEquals(SyncOutcome.FAILED, throttled.outcome)
            assertEquals(SyncProblem.THROTTLED, throttled.problem)

            s.server.failOn("calendars", RemoteFailure.ServerError(503, null))
            assertEquals(SyncProblem.SERVER_ERROR, s.run().problem)

            s.server.failOn("calendars", RemoteFailure.Protocol("unreadable"))
            assertEquals(SyncProblem.PROTOCOL, s.run().problem)

            val ok = s.run()
            assertEquals(SyncOutcome.SUCCESS, ok.outcome)
            assertNull(s.syncState()!!.problem)
            assertNull(s.syncState()!!.problem_since)
        }
    }

    @Test
    fun `7-8 the start of a problem is kept while the same problem lasts`() = runTest {
        withSync { s ->
            s.server.failOn("calendars", RemoteFailure.Certificate, times = 2)
            s.run()
            val since = s.syncState()!!.problem_since
            s.clock.advance(Duration.ofHours(1))
            s.run()
            assertEquals(since, s.syncState()!!.problem_since)
        }
    }

    // ---- 401 (KO-04) ----

    @Test
    fun `KO-04 a 401 is reported to the account code with the credentials of the run`() = runTest {
        withSync { s ->
            s.server.failOn("calendars", RemoteFailure.AuthInvalid)

            val report = s.run()

            assertEquals(listOf(CREDENTIALS), s.auth.rejected)
            assertEquals(SyncOutcome.AUTH_INVALID, report.outcome)
            assertEquals(SyncProblem.AUTH_INVALID, report.problem)
            assertEquals("AUTH_INVALID", s.syncState()!!.problem)
            assertEquals(1, s.server.callCount("calendars"))
        }
    }

    @Test
    fun `KO-04 after a wipe the engine does not touch the database again`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            val home = s.server.calendar("home")
            home.put("h.ics", event("h", "Home"))
            s.run()
            s.db.syncStateQueries.recordSyncAttempt(1, false, false, null, null)
            s.reminders.changedObjects.clear()
            s.work.put("b.ics", event("b", "Beta"))
            home.put("h2.ics", event("h2", "Home two"))
            s.server.failOn("syncCollection:${home.href}", RemoteFailure.AuthInvalid)
            s.auth.outcome = AuthRejectionOutcome.WIPED
            val before = s.syncState()

            val report = s.run()

            assertEquals(SyncOutcome.NO_ACCOUNT, report.outcome)
            assertEquals(before, s.syncState(), "no attempt was written after the wipe")
            assertTrue(s.reminders.changedObjects.isEmpty())
            assertEquals(0, s.reminders.allChangedCount)
        }
    }

    @Test
    fun `KO-04 a handled or postponed rejection ends the run quietly`() = runTest {
        withSync { s ->
            s.server.failOn("calendars", RemoteFailure.AuthInvalid, times = 3)
            s.auth.outcome = AuthRejectionOutcome.ALREADY_HANDLED
            val handled = s.run()
            assertEquals(SyncOutcome.AUTH_INVALID, handled.outcome)
            assertNull(handled.problem)
            assertNull(s.syncState()?.last_attempt_at)

            s.auth.outcome = AuthRejectionOutcome.TRY_LATER
            val later = s.run()
            assertEquals(SyncOutcome.FAILED, later.outcome)
            assertNull(s.syncState()?.last_attempt_at)

            s.auth.outcome = AuthRejectionOutcome.WIPE_INCOMPLETE
            assertEquals(SyncOutcome.NO_ACCOUNT, s.run().outcome)
            assertNull(s.syncState()?.last_attempt_at)
        }
    }

    // ---- the seam for the upload (step 3) ----

    @Test
    fun `7-5 the upload step runs after the list and before the download, and its numbers go into the report`() = runTest {
        val order = mutableListOf<String>()
        lateinit var env: SyncEnv
        val phase = UploadPhase { context ->
            order += "upload"
            order += "calendars-known:" + env.db.calendarQueries.selectAllCalendars().executeAsList().size
            assertEquals(SyncTrigger.LOCAL_CHANGE, context.trigger)
            UploadResult(uploaded = 2, newConflicts = 1, newRejected = 1, problem = SyncProblem.STORAGE_FULL, lastUploadFailed = true)
        }
        withSync(phase) { s ->
            env = s
            s.work.put("a.ics", event("a", "Alpha"))
            s.server.onCall = { order += it }

            val report = s.run(SyncTrigger.LOCAL_CHANGE)

            assertTrue("calendars-known:1" in order)
            assertTrue(order.indexOf("calendars") < order.indexOf("upload"))
            assertTrue(order.indexOf("upload") < order.indexOf("syncCollection"))
            assertEquals(2, report.uploaded)
            assertEquals(1, report.downloaded)
            assertEquals(1, report.newConflicts)
            assertEquals(1, report.newRejected)
            assertEquals(SyncOutcome.PARTIAL, report.outcome)
            assertEquals(SyncProblem.STORAGE_FULL, report.problem)
            val state = s.syncState()!!
            assertTrue(state.last_upload_failed)
            assertEquals("STORAGE_FULL", state.problem)
            assertNotNull(state.last_success_at, "a partial run is not aborted")
            assertNotNull(s.local("a.ics"), "the download still runs")
        }
    }

    @Test
    fun `7-8 a run level failure of the upload ends the run before the download`() = runTest {
        val phase = UploadPhase { UploadResult(abort = RemoteFailure.Unreachable) }
        withSync(phase) { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            val report = s.run()
            assertEquals(SyncOutcome.OFFLINE, report.outcome)
            assertEquals(0, s.server.callCount("syncCollection"))
            assertNull(s.local("a.ics"))
        }
    }

    @Test
    fun `7-8 a 401 reported by the upload step is handled like any other`() = runTest {
        val phase = UploadPhase { UploadResult(abort = RemoteFailure.AuthInvalid) }
        withSync(phase) { s ->
            val report = s.run()
            assertEquals(SyncOutcome.AUTH_INVALID, report.outcome)
            assertEquals(listOf(CREDENTIALS), s.auth.rejected)
            assertEquals(0, s.server.callCount("syncCollection"))
        }
    }

    // ---- reports ----

    @Test
    fun `7-10 the report id grows by one per run and carries the trigger`() = runTest {
        withSync { s ->
            val first = s.run(SyncTrigger.APP_START)
            val second = s.run(SyncTrigger.PERIODIC)
            assertEquals(1L, first.id)
            assertEquals(2L, second.id)
            assertEquals(SyncTrigger.APP_START, first.trigger)
            assertEquals(s.clock.now(), second.finishedAt)
        }
    }
}
