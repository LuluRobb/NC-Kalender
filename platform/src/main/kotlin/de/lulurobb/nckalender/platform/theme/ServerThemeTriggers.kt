package de.lulurobb.nckalender.platform.theme

import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * The two moments at which the cached accent color of the server is refreshed (DA-01, DA-07, architektur 7.5 step "Themenfarbe",
 * 9.5). It lives in the wiring, not in the `SyncEngine`: the engine, `sync_state` and `SyncReport` know nothing about it.
 *
 * 1. **After a completed sync run** with SUCCESS or PARTIAL ([refreshesAfter]); a run that ends OFFLINE, AUTH_INVALID, FAILED or
 *    without an account does not ask. Every run of the coordinator counts (app start, manual, background work, after an edit).
 * 2. **When the account appears** ([accountReady] turns true): after setup or re-login, and once at each start of the process
 *    while the account exists, which also catches up a color that could not be read while the device was offline. The flow
 *    must turn true only when the registry entry of the slot exists too, because the cache is written there.
 *
 * Both run [refresh] one after the other (it is serialized by the service as well). A call that throws anything but
 * cancellation is ignored: the cached color stays and the next trigger asks again. A trigger is skipped while [allowed] is false
 * (the process is leaving the slot, the database is closed, a teardown is pending).
 *
 * @param reports the report of the last run of the sync coordinator (`SyncCoordinator.lastReport`); null before the first run.
 * @param accountReady true while the account row and the registry entry of the slot both exist.
 */
internal class ServerThemeTriggers(
    private val reports: Flow<SyncReport?>,
    private val accountReady: Flow<Boolean>,
    private val allowed: () -> Boolean,
    private val refresh: suspend () -> Unit,
) {
    private var job: Job? = null

    /** Starts watching in [scope]; a second call does nothing. */
    fun start(scope: CoroutineScope) {
        if (job != null) return
        job = scope.launch {
            launch {
                guarded {
                    reports.filterNotNull().filter { refreshesAfter(it) }.distinctUntilChanged { a, b -> a.id == b.id }.collect { attempt() }
                }
            }
            launch {
                guarded {
                    accountReady.distinctUntilChanged().filter { it }.collect { attempt() }
                }
            }
        }
    }

    private suspend fun attempt() {
        if (!allowed()) return
        try {
            refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The cached color stays; the next trigger asks again.
        }
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The database went away (logout or wipe): nothing left to watch in this process.
        }
    }

    companion object {
        /** True for a run that completed with SUCCESS or PARTIAL (architektur 7.5 step "Themenfarbe"). */
        fun refreshesAfter(report: SyncReport): Boolean = report.outcome == SyncOutcome.SUCCESS || report.outcome == SyncOutcome.PARTIAL
    }
}
