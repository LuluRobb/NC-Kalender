package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.core.occurrence.ObjectContentSource
import de.lulurobb.nckalender.core.store.ObjectContentUnavailableException
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.ObjectWriteListener
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.ical.alarm.AlarmCodec
import de.lulurobb.nckalender.ical.alarm.AlarmInfo
import de.lulurobb.nckalender.ical.alarm.AlarmTrigger
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.store.db.NcDatabase
import de.lulurobb.nckalender.store.db.Reminder
import de.lulurobb.nckalender.store.fireKey
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.IdentityHashMap

/**
 * Turns the VALARMs of events into the rows of the table `reminder` (ER-01, ER-03, ER-05, ER-06, ER-10 to ER-12,
 * docs/architektur.md 8.2). Reminders come only from the VALARMs stored with the event, as the server delivers
 * them; there is no local-only reminder (ER-11, ER-12).
 *
 * **Wiring (binding).** The planner is always chained as the `ObjectWriteListener` of the `LocalStore`, after the occurrence
 * materializer: `LocalStore(listener = chainListeners(materializer, planner))`. It then plans inside the write transaction
 * of every object (new, edited, downloaded), so the rows are never older than the text and a killed sync run cannot leave
 * an object without rows. [ReminderService] repairs what is still missing (objects written before the planner existed, a
 * crash between two steps) from the persisted markers, see below.
 *
 * **Which rows.** For every VEVENT object that is not a tombstone, for every occurrence and every alarm of the effective
 * component (the master, or the override of the occurrence with its own alarms only: an override without VALARM has no
 * reminder, the master's alarms are not inherited) that can fire:
 *
 * - Only `ACTION:DISPLAY` and `ACTION:AUDIO` alarms with a readable trigger fire (6.9). EMAIL, Apple `ACTION:NONE` and
 *   unreadable alarms give no row (14.1 Nr. 11).
 * - The trigger time follows [AlarmCodec.triggerInstant]: relative to the start or end of the occurrence; days of the
 *   offset as calendar days in local time (all-day events in the device zone, timed events in the zone of the event),
 *   hours, minutes and seconds as exact time (m5, 6.9). All-day events count from 0:00 of the first day.
 * - `REPEAT` and `DURATION` give one row per firing, the keys are `key`, `key.1`, `key.2` and so on (m7).
 * - An absolute trigger fires once per component: for a series only for the first planned occurrence of the master.
 * - A firing that the alarm marks as dismissed on another device (`ACKNOWLEDGED`, RFC 9074) gets no row.
 * - Cancelled events and cancelled overrides give no row (6.4).
 * - A row is skipped if `max(occurrence end, trigger)` is not after yesterday (a positive offset from the END and an
 *   absolute alarm can lie long after the start).
 * - Recurring events are planned up to the **horizon**: `min(end of the expansion window, start of the month after the
 *   current month plus 24 months)`. A view that scrolls far ahead and widens the window does not make the planner plan
 *   years of rows. A single event whose end is more than a year past gets no rows and is not even parsed.
 * - Rows are built for hidden calendars too; the queries `nextTrigger` and `selectDue` filter them (ER-06, KA-02), so
 *   showing and hiding needs no rebuild, only a new scheduling.
 *
 * **`planned_at` (M3).** Rows are replaced by diff: only new rows and rows whose trigger or occurrence times changed are
 * written, the keys that no longer exist are removed. A row whose trigger stays keeps its `planned_at`. A new row, or a row whose
 * trigger moved, gets `planned_at` as follows, so that a reminder that came into existence after its trigger time is never
 * shown late:
 * - the object came from the server (state CLEAN): the latest of its `CREATED`, `DTSTAMP` and `LAST-MODIFIED`, at most now
 *   (the moment the change was made elsewhere, not the moment this phone learned of it: an event created elsewhere before its
 *   trigger still reminds while it runs). Without such a value, or for an absolute alarm of a series, now;
 * - the object was created or edited here: now.
 * A `planned_at` in the future (the clock was set back) is brought to now.
 *
 * **Zone changes.** A row whose trigger moved only because the device zone changed (the persisted zone of the object differs)
 * and whose old trigger was already delivered gets its new trigger recorded as delivered, so the reminder does not repeat
 * after a flight (8.5, ER-05).
 *
 * **Persisted state (`reminder_planned`).** Per object: planned up to when (recurring: the horizon, others: forever), in which
 * zone, by which [VERSION] of these rules. [repair] re-plans every object whose marker is missing or behind the current
 * horizon, zone or version, in batches of [BATCH] objects per transaction. Nothing depends on a result that only lived in
 * memory, so a crash anywhere is repaired by the next start.
 *
 * Methods block and open a transaction (they join an enclosing one); call them from a background dispatcher. Content
 * problems never throw: an object that cannot be read has no rows.
 *
 * @param resolver the resolver of [reader], used to read the alarms of overrides the same way as the reader does.
 * @param content where the raw text of an object comes from (`{ store.objectContent(it) }`).
 */
class ReminderPlanner(
    private val database: NcDatabase,
    private val time: TimeSource,
    private val reader: EventReader,
    private val resolver: TimeZoneResolver,
    private val content: ObjectContentSource,
) : ObjectWriteListener {

    private val reminders get() = database.reminderQueries
    private val plans get() = database.reminderPlanQueries
    private val objects get() = database.calendarObjectQueries

    /** Plans the reminders of [id] from the text [ics] that was just written, inside the write transaction (see the class description). */
    override fun objectWritten(id: ObjectId, ics: String) {
        database.transactionWithResult { rebuildOne(id, ics, context()) }
    }

    /** The end of the range recurring events are planned for now (see the class description). */
    fun horizon(): Instant = horizonOf(time.now(), time.zone())

    /**
     * Rebuilds the rows of [ids] from their stored text, [BATCH] objects per transaction. Unknown ids lose their rows. Returns
     * the number of objects that were looked at.
     */
    fun rebuild(ids: Collection<ObjectId>): Int = rebuildRaw(ids.map { it.value }.distinct())

    /** Rebuilds the rows of all event objects (repair, forced). Returns the number of objects. */
    fun rebuildAll(): Int = rebuildRaw(objects.selectEventObjectIds().executeAsList())

    /** Rebuilds the rows of the recurring event objects only. Returns the number of objects. */
    fun rebuildRecurring(): Int = rebuildRaw(objects.selectRecurringEventObjectIds().executeAsList())

    /** Rebuilds those of [ids] that have no current marker (never planned, other horizon, zone or version). */
    fun ensurePlanned(ids: Collection<ObjectId>): Int {
        val context = context()
        val behind = ids.distinct().filter { needsPlanning(it, context) }
        return if (behind.isEmpty()) 0 else rebuild(behind)
    }

    /**
     * The repair: re-plans every event object whose marker is missing or behind the current horizon, zone or version, in
     * batches (one transaction per batch, walking the object ids upwards so that an object that cannot be planned is not
     * asked for again in the same run). Cheap when nothing is behind. Returns the number of objects re-planned.
     */
    fun repair(): Int {
        val context = context()
        var after = 0L
        var total = 0
        while (true) {
            val ids = plans.selectObjectIdsToPlan(after, context.horizon.toEpochMilli(), context.zone.id, VERSION.toLong(), BATCH.toLong()).executeAsList()
            if (ids.isEmpty()) break
            rebuildRaw(ids)
            total += ids.size
            after = ids.last()
        }
        return total
    }

    private fun rebuildRaw(rawIds: List<Long>): Int {
        val context = context()
        for (chunk in rawIds.chunked(BATCH)) {
            database.transactionWithResult { for (id in chunk) rebuildOne(ObjectId(id), null, context) }
        }
        return rawIds.size
    }

    private fun needsPlanning(id: ObjectId, context: Context): Boolean {
        val row = objects.selectObjectById(id.value).executeAsOneOrNull() ?: return false
        if (row.deleted || row.component != ComponentType.VEVENT.name) return false
        val marker = plans.selectPlanned(id.value).executeAsOneOrNull() ?: return true
        return marker.planned_until < context.horizon.toEpochMilli() || marker.planned_zone != context.zone.id || marker.planner_version != VERSION.toLong()
    }

    // ---- one object ----

    /** What one planning run works with: the moment it runs, the device zone and the end of the range for series. */
    private class Context(val now: Instant, val zone: ZoneId, val horizon: Instant) {
        val nowMillis: Long get() = now.toEpochMilli()

        /** Rows whose occurrence and trigger lie before this are of no use (8.2 step 1). */
        val horizonStart: Instant get() = now.minus(Duration.ofDays(1))
    }

    private fun context(): Context {
        val now = time.now()
        val zone = time.zone()
        return Context(now, zone, horizonOf(now, zone))
    }

    private fun horizonOf(now: Instant, zone: ZoneId): Instant {
        val byMonth = LocalDate.ofInstant(now, zone).withDayOfMonth(1).plusMonths(AHEAD_MONTHS).atStartOfDay(zone).toInstant()
        val windowEnd = database.occurrenceQueries.selectExpansionWindow().executeAsOneOrNull()?.to_utc?.let(Instant::ofEpochMilli)
        return if (windowEnd != null && windowEnd.isBefore(byMonth)) windowEnd else byMonth
    }

    /** One planned reminder row (before it is written). */
    private class Planned(
        val recurrenceKey: String,
        val alarmKey: String,
        val triggerUtc: Long,
        val startUtc: Long,
        val endUtc: Long,
        val plannedAt: Long,
    )

    private class Plan(val rows: List<Planned>, val recurring: Boolean)

    private fun rebuildOne(id: ObjectId, text: String?, context: Context) {
        val row = objects.selectObjectById(id.value).executeAsOneOrNull()
        if (row == null) {
            reminders.deleteRemindersOfObject(id.value)
            return
        }
        // A tombstone keeps its rows (the queries hide it); they matter again if the delete is taken back.
        if (row.deleted) return
        if (row.component != ComponentType.VEVENT.name) {
            reminders.deleteRemindersOfObject(id.value)
            return
        }
        val raw = text ?: try {
            content.content(id)
        } catch (_: ObjectContentUnavailableException) {
            return // leave rows and marker as they are, like the occurrence materializer does
        }
        val lastEnd = row.last_end_utc
        val pastSingle = !row.is_recurring && lastEnd != null &&
            lastEnd < context.now.minus(Duration.ofDays(SKIP_PAST_SINGLE_DAYS)).toEpochMilli()
        val plan = if (raw == null || pastSingle) {
            Plan(emptyList(), recurring = false)
        } else {
            planOrEmpty(raw, context, fromServer = row.state == ObjectState.CLEAN.name)
        }
        val marker = plans.selectPlanned(id.value).executeAsOneOrNull()
        val zoneDriven = marker != null && marker.planned_zone != context.zone.id
        replaceRows(id, row.uid, plan.rows, zoneDriven, context)
        val until = if (plan.recurring) context.horizon.toEpochMilli() else Long.MAX_VALUE
        plans.upsertPlanned(id.value, until, context.zone.id, VERSION.toLong())
    }

    private fun replaceRows(id: ObjectId, uid: String, planned: List<Planned>, zoneDriven: Boolean, context: Context) {
        val existing = reminders.selectRemindersOfObject(id.value).executeAsList()
        if (existing.any { it.planned_at > context.nowMillis }) plans.clampPlannedAt(context.nowMillis, id.value)
        val old = HashMap<Pair<String, String>, Reminder>(existing.size * 2)
        for (r in existing) old[r.recurrence_key to r.alarm_key] = r
        val keep = HashSet<Pair<String, String>>()
        for (p in planned) {
            val key = p.recurrenceKey to p.alarmKey
            if (!keep.add(key)) continue
            val before = old[key]
            if (before != null && before.trigger_utc == p.triggerUtc && before.occurrence_start_utc == p.startUtc && before.occurrence_end_utc == p.endUtc) continue
            if (zoneDriven && before != null && before.trigger_utc != p.triggerUtc &&
                reminders.isReminderFired(fireKey(uid, p.recurrenceKey, p.alarmKey, before.trigger_utc)).executeAsOne() > 0
            ) {
                // Moved only because the zone changed and already delivered at its old time: do not repeat at the new one.
                reminders.insertFiredReminder(fireKey(uid, p.recurrenceKey, p.alarmKey, p.triggerUtc), context.nowMillis)
            }
            reminders.upsertReminder(id.value, p.recurrenceKey, p.alarmKey, p.triggerUtc, p.startUtc, p.endUtc, p.plannedAt)
        }
        for ((key, r) in old) {
            if (key !in keep) reminders.deleteReminder(id.value, r.recurrence_key, r.alarm_key)
        }
    }

    /** The rows of the text; empty if it cannot be read (never throws for content problems). */
    private fun planOrEmpty(raw: String, context: Context, fromServer: Boolean): Plan =
        try {
            plan(raw, context, fromServer)
        } catch (_: Exception) {
            Plan(emptyList(), recurring = false)
        }

    private fun plan(raw: String, context: Context, fromServer: Boolean): Plan {
        val zone = context.zone
        val parsed = reader.parse(IcsParser.parse(raw), zone) ?: return Plan(emptyList(), recurring = false)
        val recurring = RecurrenceCodec.isRecurring(parsed.master)
        if (reader.isCancelled(parsed.master)) return Plan(emptyList(), recurring)
        val horizonStart = context.horizonStart
        val lookBack = context.now.minus(Duration.ofDays(LOOK_BACK_DAYS))
        val range = if (recurring) TimeWindow(lookBack, maxOf(context.horizon, lookBack)) else WIDE
        val alarmsOf = IdentityHashMap<IcsComponent, List<AlarmInfo>>()
        val absoluteDone = IdentityHashMap<IcsComponent, MutableSet<String>>()
        val learnedOf = IdentityHashMap<IcsComponent, Long>()
        val rows = ArrayList<Planned>()
        for (spec in reader.occurrences(parsed, range, zone).occurrences) {
            if (reader.isCancelled(spec.source)) continue
            val start = startOf(spec.time, zone)
            val end = endOf(spec.time, zone)
            val alarms = alarmsOf.getOrPut(spec.source) {
                if (spec.source === parsed.master) {
                    parsed.alarms
                } else {
                    AlarmCodec.read(spec.source, spec.time is EventTime.AllDay, zone, resolver, parsed.document)
                }
            }
            for (alarm in alarms) {
                if (!alarm.firesReminder || alarm.trigger == null) continue
                val absolute = alarm.trigger is AlarmTrigger.Absolute
                for (repeat in 0..alarm.repeatCount) {
                    val key = alarm.keyForRepeat(repeat)
                    // An absolute trigger is one point in time: plan it once per component, not once per occurrence.
                    if (absolute && !absoluteDone.getOrPut(spec.source) { HashSet() }.add(key)) continue
                    val trigger = AlarmCodec.triggerInstant(alarm, spec.time, zone, repeat) ?: continue
                    if (!maxOf(end, trigger).isAfter(horizonStart)) continue
                    if (alarm.isAcknowledged(trigger)) continue
                    val plannedAt = if (!fromServer || (absolute && recurring)) {
                        context.nowMillis
                    } else {
                        learnedOf.getOrPut(spec.source) { learnedAt(spec.source, parsed.master, context.now) }
                    }
                    rows.add(Planned(spec.recurrenceKey, key, trigger.toEpochMilli(), start.toEpochMilli(), end.toEpochMilli(), plannedAt))
                    if (rows.size >= MAX_ROWS_PER_OBJECT) return Plan(rows, recurring)
                }
            }
        }
        return Plan(rows, recurring)
    }

    /** When the current form of [source] came into existence elsewhere: its latest stamp, at most [now]; [now] without a stamp. */
    private fun learnedAt(source: IcsComponent, master: IcsComponent, now: Instant): Long {
        val stamp = stampOf(source) ?: stampOf(master)
        return (if (stamp != null && stamp.isBefore(now)) stamp else now).toEpochMilli()
    }

    private fun stampOf(component: IcsComponent): Instant? =
        STAMPS.mapNotNull { name ->
            val value = component.property(name)?.value ?: return@mapNotNull null
            (IcsDateTime.parseOrNull(value) as? IcsDateTime.Utc)?.instant
        }.maxOrNull()

    private fun startOf(time: EventTime, zone: ZoneId): Instant =
        when (time) {
            is EventTime.AllDay -> time.start.atStartOfDay(zone).toInstant()
            is EventTime.Timed -> time.start
        }

    private fun endOf(time: EventTime, zone: ZoneId): Instant =
        when (time) {
            is EventTime.AllDay -> time.endInclusive.plusDays(1).atStartOfDay(zone).toInstant()
            is EventTime.Timed -> time.end
        }

    companion object {
        /** Version of the planning rules; raising it makes [repair] re-plan every object. */
        const val VERSION: Int = 1

        /** Objects per transaction in [rebuild] and [repair]. */
        const val BATCH: Int = 50

        /** Series are planned up to the start of the month after this many months from the current month. */
        private const val AHEAD_MONTHS = 25L

        /** Series are expanded from this many days back, for alarms that fire after the end of an occurrence. */
        private const val LOOK_BACK_DAYS = 7L

        /** A single event that ended longer ago than this gets no rows and is not parsed. */
        private const val SKIP_PAST_SINGLE_DAYS = 366L

        /** A hostile file (a minutely series with 99 repeats) cannot make one object flood the table. */
        private const val MAX_ROWS_PER_OBJECT = 20_000

        private val STAMPS = listOf("CREATED", "DTSTAMP", "LAST-MODIFIED")

        /** Practically unbounded range for events without a rule (year 1 to 9998). */
        private val WIDE: TimeWindow = TimeWindow(
            LocalDate.of(1, 1, 2).atStartOfDay(ZoneOffset.UTC).toInstant(),
            LocalDate.of(9998, 12, 30).atStartOfDay(ZoneOffset.UTC).toInstant(),
        )
    }
}

/**
 * One [ObjectWriteListener] that calls [first] and then [second], both inside the write transaction of the store. The final
 * wiring passes `chainListeners(materializer, planner)` to the `LocalStore`, so occurrences and reminder rows are
 * committed with the text (SY-03). A failing listener rolls the write back, the second one is not called then.
 */
fun chainListeners(first: ObjectWriteListener, second: ObjectWriteListener): ObjectWriteListener =
    ObjectWriteListener { id, ics ->
        first.objectWritten(id, ics)
        second.objectWritten(id, ics)
    }
