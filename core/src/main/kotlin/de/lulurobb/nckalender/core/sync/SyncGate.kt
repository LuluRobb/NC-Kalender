package de.lulurobb.nckalender.core.sync

/**
 * Keeps server calls outside the sync engine apart from sync runs (7.1, KA-04, KA-05): a calendar that is created or
 * deleted while a run reads the calendar list could otherwise be brought back or counted missing by that run.
 * [SyncCoordinator] implements it with its run mutex.
 */
interface SyncGate {
    /** Runs [block] while no sync run is active. */
    suspend fun <T> exclusive(block: suspend () -> T): T
}

/** No gate: runs the block at once. For tests and the UI-only phase only. */
object NoSyncGate : SyncGate {
    override suspend fun <T> exclusive(block: suspend () -> T): T = block()
}
