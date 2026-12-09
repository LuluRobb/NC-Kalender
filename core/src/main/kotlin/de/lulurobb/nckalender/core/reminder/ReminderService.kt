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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock

/**
 * What one run of [ReminderService.deliverDueAndSchedule] did.
 *
 * @property delivered reminders that were shown and recorded as fired.
 * @property failed reminders the notifier could not show; they stay due and are tried again at the next run.
 * @property notificationsBlocked the system does not allow notifications (ER-07): nothing was shown and nothing was
 * recorded, so the reminders of events that are still running appear once the permission is back.
 * @property nextAlarm the time the one system alarm was set to, null if it was cancelled.
 */
data class DeliveryReport(
    val delivered: Int,
    val failed: Int,
    val notificationsBlocked: Boolean,
    val nextAlarm: Instant?,
)

/**
 * Delivers due reminders and keeps the one system alarm on the next trigger (ER-03, ER-05, ER-06, docs/architektur.md 8.3
 * to 8.5, 8.9). It is also the real [ReminderRefresher]: sync and event service tell it what changed.
 *
 * **One way for every trigger.** Every path that plans reminders ends in [deliverDueAndSchedule]: the alarm receiver, the
 * reschedule work after boot, time change, zone change and app update ([refreshAndSchedule]), every app start
 * ([refreshAndSchedule]), the end of a sync run and every local edit ([objectsChanged]), showing and hiding a
 * calendar ([allChanged]). It first delivers what is due (so a reschedule never loses a missed reminder), then prunes the
 * delivered keys and then sets the alarm to the next trigger.
 *
 * **When a reminder is delivered** (the query `selectDue` of the store, with these parameters):
 * 1. its trigger is not later than `now + 30 s` (an alarm that fires a moment early still delivers);
 * 2. it is not recorded in `fired_reminder` (key from `fireKey`, which includes the trigger time, so a moved event can
 *    remind again);
 * 3. it was known before it was due (`planned_at <= trigger`): a reminder that came into existence after its trigger
 *    time (event created too late, or moved so that the new trigger is past) is never shown (M3);
 * 4. the occurrence has not ended yet, or the trigger is at most [lateGrace] old (the grace covers the delivery delay of an
 *    alarm at the end of an event, or at the start of an event without a duration);
 * 5. the calendar is not hidden and the object is not a tombstone (ER-06, KA-02);
 * 6. its trigger is not older than 13 days. The record of delivered reminders is kept for 14 days, so a reminder that
 *    old could be shown a second time after its record was pruned (long multi-day events).
 *
 * Reminders that were missed (device off, app killed) are delivered late while they are still due by these rules, with
 * no "late" marker (14.1 Nr. 9). Per reminder the notification is shown first and then recorded, so an interrupted run
 * can show one reminder twice but never loses one (8.4).
 *
 * **Threading.** Methods block and use the database and the ports; call them from a background dispatcher (the receiver
 * runs them inside `goAsync()`). One lock serialises the delivery, so the alarm receiver and a sync run cannot deliver the
 * same reminder twice and the system alarm always gets the newest answer of `nextTrigger`. The [ReminderRefresher] methods
 * may be called from inside a database transaction of the caller, so they never wait for that lock (a thread that holds
 * it may wait for the database while the caller waits for the lock): they rebuild the rows, then ask for a delivery, which
 * a running delivery repeats once it is done. They swallow failures of the notifier and the alarm port (a failing
 * notification must not break a sync run or an edit); the next run retries. [deliverDueAndSchedule] and
 * [refreshAndSchedule] let them pass to the caller, so a worker can retry.
 *
 * @param materializer owns the expansion window and the zone dependent occurrence rows; [refreshAndSchedule] asks it to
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

    /** Set when a refresher call wanted a delivery while another one was running; the running one repeats then. */
    private val rerun = AtomicBoolean(false)

    private val reminders get() = database.reminderQueries

    // ---- the one function every trigger calls (8.4) ----

    /**
     * Delivers what is due at [now], prunes `fired_reminder` and sets the system alarm to the next trigger (8.4 steps 1
     * to 3). Call it for an alarm that fired (`ReminderAlarmReceiver`), and from every path that changed something
     * reminders depend on. A notifier failure for one reminder does not stop the others (see [DeliveryReport.failed]);
     * a failure of the alarm port is thrown after the delivery was done.
     */
    fun deliverDueAndSchedule(now: Instant = time.now()): DeliveryReport = exclusive { deliverLocked(now) }

    /**
     * For app start, boot, time change, zone change and app update (8.5, ER-05): lets the materializer catch up (create the
     * window, follow a changed device zone, move the end of the window), re-plans the reminder rows as far as that
     * changed something, then delivers and schedules as [deliverDueAndSchedule] does.
     *
     * Zone changes must come through here: it compares the device zone with the zone of the expansion window. Code that
     * calls `OccurrenceMaterializer.onTimeZoneChanged()` or `refresh()` itself has to pass its result to
     * [rebuildAfterZoneChange] or call this function afterwards, or the reminder rows keep the old zone.
     */
    fun refreshAndSchedule(): DeliveryReport =
        exclusive {
            refreshLocked()
            deliverLocked(time.now())
        }

    /** After a caller ran `OccurrenceMaterializer.onTimeZoneChanged()` itself (ER-05): re-plans all rows, delivers, schedules. */
    fun rebuildAfterZoneChange(): DeliveryReport =
        exclusive {
            planner.rebuildAll()
            deliverLocked(time.now())
        }

    // ---- ReminderRefresher (8.9) ----

    /** The text or the state of [ids] changed (sync, edit, delete): rebuilds their rows, then delivers and schedules. */
    override fun objectsChanged(ids: Collection<ObjectId>) {
        if (ids.isEmpty()) return
        planner.rebuild(ids)
        deliverSoon()
    }

    /** A calendar was shown or hidden, calendars were removed, the zone or the window changed: catches up, delivers, schedules. */
    override fun allChanged() {
        refreshLocked()
        deliverSoon()
    }

    // ---- internals ----

    private fun refreshLocked() {
        val result = materializer.refresh()
        when {
            result.windowCreated || result.zoneChanged -> planner.rebuildAll()
            result.extended -> planner.rebuildRecurring()
        }
    }

    /** Runs [block] under the lock; a delivery that was asked for meanwhile by a refresher call is done afterwards. */
    private fun <T> exclusive(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
            if (rerun.get()) deliverSoon()
        }
    }

    /**
     * The delivery of the refresher calls: never waits for the lock. If another thread delivers right now, [rerun] makes
     * that thread repeat the delivery after it is done, so the new rows are seen either way.
     */
    private fun deliverSoon() {
        rerun.set(true)
        while (rerun.get()) {
            if (!lock.tryLock()) return
            try {
                rerun.set(false)
                deliverQuietly()
            } finally {
                lock.unlock()
            }
        }
    }

    private fun deliverQuietly() {
        try {
            deliverLocked(time.now())
        } catch (_: Exception) {
            // The caller is a sync run or an edit that must not fail because a notification or the alarm failed; the next run retries.
        }
    }

    private fun deliverLocked(now: Instant): DeliveryReport {
        val nowMillis = now.toEpochMilli()
        var delivered = 0
        var failed = 0
        val blocked = !permissions.read().notificationsAllowed
        if (!blocked) {
            val due = reminders.selectDue(nowMillis + EARLY_MILLIS, nowMillis, nowMillis - lateGrace.toMillis()).executeAsList()
            for (row in due) {
                if (row.trigger_utc < nowMillis - MAX_LATE_MILLIS) continue
                val reminder = dueReminderOf(row) ?: continue
                try {
                    notifier.show(reminder)
                } catch (_: Exception) {
                    failed++
                    continue
                }
                reminders.insertFiredReminder(fireKey(row.uid, row.recurrence_key, row.alarm_key, row.trigger_utc), nowMillis)
                delivered++
            }
        }
        reminders.deleteFiredRemindersBefore(nowMillis - FIRED_RETENTION_MILLIS)
        val next = reminders.nextTrigger(nowMillis).executeAsOneOrNull()?.let(Instant::ofEpochMilli)
        alarms.scheduleNext(next)
        return DeliveryReport(delivered, failed, blocked, next)
    }

    /** The notification data of a due row; null if the occurrence row is missing (inconsistent state, nothing to show). */
    private fun dueReminderOf(row: SelectDue): DueReminder? {
        val occurrence = database.occurrenceQueries.selectOccurrence(row.object_id, row.recurrence_key).executeAsOneOrNull() ?: return null
        val eventTime = if (occurrence.all_day) {
            EventTime.AllDay(LocalDate.ofEpochDay(occurrence.start_day), LocalDate.ofEpochDay(occurrence.end_day))
        } else {
            EventTime.Timed(Instant.ofEpochMilli(occurrence.start_utc), Instant.ofEpochMilli(occurrence.end_utc), occurrence.zone_id)
        }
        return DueReminder(
            ref = OccurrenceRef(ObjectId(row.object_id), row.recurrence_key),
            uid = row.uid,
            alarmKey = row.alarm_key,
            triggerAt = Instant.ofEpochMilli(row.trigger_utc),
            title = occurrence.title.orEmpty(),
            location = occurrence.location?.takeIf { it.isNotEmpty() },
            time = eventTime,
        )
    }

    companion object {
        /** Grace for a trigger of an occurrence that is over already (alarm at the end, event without duration), default 10 minutes. */
        val DEFAULT_LATE_GRACE: Duration = Duration.ofMinutes(10)

        /** The caller of `selectDue` passes `now + 30 s` (8.2 step 6). */
        private const val EARLY_MILLIS = 30_000L

        /** Delivered keys are kept this long (8.4 step 2). */
        private const val FIRED_RETENTION_MILLIS = 14L * 24 * 3_600_000

        /** A reminder older than this is not delivered late: a day less than the retention of the delivered keys. */
        private const val MAX_LATE_MILLIS = 13L * 24 * 3_600_000
    }
}
