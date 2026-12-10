package de.lulurobb.nckalender.platform.hooks

import de.lulurobb.nckalender.model.sync.SyncTrigger

/** Why the reminders are planned again (ER-05, 8.5). */
enum class RescheduleReason {
    /** The phone was restarted (all alarms are gone). */
    BOOT,

    /** The clock was changed. */
    TIME_SET,

    /** The time zone was changed (zone dependent occurrences and all reminder rows are recomputed, 5.3 rule 4). */
    TIMEZONE_CHANGED,

    /** The app was updated (all alarms are gone). */
    PACKAGE_REPLACED,

    /** The reminder alarm receiver could not finish its work in time and handed it over (8.4). */
    ALARM_HANDOFF,
}

/**
 * The narrow seam between the Android components of `:platform` (workers, receivers) and the services of `:core`
 * (7.9, 8.4, 8.5). The components only call these functions; `NcPlatform` binds them to the sync coordinator and the
 * reminder service in the wiring package (AP-21). Until then [NoOpPlatformHooks] stands in, which is tracked by
 * `NcPlatformStandInsTest`.
 *
 * All functions are called from a background coroutine, may take a while (sync) and must return normally when the work
 * is done; an exception ends the call (workers and receivers never show it, SE-02).
 */
interface PlatformHooks {
    /**
     * Runs a sync until it is idle (`SyncCoordinator.runUntilIdle(trigger)`, 7.9). Called by `SyncWorker` for the
     * periodic and the "soon" work. Must end quietly when the account is missing, invalid or the server is not
     * reachable: no worker repeats itself (7.9).
     */
    suspend fun runSync(trigger: SyncTrigger)

    /** The reminder alarm went off: `ReminderService.deliverDueAndSchedule(now)` (8.4). Called by `ReminderAlarmReceiver`. */
    suspend fun onReminderAlarm()

    /**
     * A system event invalidated the planning (8.5): recompute zone dependent data if needed, extend the window, then
     * `deliverDueAndSchedule(now)`. Called by `RescheduleWorker`.
     */
    suspend fun onReschedule(reason: RescheduleReason)
}

/**
 * Does nothing. Stands in until the wiring package binds the hooks to the core services; with it no reminder is
 * delivered and no background sync runs. For the time before the services exist only; the final wiring must not use it.
 */
object NoOpPlatformHooks : PlatformHooks {
    override suspend fun runSync(trigger: SyncTrigger) = Unit

    override suspend fun onReminderAlarm() = Unit

    override suspend fun onReschedule(reason: RescheduleReason) = Unit
}
