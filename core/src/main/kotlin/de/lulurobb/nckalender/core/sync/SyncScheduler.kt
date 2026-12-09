package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.SyncTrigger

/**
 * Port to the background work of the system (WorkManager in `:platform`, SY-05, SY-06). The scheduler only
 * starts a run; the run itself is `SyncCoordinator.runUntilIdle` (7.9).
 */
interface SyncScheduler {
    /** Asks for a run soon (one-time, expedited where the system allows it). */
    fun requestSoon(trigger: SyncTrigger)

    /** Sets the periodic run; [SyncInterval.MANUAL] removes it (SY-06). */
    fun setInterval(interval: SyncInterval)

    /** Cancels all periodic and one-time work (logout, KO-06). */
    fun cancelAll()
}

/** Schedules nothing. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpSyncScheduler : SyncScheduler {
    override fun requestSoon(trigger: SyncTrigger) = Unit

    override fun setInterval(interval: SyncInterval) = Unit

    override fun cancelAll() = Unit
}
