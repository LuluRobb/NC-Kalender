package de.lulurobb.nckalender.platform.sync

import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.SyncControl
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.SyncTrigger

/**
 * The sync coordinator, the account service and the account teardown refer to each other (the coordinator runs the engine,
 * the engine calls the account service, the teardown stops the coordinator). The wiring breaks the cycle with this proxy:
 * it asks [target] only when a method is called, never while the objects are built. While the coordinator does not exist
 * yet ([initialised] false) every method does nothing: no run can exist, and asking would open the database, which must not
 * happen while a teardown is pending. A coordinator that is created later starts unblocked.
 */
internal class LazySyncControl(
    private val initialised: () -> Boolean,
    private val target: () -> SyncControl,
) : SyncControl {
    override suspend fun stopAndBlock() {
        if (initialised()) target().stopAndBlock()
    }

    override fun block() {
        if (initialised()) target().block()
    }

    override fun unblock() {
        if (initialised()) target().unblock()
    }
}

/**
 * The [SyncScheduler] the core services use (7.9): "sync soon" sets the re-run flag of the coordinator at once ([requestRun] is `SyncCoordinator.request`) (so a run in
 * the app starts immediately, also in the foreground) and queues the expedited one-time work of [delegate], so the run is
 * finished even if the app is left right away. Interval and cancel go to [delegate] only. The worker calls the coordinator
 * as well, so a request can cause one more quiet run when the first has finished already; that is the price of never
 * losing a request (m10).
 */
internal class CoordinatedSyncScheduler(
    private val delegate: SyncScheduler,
    private val requestRun: (SyncTrigger) -> Unit,
) : SyncScheduler {
    override fun requestSoon(trigger: SyncTrigger) {
        requestRun(trigger)
        delegate.requestSoon(trigger)
    }

    override fun setInterval(interval: SyncInterval) = delegate.setInterval(interval)

    override fun cancelAll() = delegate.cancelAll()
}

/**
 * Wraps the account service for the sync engine: after a remote wipe found by a run ([AuthRejectionOutcome.WIPED] or
 * [AuthRejectionOutcome.WIPE_INCOMPLETE]) the database is closed and the process must be restarted (B1). [onWiped] is called
 * once the outcome is known; the wiring restarts the process a moment later so the run can unwind.
 */
internal class RestartingAuthHandler(
    private val inner: AuthRejectionHandler,
    private val onWiped: () -> Unit,
) : AuthRejectionHandler {
    override suspend fun authenticationRejected(rejected: Credentials): AuthRejectionOutcome {
        val outcome = inner.authenticationRejected(rejected)
        if (outcome == AuthRejectionOutcome.WIPED || outcome == AuthRejectionOutcome.WIPE_INCOMPLETE) onWiped()
        return outcome
    }

    override suspend fun credentialsForRun(): Credentials? = inner.credentialsForRun()
}
