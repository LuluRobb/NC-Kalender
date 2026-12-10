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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
 * @param exclusiveWaitMillis how long [exclusive] waits for a running sync before it gives up (S2-3 review: about 10 s).
 */
class SyncCoordinator(
    private val engine: SyncEngine,
    private val store: LocalStore,
    private val connectivity: ConnectivityMonitor,
    private val time: TimeSource,
    private val scope: CoroutineScope,
    private val exclusiveWaitMillis: Long = EXCLUSIVE_WAIT_MILLIS,
) : SyncControl, SyncGate {

    private val mutex = Mutex()
    private val pending = AtomicReference<SyncTrigger?>(null)
    private val blocked = AtomicBoolean(false)
    private val running = MutableStateFlow(false)
    private val report = MutableStateFlow<SyncReport?>(null)

    @Volatile
    private var current: Deferred<SyncReport>? = null

    /** The block of [exclusive] that runs now, cancelled by [stopAndBlock]. */
    @Volatile
    private var exclusiveJob: kotlinx.coroutines.Job? = null

    /** The report of the last finished run, null before the first one. */
    val lastReport: StateFlow<SyncReport?> = report

    /**
     * What the sync hint and the sync details show (SY-09, SY-10). A cold flow: it starts with the real state (no placeholder
     * zeros) and ends quietly if the database goes away under it (a logout or a wipe closes it, m16).
     */
    val overview: Flow<SyncOverview> =
        combine(store.observeSyncOverview(), running, connectivity.online) { stored, active, online ->
            stored.copy(running = active, offline = stored.offline || !online)
        }.catch { }.distinctUntilChanged()

    /** Posts [trigger] and starts a runner in the background. Returns at once; the result shows in [lastReport] and [overview]. */
    fun request(trigger: SyncTrigger) {
        if (blocked.get()) return
        post(trigger)
        scope.launch { drain() }
    }

    /**
     * Posts [trigger] and returns when no request is left: the report of the last run that was made, or [lastReport] if a
     * runner that was already active served the request. A blocked coordinator or a run stopped by [stopAndBlock] gives a
     * FAILED report without a problem, never an older report (m4). If the caller is cancelled, the trigger is posted again
     * (M2).
     */
    suspend fun runUntilIdle(trigger: SyncTrigger): SyncReport {
        if (blocked.get()) return stopped(trigger)
        post(trigger)
        val drained = drain()
        return drained.report ?: if (drained.stopped) stopped(trigger) else report.value ?: stopped(trigger)
    }

    override suspend fun stopAndBlock() {
        blocked.set(true)
        pending.set(null)
        current?.let {
            it.cancel()
            it.join()
        }
        exclusiveJob?.cancel()
        // The runner leaves its loop because of the flag; wait until it released the mutex.
        mutex.withLock { }
    }

    override fun block() {
        blocked.set(true)
    }

    /**
     * KA-04, KA-05: runs [block] while no sync run is active and none can start (7.1, requests one after another). A run that
     * is active is waited for, at most `exclusiveWaitMillis` (then [SyncGateBusyException]); runs requested meanwhile start
     * after [block]. A blocked coordinator (logout) refuses with [SyncGateClosedException], and [stopAndBlock] cancels a
     * running [block], which then also ends with [SyncGateClosedException]. Must not be called from inside a run.
     */
    override suspend fun <T> exclusive(block: suspend () -> T): T {
        if (blocked.get()) throw SyncGateClosedException()
        var waited = 0L
        while (!mutex.tryLock()) {
            if (waited >= exclusiveWaitMillis) throw SyncGateBusyException()
            delay(EXCLUSIVE_POLL_MILLIS)
            waited += EXCLUSIVE_POLL_MILLIS
        }
        try {
            if (blocked.get()) throw SyncGateClosedException()
            return coroutineScope {
                val job = async { block() }
                exclusiveJob = job
                try {
                    job.await()
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    throw SyncGateClosedException()
                }
            }
        } finally {
            exclusiveJob = null
            mutex.unlock()
        }
    }

    override fun unblock() {
        blocked.set(false)
    }

    // ---- internals ----

    private class Drained(val report: SyncReport?, val stopped: Boolean)

    private fun post(trigger: SyncTrigger) {
        pending.updateAndGet { old -> if (old == null || rank(trigger) < rank(old)) trigger else old }
    }

    /**
     * Runs while triggers are waiting; [running] stays true for the whole loop, so the overview does not flicker between two
     * runs. A trigger that was taken but whose run was cancelled together with the caller is posted again, and a new runner
     * starts unless the coordinator is blocked.
     */
    private suspend fun drain(): Drained =
        mutex.withLock {
            running.value = true
            try {
                var last: SyncReport? = null
                var stopped = false
                while (true) {
                    if (blocked.get()) {
                        stopped = true
                        break
                    }
                    val trigger = pending.getAndSet(null) ?: break
                    val result = try {
                        runOnce(trigger)
                    } catch (e: CancellationException) {
                        post(trigger)
                        if (!blocked.get()) scope.launch { drain() }
                        throw e
                    }
                    if (result == null) {
                        stopped = true
                        break
                    }
                    last = result
                }
                Drained(last, stopped)
            } finally {
                running.value = false
            }
        }

    private suspend fun runOnce(trigger: SyncTrigger): SyncReport? {
        // Created lazily and published before it starts, so stopAndBlock either sees it or the flag check below catches it (m3).
        val deferred = scope.async(start = CoroutineStart.LAZY) { engine.run(SyncRequest(trigger)) }
        current = deferred
        try {
            if (blocked.get()) {
                deferred.cancel()
                return null
            }
            deferred.start()
            val result = deferred.await()
            report.value = result
            return result
        } catch (e: CancellationException) {
            // Our own caller was cancelled: pass it on. Otherwise stopAndBlock cancelled the run.
            currentCoroutineContext().ensureActive()
            return null
        } finally {
            // The run must be over before the mutex is released (m5).
            withContext(NonCancellable) { deferred.cancelAndJoin() }
            current = null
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

    private companion object {
        /** Longest wait of [exclusive] for a running sync (S2-3 review). */
        const val EXCLUSIVE_WAIT_MILLIS = 10_000L
        const val EXCLUSIVE_POLL_MILLIS = 100L
    }

    private fun rank(trigger: SyncTrigger): Int =
        when (trigger) {
            SyncTrigger.MANUAL -> 0
            SyncTrigger.SETUP -> 1
            SyncTrigger.APP_START -> 2
            SyncTrigger.LOCAL_CHANGE -> 3
            SyncTrigger.NETWORK -> 4
            SyncTrigger.PERIODIC -> 5
        }
}
