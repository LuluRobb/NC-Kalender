package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.core.occurrence.OccurrenceMaterializer
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.store.db.NcDatabase
import de.lulurobb.nckalender.store.db.SelectDue
import de.lulurobb.nckalender.store.fireKey
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * What one run of [ReminderService.deliverDueAndSchedule] did.
 *
 * @property delivered reminders that were shown (individually or in the summary) and recorded as fired.
 * @property failed reminders the notifier could not show; they stay due, and the alarm is set to retry within a minute.
 * @property notificationsBlocked the system does not allow notifications (ER-07): nothing was shown and nothing was
 * recorded, so the reminders of events that are still running appear once the permission is back.
 * @property nextAlarm the time the one system alarm was set to, null if it was cancelled.
 * @property summarized how many of [delivered] were only counted in the summary notification (more than
 * [ReminderService.MAX_INDIVIDUAL] were due at once).
 */
data class DeliveryReport(
    val delivered: Int,
    val failed: Int,
    val notificationsBlocked: Boolean,
    val nextAlarm: Instant?,
    val summarized: Int = 0,
)

/**
 * Delivers due reminders and keeps the one system alarm on the next trigger (ER-03, ER-05, ER-06, docs/architektur.md 8.3
 * to 8.5, 8.9). It is also the real [ReminderRefresher]: sync and event service tell it what changed.
 *
 * **One way for every trigger.** Every path that plans reminders ends in the same delivery: the alarm receiver
 * ([deliverDueAndSchedule]); the reschedule work after boot, time change, zone change and app update, and every app start
 * ([refreshAndSchedule]); the end of a sync run and every local edit ([objectsChanged]); showing and hiding a calendar
 * ([allChanged]). The delivery first shows what is due (so a reschedule never loses a missed reminder), then prunes, then
 * sets the alarm to the next trigger. **The wiring also calls [deliverDueAndSchedule] on every resume of the app and when the
 * permission for notifications changes** (the reminders that were held back then appear at once, 8.6).
 *
 * **When a reminder is delivered** (the query `selectDue` of the store, with these parameters):
 * 1. its trigger is not later than `now + 30 s` (an alarm that fires a moment early still delivers);
 * 2. it is not recorded in `fired_reminder` (key from `fireKey`, which includes the trigger time, so a moved event can
 *    remind again);
 * 3. it was known before it was due (`planned_at <= trigger`): a reminder that came into existence after its trigger
 *    time (event created too late, or moved so that the new trigger is past) is never shown (M3). For an object from the
 *    server `planned_at` is the time of the change elsewhere, see [ReminderPlanner];
 * 4. the occurrence has not ended yet, or the trigger is at most [lateGrace] old (30 minutes by default: the grace covers
 *    the delay of an alarm at the end of an event or at the start of an event without a duration);
 * 5. the calendar is not hidden and the object is not a tombstone (ER-06, KA-02);
 * 6. its trigger is not older than 13 days. The record of delivered reminders is kept until their trigger is 14 days old,
 *    so a reminder that old could be shown a second time after its record was pruned (long multi-day events).
 *
 * Reminders that were missed (device off, app killed) are delivered late while they are still due by these rules, with
 * no "late" marker (14.1 Nr. 9). Per reminder the notification is shown first and then recorded, so an interrupted run
 * can show one reminder twice but never loses one (8.4).
 *
 * **Flood rule.** A run shows at most [MAX_INDIVIDUAL] reminders individually (the ones with the latest triggers); if more are
 * due, one call of [ReminderNotifier.showSummary] counts the rest ("N weitere Erinnerungen"). All of them are recorded as
 * fired.
 *
 * **A failing notification is retried.** If the notifier fails for a reminder, the alarm is set to at most one minute from now
 * instead of the next trigger. The alarm is always set, also when the delivery throws.
 *
 * **Refresh cycle** ([refreshAndSchedule], [rebuildAfterZoneChange]). It delivers what is due with the rows as they are, then
 * lets the materializer catch up (window, zone), then asks the planner to repair every object whose persisted marker is
 * missing or behind the horizon, zone or planner version ([ReminderPlanner.repair]), then delivers again. Delivering first
 * keeps a reminder that was missed across a zone change; the planner keeps one that was delivered from repeating. A failing
 * step does not stop the following ones; the first error is thrown at the end, so a worker can retry.
 *
 * **Threading.** Methods block and use the database and the ports; call them from a background dispatcher (the receiver
 * runs them inside `goAsync()`). One lock serialises all of them, so the alarm receiver and a sync run cannot deliver the
 * same reminder twice and the system alarm always gets the newest answer of `nextTrigger`. The [ReminderRefresher] methods
 * must be called after the caller's transaction has committed (they can wait for that lock, and the lock holder writes to the
 * database); they swallow failures of the notifier and the alarm port (a failing notification must not break a sync run or an
 * edit), the next run retries.
 *
 * @param materializer owns the expansion window and the zone dependent occurrence rows; the refresh cycle asks it to
 * catch up before it re-plans.
 * @param permissions notifications that are not allowed block the delivery (see [DeliveryReport.notificationsBlocked]).
 * @param lateGrace see rule 4, default [DEFAULT_LATE_GRACE].
 */
class ReminderService(
    private val database: NcDatabase,
    private val time: TimeSource,
    private val planner: ReminderPlanner,
    private val materializer: OccurrenceMaterializer,
    private val notifier: ReminderNotifier,
    private val alarms: AlarmScheduler,
    private val permissions: PermissionReader = NoOpPermissionReader,
    private val lateGrace: Duration = DEFAULT_LATE_GRACE,
) : ReminderRefresher {

    private val lock = ReentrantLock()

    private val reminders get() = database.reminderQueries

    // ---- the entry points every trigger calls (8.4, 8.5) ----

    /**
     * Delivers what is due at [now], prunes and sets the system alarm to the next trigger (8.4 steps 1 to 3). Call it for an
     * alarm that fired (`ReminderAlarmReceiver`), on every resume, when the permission for notifications changes, and from
     * every path that changed something reminders depend on. A notifier failure for one reminder does not stop the others (see
     * [DeliveryReport.failed]); a failure of the alarm port is thrown after the delivery was done.
     */
    fun deliverDueAndSchedule(now: Instant = time.now()): DeliveryReport = lock.withLock { deliverLocked(now) }

    /**
     * For app start, boot, time change, zone change and app update (8.5, ER-05): the refresh cycle of the class description.
     * Everything that has to be re-planned is found from the persisted markers, so it does not matter who noticed the change
     * first or whether an earlier run was interrupted.
     */
    fun refreshAndSchedule(): DeliveryReport = lock.withLock { refreshCycle(refresh = true) }

    /**
     * After a caller ran `OccurrenceMaterializer.onTimeZoneChanged()` itself (ER-05): the refresh cycle without asking the
     * materializer again. The planner finds the objects in the old zone from its markers.
     */
    fun rebuildAfterZoneChange(): DeliveryReport = lock.withLock { refreshCycle(refresh = false) }

    // ---- ReminderRefresher (8.9) ----

    /**
     * The text or the state of [ids] changed (sync, edit, delete); the rows were written by the planner inside the write
     * transaction. Makes sure every object has current rows (repairs a missing listener), delivers and schedules. Call it only
     * after the transaction has committed.
     */
    override fun objectsChanged(ids: Collection<ObjectId>) {
        if (ids.isEmpty()) return
        lock.withLock {
            planner.ensurePlanned(ids)
            deliverQuietly()
        }
    }

    /**
     * A calendar was shown or hidden, calendars were removed, the zone or the window changed: the refresh cycle, quiet. Call it
     * only after the transaction has committed.
     */
    override fun allChanged() {
        lock.withLock {
            try {
                refreshCycle(refresh = true)
            } catch (_: Exception) {
                // The caller must not fail because a notification, the alarm or the refresh failed; the next run retries.
            }
        }
    }

    // ---- internals ----

    private fun refreshCycle(refresh: Boolean): DeliveryReport {
        var error: Exception? = null
        val first = try {
            deliverLocked(time.now())
        } catch (e: Exception) {
            error = e
            null
        }
        try {
            if (refresh) materializer.refresh()
        } catch (e: Exception) {
            error = error ?: e
        }
        try {
            planner.repair()
        } catch (e: Exception) {
            error = error ?: e
        }
        val second = try {
            deliverLocked(time.now())
        } catch (e: Exception) {
            error = error ?: e
            null
        }
        if (error != null) throw error
        val last = checkNotNull(second)
        return last.copy(delivered = last.delivered + (first?.delivered ?: 0), summarized = last.summarized + (first?.summarized ?: 0))
    }

    private fun deliverQuietly() {
        try {
            deliverLocked(time.now())
        } catch (_: Exception) {
            // The caller is a sync run or an edit that must not fail because a notification or the alarm failed; the next run retries.
        }
    }

    /** The counters of one delivery run; a class so that the `finally` block that sets the alarm can read what the run reached. */
    private class Tally {
        var delivered = 0
        var failed = 0
        var summarized = 0
        var blocked = false
        var next: Instant? = null
    }

    private fun deliverLocked(now: Instant): DeliveryReport {
        val tally = Tally()
        try {
            deliverRows(now, tally)
            housekeeping(now.toEpochMilli())
        } finally {
            val nowMillis = now.toEpochMilli()
            val following = reminders.nextTrigger(nowMillis).executeAsOneOrNull()?.let(Instant::ofEpochMilli)
            val retry = now.plus(RETRY_AFTER)
            tally.next = if (tally.failed > 0 && (following == null || following.isAfter(retry))) retry else following
            alarms.scheduleNext(tally.next)
        }
        return DeliveryReport(tally.delivered, tally.failed, tally.blocked, tally.next, tally.summarized)
    }

    private fun deliverRows(now: Instant, tally: Tally) {
        val nowMillis = now.toEpochMilli()
        tally.blocked = !permissions.read().notificationsAllowed
        if (tally.blocked) return
        val due = reminders.selectDue(nowMillis + EARLY_MILLIS, nowMillis, nowMillis - lateGrace.toMillis()).executeAsList()
            .filter { it.trigger_utc >= nowMillis - MAX_LATE_MILLIS }
        val shown = due.takeLast(MAX_INDIVIDUAL)
        val rest = due.dropLast(shown.size)
        if (rest.isNotEmpty()) {
            try {
                notifier.showSummary(rest.size)
                for (row in rest) recordFired(row, nowMillis)
                tally.delivered += rest.size
                tally.summarized = rest.size
            } catch (_: Exception) {
                tally.failed += rest.size
            }
        }
        for (row in shown) {
            val reminder = dueReminderOf(row) ?: continue
            try {
                notifier.show(reminder)
            } catch (_: Exception) {
                tally.failed++
                continue
            }
            recordFired(row, nowMillis)
            tally.delivered++
        }
    }

    private fun recordFired(row: SelectDue, nowMillis: Long) {
        reminders.insertFiredReminder(fireKey(row.uid, row.recurrence_key, row.alarm_key, row.trigger_utc), nowMillis)
    }

    /** Rows of occurrences that are long over, and delivered keys older than their reminder can be delivered (8.4 step 2). */
    private fun housekeeping(nowMillis: Long) {
        val plans = database.reminderPlanQueries
        plans.deleteFiredByTriggerBefore(nowMillis - FIRED_RETENTION_MILLIS)
        plans.deleteStaleReminders(nowMillis - STALE_MILLIS, nowMillis - STALE_MILLIS)
    }

    /**
     * The notification data of a due row. Title, location and times come from the occurrence row; without it (an inconsistent
     * state) from the object and from the times stored in the reminder row, so a reminder is never dropped for that.
     */
    private fun dueReminderOf(row: SelectDue): DueReminder? {
        val occurrence = database.occurrenceQueries.selectOccurrence(row.object_id, row.recurrence_key).executeAsOneOrNull()
        val title: String
        val location: String?
        val eventTime: EventTime
        if (occurrence != null) {
            title = occurrence.title.orEmpty()
            location = occurrence.location
            eventTime = if (occurrence.all_day) {
                EventTime.AllDay(LocalDate.ofEpochDay(occurrence.start_day), LocalDate.ofEpochDay(occurrence.end_day))
            } else {
                EventTime.Timed(Instant.ofEpochMilli(occurrence.start_utc), Instant.ofEpochMilli(occurrence.end_utc), occurrence.zone_id)
            }
        } else {
            val stored = database.calendarObjectQueries.selectObjectById(row.object_id).executeAsOneOrNull() ?: return null
            title = stored.summary.orEmpty()
            location = stored.location
            eventTime = EventTime.Timed(Instant.ofEpochMilli(row.occurrence_start_utc), Instant.ofEpochMilli(row.occurrence_end_utc), null)
        }
        return DueReminder(
            ref = OccurrenceRef(ObjectId(row.object_id), row.recurrence_key),
            uid = row.uid,
            alarmKey = row.alarm_key,
            triggerAt = Instant.ofEpochMilli(row.trigger_utc),
            title = title,
            location = location?.takeIf { it.isNotEmpty() },
            time = eventTime,
        )
    }

    companion object {
        /** Grace for a trigger of an occurrence that is over already (alarm at the end, event without duration), default 30 minutes. */
        val DEFAULT_LATE_GRACE: Duration = Duration.ofMinutes(30)

        /** One run shows at most this many reminders individually; the rest is counted in one summary. */
        const val MAX_INDIVIDUAL: Int = 10

        /** After a failed notification the alarm is set to at most this long from now. */
        private val RETRY_AFTER: Duration = Duration.ofMinutes(1)

        /** The caller of `selectDue` passes `now + 30 s` (8.2 step 6). */
        private const val EARLY_MILLIS = 30_000L

        /** Delivered keys are kept until the trigger they carry is this old (8.4 step 2). */
        private const val FIRED_RETENTION_MILLIS = 14L * 24 * 3_600_000

        /** A reminder older than this is not delivered late: a day less than the retention of the delivered keys. */
        private const val MAX_LATE_MILLIS = 13L * 24 * 3_600_000

        /** Rows whose occurrence and trigger are older than this are deleted; the planner never plans them again (it stops at one day). */
        private const val STALE_MILLIS = 2L * 24 * 3_600_000
    }
}
