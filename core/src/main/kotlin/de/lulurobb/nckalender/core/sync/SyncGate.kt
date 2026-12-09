package de.lulurobb.nckalender.core.sync

/**
 * Keeps server calls outside the sync engine apart from sync runs (7.1, KA-04, KA-05): a calendar that is created or
 * deleted while a run reads the calendar list could otherwise be brought back or counted missing by that run.
 * [SyncCoordinator] implements it with its run mutex.
 */
interface SyncGate {
    /**
     * Runs [block] while no sync run is active.
     *
     * @throws SyncGateBusyException when a run did not end within the waiting time of the implementation.
     * @throws SyncGateClosedException when syncing is blocked (logout) or the block was stopped by a logout.
     */
    suspend fun <T> exclusive(block: suspend () -> T): T
}

/** A running sync did not end in time; the action did not start ("Sync läuft gerade", S2-3 review). No stack trace. */
class SyncGateBusyException : RuntimeException(null, null, false, false)

/** Syncing is blocked or was stopped (logout, KO-06); the action did not run or was cancelled. No stack trace. */
class SyncGateClosedException : RuntimeException(null, null, false, false)

/** No gate: runs the block at once. For tests and the UI-only phase only. */
object NoSyncGate : SyncGate {
    override suspend fun <T> exclusive(block: suspend () -> T): T = block()
}
