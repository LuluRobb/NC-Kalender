package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.account.SyncControl
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.model.sync.SyncReport
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Runs the sync engine one run at a time and never loses a request (SY-05, SY-06, SY-09, 7.1, 7.9, 7.10).
 *
 * **How to trigger.** [request] posts a trigger and starts a runner in the background (a local change, the interval, the
 * network): it returns at once. [runUntilIdle] posts a trigger and waits until no request is left, then returns the report
 * of the last run (the manual "sync now" and the WorkManager worker). Both may be called from any thread at any time.
 *
 * **No lost wake-up (m10).** A trigger is stored in an atomic cell before a runner is started. A runner takes the mutex
 * and repeats `take the cell, run` until the cell is empty. A trigger that arrives during a run is therefore seen by that
 * very runner after the run ends, and all triggers of one run give exactly one more run. A trigger that arrives after the
 * runner's last look starts its own runner, which waits for the mutex. If several triggers are waiting, the most important
 * one is used for the run (manual before setup before start before local change before network before periodic).
 *
 * **How to observe.** [overview] (7.10) combines the stored sync state, queue and conflict counts and the account state
 * with whether a run is active; the device being offline counts as offline. [lastReport] holds the report of the last
 * finished run, its id grows by one per run.
 *
 * **Stopping.** [stopAndBlock] (logout, KO-06) cancels the active run, waits for it and refuses new runs until [unblock];
 * [block] and [unblock] are flags only (lock-free, never suspend), so a run that calls the account code cannot deadlock.
 *
 * @param scope the scope the runs live in; it must outlive the callers of [request].
 */
class SyncCoordinator(
    private val engine: SyncEngine,
    store: LocalStore,
    connectivity: ConnectivityMonitor,
    private val time: TimeSource,
    private val scope: CoroutineScope,
) : SyncControl {

    private val mutex = Mutex()
    private val pending = AtomicReference<SyncTrigger?>(null)
    private val blocked = AtomicBoolean(false)
    private val running = MutableStateFlow(false)
    private val report = MutableStateFlow<SyncReport?>(null)

    @Volatile
    private var current: Deferred<SyncReport>? = null

    /** The report of the last finished run, null before the first one. */
    val lastReport: StateFlow<SyncReport?> = report

    /** What the sync hint and the sync details show (SY-09, SY-10). */
    val overview: StateFlow<SyncOverview> =
        combine(store.observeSyncOverview(), running, connectivity.online) { stored, active, online ->
            stored.copy(running = active, offline = stored.offline || !online)
        }.stateIn(scope, SharingStarted.Eagerly, EMPTY_OVERVIEW)

    /** Posts [trigger] and starts a runner in the background. Returns at once; the result shows in [lastReport] and [overview]. */
    fun request(trigger: SyncTrigger) {
        if (blocked.get()) return
        post(trigger)
        scope.launch { drain() }
    }

    /**
     * Posts [trigger] and returns when no request is left: the report of the last run that was made, or [lastReport] if a
     * runner that was already active served the request. A blocked coordinator or a run stopped by [stopAndBlock] gives a
     * FAILED report without a problem.
     */
    suspend fun runUntilIdle(trigger: SyncTrigger): SyncReport {
        if (blocked.get()) return stopped(trigger)
        post(trigger)
        return drain() ?: report.value ?: stopped(trigger)
    }

    override suspend fun stopAndBlock() {
        blocked.set(true)
        pending.set(null)
        current?.let {
            it.cancel()
            it.join()
        }
        // The runner leaves its loop because of the flag; wait until it released the mutex.
        mutex.withLock { }
    }

    override fun block() {
        blocked.set(true)
    }

    override fun unblock() {
        blocked.set(false)
    }

    // ---- internals ----

    private fun post(trigger: SyncTrigger) {
        pending.updateAndGet { old -> if (old == null || rank(trigger) < rank(old)) trigger else old }
    }

    /** Runs while triggers are waiting. Returns the last report, null if no run was made or the last one was stopped. */
    private suspend fun drain(): SyncReport? =
        mutex.withLock {
            var last: SyncReport? = null
            while (!blocked.get()) {
                val trigger = pending.getAndSet(null) ?: break
                last = runOnce(trigger)
                if (last == null) break
            }
            last
        }

    private suspend fun runOnce(trigger: SyncTrigger): SyncReport? {
        running.value = true
        val deferred = scope.async { engine.run(SyncRequest(trigger)) }
        current = deferred
        try {
            val result = deferred.await()
            report.value = result
            return result
        } catch (e: CancellationException) {
            // Our own caller was cancelled: pass it on. Otherwise stopAndBlock cancelled the run.
            currentCoroutineContext().ensureActive()
            return null
        } finally {
            if (deferred.isActive) deferred.cancel()
            current = null
            running.value = false
        }
    }

    private fun stopped(trigger: SyncTrigger): SyncReport =
        SyncReport(
            id = report.value?.id ?: 0,
            trigger = trigger,
            finishedAt = time.now(),
            outcome = SyncOutcome.FAILED,
            problem = null,
            uploaded = 0,
            downloaded = 0,
            newConflicts = 0,
            newRejected = 0,
        )

    private fun rank(trigger: SyncTrigger): Int =
        when (trigger) {
            SyncTrigger.MANUAL -> 0
            SyncTrigger.SETUP -> 1
            SyncTrigger.APP_START -> 2
            SyncTrigger.LOCAL_CHANGE -> 3
            SyncTrigger.NETWORK -> 4
            SyncTrigger.PERIODIC -> 5
        }

    private companion object {
        val EMPTY_OVERVIEW = SyncOverview(
            running = false,
            offline = false,
            pendingCount = 0,
            conflictCount = 0,
            rejectedCount = 0,
            authInvalid = false,
            problem = null,
            lastSuccessAt = null,
            oldestPendingAt = null,
            lastUploadFailed = false,
        )
    }
}
