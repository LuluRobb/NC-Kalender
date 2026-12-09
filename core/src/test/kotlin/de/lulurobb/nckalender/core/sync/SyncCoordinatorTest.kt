@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One run at a time, no lost wake-up, stopping, the overview (7.1, 7.9, 7.10, SY-05, SY-09, KO-06). */
class SyncCoordinatorTest {

    private class Holder {
        var value: SyncOverview? = null
    }

    private val seen = java.util.WeakHashMap<SyncCoordinator, Holder>()

    private fun SyncEnv.coordinator(scope: CoroutineScope): SyncCoordinator {
        val coordinator = SyncCoordinator(engine, store, connectivity, clock, scope)
        val holder = Holder()
        seen[coordinator] = holder
        scope.launch(Dispatchers.Unconfined) { coordinator.overview.collect { holder.value = it } }
        return coordinator
    }

    private fun SyncCoordinator.latest(): SyncOverview = seen.getValue(this).value!!

    /** Holds the first call of [name] until [gate] is completed. */
    private fun SyncEnv.holdFirst(name: String, gate: CompletableDeferred<Unit>) {
        var held = false
        server.onCall = { call ->
            if (call == name && !held) {
                held = true
                gate.await()
            }
        }
    }

    @Test
    fun `SY-05 runUntilIdle runs and returns the report, the last report and the overview follow`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            val coordinator = s.coordinator(backgroundScope)
            assertNull(coordinator.lastReport.value)

            val report = coordinator.runUntilIdle(SyncTrigger.MANUAL)

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(report, coordinator.lastReport.value)
            assertEquals(1, s.objectCount())
            runCurrent()
            val overview = coordinator.latest()
            assertFalse(overview.running)
            assertFalse(overview.offline)
            assertEquals(s.clock.now(), overview.lastSuccessAt)
        }
    }

    @Test
    fun `m10 a request during a run starts exactly one more run`() = runTest {
        withSync { s ->
            val gate = CompletableDeferred<Unit>()
            s.holdFirst("calendars", gate)
            val coordinator = s.coordinator(backgroundScope)

            coordinator.request(SyncTrigger.LOCAL_CHANGE)
            runCurrent()
            assertTrue(coordinator.latest().running)
            assertEquals(1, s.server.callCount("calendars"))

            // Three more requests while the first run is still active: they share one more run.
            coordinator.request(SyncTrigger.NETWORK)
            coordinator.request(SyncTrigger.PERIODIC)
            coordinator.request(SyncTrigger.LOCAL_CHANGE)
            runCurrent()
            assertEquals(1, s.server.callCount("calendars"), "no second run in parallel")

            gate.complete(Unit)
            runCurrent()

            assertEquals(2, s.server.callCount("calendars"))
            assertEquals(2L, coordinator.lastReport.value!!.id)
            assertFalse(coordinator.latest().running)

            // Nothing is left over: no third run.
            runCurrent()
            assertEquals(2, s.server.callCount("calendars"))
        }
    }

    @Test
    fun `m10 concurrent runUntilIdle calls share the runs and the waiting one gets the report of the last run`() = runTest {
        withSync { s ->
            val gate = CompletableDeferred<Unit>()
            s.holdFirst("calendars", gate)
            val coordinator = s.coordinator(backgroundScope)

            val first = async { coordinator.runUntilIdle(SyncTrigger.MANUAL) }
            runCurrent()
            val second = async { coordinator.runUntilIdle(SyncTrigger.PERIODIC) }
            runCurrent()
            gate.complete(Unit)
            runCurrent()

            assertEquals(2, s.server.callCount("calendars"))
            assertEquals(2L, first.await().id)
            assertEquals(2L, second.await().id)
        }
    }

    @Test
    fun `m10 a request that arrives after the last run starts a new one`() = runTest {
        withSync { s ->
            val coordinator = s.coordinator(backgroundScope)
            coordinator.request(SyncTrigger.LOCAL_CHANGE)
            runCurrent()
            coordinator.request(SyncTrigger.LOCAL_CHANGE)
            runCurrent()
            assertEquals(2, s.server.callCount("calendars"))
        }
    }

    @Test
    fun `SY-07 offline is visible in the overview and a manual run ends quietly`() = runTest {
        withSync { s ->
            s.connectivity.set(false)
            val coordinator = s.coordinator(backgroundScope)
            runCurrent()
            assertTrue(coordinator.latest().offline, "the device has no network")

            val report = coordinator.runUntilIdle(SyncTrigger.MANUAL)
            assertEquals(SyncOutcome.OFFLINE, report.outcome)
            assertEquals(emptyList(), s.server.calls.toList())

            s.connectivity.set(true)
            runCurrent()
            // The stored state of the last run still says offline until the next run succeeded.
            assertTrue(coordinator.latest().offline)
            coordinator.runUntilIdle(SyncTrigger.NETWORK)
            runCurrent()
            assertFalse(coordinator.latest().offline)
        }
    }

    @Test
    fun `KO-06 stopAndBlock cancels the active run, waits for it and refuses new runs until unblock`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            val started = CompletableDeferred<Unit>()
            var hang = true
            s.server.onCall = { call ->
                if (call == "calendars" && hang) {
                    started.complete(Unit)
                    awaitCancellation()
                }
            }
            val coordinator = s.coordinator(backgroundScope)
            val waiting = async { coordinator.runUntilIdle(SyncTrigger.MANUAL) }
            runCurrent()
            started.await()
            runCurrent()
            assertTrue(coordinator.latest().running)

            coordinator.stopAndBlock()
            runCurrent()

            assertFalse(coordinator.latest().running)
            assertEquals(SyncOutcome.FAILED, waiting.await().outcome)
            assertNull(coordinator.lastReport.value)
            assertEquals(0, s.db.calendarQueries.selectAllCalendars().executeAsList().size)

            // Blocked: requests start nothing.
            hang = false
            coordinator.request(SyncTrigger.LOCAL_CHANGE)
            runCurrent()
            assertEquals(SyncOutcome.FAILED, coordinator.runUntilIdle(SyncTrigger.MANUAL).outcome)
            assertEquals(1, s.server.callCount("calendars"))

            coordinator.unblock()
            val report = coordinator.runUntilIdle(SyncTrigger.MANUAL)
            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            assertEquals(1, s.objectCount())
        }
    }

    @Test
    fun `KO-06 block and unblock are plain flags that never wait`() = runTest {
        withSync { s ->
            val gate = CompletableDeferred<Unit>()
            s.holdFirst("calendars", gate)
            val coordinator = s.coordinator(backgroundScope)
            coordinator.request(SyncTrigger.MANUAL)
            runCurrent()
            assertTrue(coordinator.latest().running)

            // Called from inside a run by the account code: returns at once, the run is not touched.
            coordinator.block()
            gate.complete(Unit)
            runCurrent()
            assertNotNull(coordinator.lastReport.value)

            coordinator.request(SyncTrigger.MANUAL)
            runCurrent()
            assertEquals(1, s.server.callCount("calendars"), "blocked: no new run")
            coordinator.unblock()
            coordinator.request(SyncTrigger.MANUAL)
            runCurrent()
            assertEquals(2, s.server.callCount("calendars"))
        }
    }

    @Test
    fun `SY-09 the overview carries conflicts and waiting changes from the database`() = runTest {
        withSync { s ->
            s.work.put("a.ics", event("a", "Alpha"))
            val coordinator = s.coordinator(backgroundScope)
            coordinator.runUntilIdle(SyncTrigger.MANUAL)
            val id = s.localId("a.ics")
            s.store.applyLocalEdit(id, event("a", "Mine"), ObjectDerived(), s.clock.now())
            runCurrent()
            assertEquals(1, coordinator.latest().pendingCount)

            s.work.put("a.ics", event("a", "Theirs"))
            coordinator.runUntilIdle(SyncTrigger.MANUAL)
            runCurrent()

            assertEquals(1, coordinator.latest().conflictCount)
            assertEquals(1, coordinator.lastReport.value!!.newConflicts)
        }
    }

}
