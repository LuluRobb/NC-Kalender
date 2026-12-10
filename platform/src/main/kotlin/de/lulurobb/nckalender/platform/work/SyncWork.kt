package de.lulurobb.nckalender.platform.work

import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.platform.hooks.RescheduleReason

/**
 * Names, policies and input keys of the background work (7.9, 8.5), in one place so the rules can be tested on the JVM.
 *
 * - `sync-periodic`: the periodic sync, one unique work. An interval change replaces the specification
 *   ([PERIODIC_POLICY] `UPDATE`); "manual only" removes the work (SY-06).
 * - `sync-now`: the one-time work for "sync soon" ([ONE_TIME_POLICY] `KEEP`: a second request while one is queued is
 *   dropped, the re-run flag of the coordinator carries it, 7.9).
 * - `reschedule`: the one-time work after a system event ([RESCHEDULE_POLICY] `APPEND_OR_REPLACE`: every event gets a
 *   run after the earlier one, so a zone change during a run is not lost).
 */
internal object SyncWork {
    const val PERIODIC_NAME = "sync-periodic"
    const val ONE_TIME_NAME = "sync-now"
    const val RESCHEDULE_NAME = "reschedule"

    /** Tag of all work of the app, used to cancel everything on logout. */
    const val TAG = "nck"

    const val KEY_TRIGGER = "trigger"
    const val KEY_REASON = "reason"

    val PERIODIC_POLICY = ExistingPeriodicWorkPolicy.UPDATE
    val ONE_TIME_POLICY = ExistingWorkPolicy.KEEP
    val RESCHEDULE_POLICY = ExistingWorkPolicy.APPEND_OR_REPLACE

    /** 15 minutes is the smallest period Android allows for periodic work (SY-06). */
    const val MIN_PERIOD_MINUTES = 15L

    /** What the periodic work looks like for an interval setting. */
    sealed interface PeriodicPlan {
        /** The unique periodic work is removed. */
        data object Cancel : PeriodicPlan

        /** The unique periodic work runs every [minutes]. */
        data class Every(val minutes: Long) : PeriodicPlan
    }

    fun periodicPlan(interval: SyncInterval): PeriodicPlan = when (interval) {
        SyncInterval.MIN_15 -> PeriodicPlan.Every(MIN_PERIOD_MINUTES)
        SyncInterval.HOUR_1 -> PeriodicPlan.Every(60)
        SyncInterval.MANUAL -> PeriodicPlan.Cancel
    }

    /** The trigger named in the input data of a sync work; the periodic one when missing or unknown. */
    fun triggerOf(name: String?): SyncTrigger = SyncTrigger.entries.firstOrNull { it.name == name } ?: SyncTrigger.PERIODIC

    /** The reason named in the input data of a reschedule work; [RescheduleReason.BOOT] (a full re-plan) when missing or unknown. */
    fun reasonOf(name: String?): RescheduleReason = RescheduleReason.entries.firstOrNull { it.name == name } ?: RescheduleReason.BOOT
}
