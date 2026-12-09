package de.lulurobb.nckalender.platform.hooks

import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The binding of [PlatformHooks] to the core services (7.9, 8.4, 8.5). `NcPlatform` passes the real functions; the
 * functions are parameters so the routing runs on the JVM.
 *
 * Workers and receivers may run in a process that was started just for them, before the app's own start-up finished. So
 * every hook first asks [available]: it is false while a logout or wipe is pending or after the database was closed, and
 * then the hook does nothing (the database must not be opened, B1). The blocking reminder functions run on [dispatcher].
 *
 * @param sync `SyncCoordinator.runUntilIdle(trigger)`.
 * @param deliver `ReminderService.deliverDueAndSchedule()` (8.4).
 * @param refresh `ReminderService.refreshAndSchedule()`: delivers what is due, lets the materializer and the planner catch
 *   up, delivers again, sets the alarm (8.5).
 * @param zoneChanged `OccurrenceMaterializer.onTimeZoneChanged()` followed by `ReminderService.rebuildAfterZoneChange()`
 *   (the order the reminder service documents for a zone change).
 */
internal class CorePlatformHooks(
    private val available: () -> Boolean,
    private val sync: suspend (SyncTrigger) -> Unit,
    private val deliver: () -> Unit,
    private val refresh: () -> Unit,
    private val zoneChanged: () -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : PlatformHooks {

    override suspend fun runSync(trigger: SyncTrigger) {
        if (!available()) return
        sync(trigger)
    }

    override suspend fun onReminderAlarm() {
        if (!available()) return
        withContext(dispatcher) { deliver() }
    }

    override suspend fun onReschedule(reason: RescheduleReason) {
        if (!available()) return
        withContext(dispatcher) {
            when (reason) {
                RescheduleReason.TIMEZONE_CHANGED -> zoneChanged()
                RescheduleReason.BOOT,
                RescheduleReason.TIME_SET,
                RescheduleReason.PACKAGE_REPLACED,
                RescheduleReason.ALARM_HANDOFF,
                -> refresh()
            }
        }
    }
}
