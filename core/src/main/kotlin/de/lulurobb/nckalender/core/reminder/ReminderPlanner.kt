package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.core.occurrence.ObjectContentSource
import de.lulurobb.nckalender.core.store.ObjectContentUnavailableException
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
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.store.db.NcDatabase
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
 * **Which rows.** For every VEVENT object that is not a tombstone, for every occurrence whose end lies after
 * `now - 1 day` (recurring events: and whose start lies before the end of the expansion window), for every alarm of the
 * effective component (the master, or the override of the occurrence with its own alarms only) that can fire:
 *
 * - Only `ACTION:DISPLAY` and `ACTION:AUDIO` alarms with a readable trigger fire (6.9). EMAIL, Apple `ACTION:NONE` and
 *   unreadable alarms give no row (14.1 Nr. 11).
 * - The trigger time follows [AlarmCodec.triggerInstant]: relative to the start or end of the occurrence; days of the
 *   offset as calendar days in local time (all-day events in the device zone, timed events in the zone of the event),
 *   hours, minutes and seconds as exact time (m5, 6.9). All-day events count from 0:00 of the first day.
 * - `REPEAT` and `DURATION` give one row per firing, the keys are `key`, `key.1`, `key.2` and so on (m7).
 * - An absolute trigger fires once per component: for a series only for the first occurrence of the master that is
 *   planned, not once per occurrence.
 * - A firing that the alarm marks as dismissed on another device (`ACKNOWLEDGED`, RFC 9074) gets no row.
 * - Cancelled events and cancelled overrides give no row (6.4).
 * - Rows are built for hidden calendars too; the queries `nextTrigger` and `selectDue` filter them (ER-06, KA-02), so
 *   showing and hiding needs no rebuild, only a new scheduling.
 *
 * **Replacing rows.** The rows of an object are replaced by upsert, then the keys that no longer exist are removed. A
 * row with the same key and the same trigger keeps its `planned_at`; a new row, or a row whose trigger moved, gets
 * `planned_at = now`. A reminder that comes into existence after its trigger time (event created in five minutes with
 * a reminder 15 minutes before, or moved so that the new trigger is past) therefore never counts as missed (8.2, M3).
 *
 * **Entry points.** [rebuild] for the objects a sync run or an edit changed (through [ReminderService.objectsChanged]),
 * [rebuildAll] after a zone change or the first window, [rebuildRecurring] after the window moved. As an
 * [ObjectWriteListener] the planner plans inside the write transaction of the object, so the rows can never be older than
 * the text; wire it after the occurrence materializer with [chainListeners] (optional, [ReminderService.objectsChanged]
 * rebuilds the same rows again, which changes nothing).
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
    private val objects get() = database.calendarObjectQueries

    /** Plans the reminders of [id] from the text [ics] that was just written, inside the write transaction (see the class description). */
    override fun objectWritten(id: ObjectId, ics: String) {
        database.transactionWithResult { rebuildOne(id, ics, context()) }
    }

    /**
     * Rebuilds the rows of [ids] from their stored text (8.2 step 4). Unknown ids lose their rows. Returns the number of
     * objects that were looked at.
     */
    fun rebuild(ids: Collection<ObjectId>): Int =
        database.transactionWithResult {
            val context = context()
            val distinct = ids.distinct()
            for (id in distinct) rebuildOne(id, null, context)
            distinct.size
        }

    /** Rebuilds the rows of all event objects (zone change, first window, repair, 8.5 step 1). Returns the number of objects. */
    fun rebuildAll(): Int = rebuildMany(objects.selectEventObjectIds().executeAsList())

    /** Rebuilds the rows of the recurring event objects only (the expansion window moved, 5.3 rule 1). Returns the number of objects. */
    fun rebuildRecurring(): Int = rebuildMany(objects.selectRecurringEventObjectIds().executeAsList())

    private fun rebuildMany(rawIds: List<Long>): Int =
        database.transactionWithResult {
            val context = context()
            for (id in rawIds) rebuildOne(ObjectId(id), null, context)
            rawIds.size
        }

    // ---- one object ----

    /** What one planning run works with: the moment it runs, the device zone and the end of what is expanded. */
    private class Context(val now: Instant, val zone: ZoneId, val windowEnd: Instant) {
        val nowMillis: Long get() = now.toEpochMilli()

        /** Occurrences that ended before this are of no use (8.2 step 1). */
        val horizonStart: Instant get() = now.minus(Duration.ofDays(1))
    }

    private fun context(): Context {
        val now = time.now()
        val zone = time.zone()
        val end = database.occurrenceQueries.selectExpansionWindow().executeAsOneOrNull()?.to_utc?.let(Instant::ofEpochMilli)
            ?: LocalDate.ofInstant(now, zone).withDayOfMonth(1).plusMonths(FALLBACK_AHEAD_MONTHS).atStartOfDay(zone).toInstant()
        return Context(now, zone, end)
    }

    /** One planned reminder row (before it is written). */
    private class Planned(val recurrenceKey: String, val alarmKey: String, val triggerUtc: Long, val startUtc: Long, val endUtc: Long)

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
            return // leave the rows as they are, like the occurrence materializer does
        }
        val planned = if (raw == null) emptyList() else planOrEmpty(raw, context)
        replaceRows(id, planned, context.nowMillis)
    }

    private fun replaceRows(id: ObjectId, planned: List<Planned>, plannedAt: Long) {
        val existing = reminders.selectRemindersOfObject(id.value).executeAsList()
        val keep = HashSet<Pair<String, String>>()
        for (p in planned) {
            reminders.upsertReminder(id.value, p.recurrenceKey, p.alarmKey, p.triggerUtc, p.startUtc, p.endUtc, plannedAt)
            keep.add(p.recurrenceKey to p.alarmKey)
        }
        for (old in existing) {
            if ((old.recurrence_key to old.alarm_key) !in keep) reminders.deleteReminder(id.value, old.recurrence_key, old.alarm_key)
        }
    }

    /** The rows of the text; empty if it cannot be read (never throws for content problems). */
    private fun planOrEmpty(raw: String, context: Context): List<Planned> =
        try {
            plan(raw, context)
        } catch (_: Exception) {
            emptyList()
        }

    private fun plan(raw: String, context: Context): List<Planned> {
        val zone = context.zone
        val parsed = reader.parse(IcsParser.parse(raw), zone) ?: return emptyList()
        if (reader.isCancelled(parsed.master)) return emptyList()
        val horizon = context.horizonStart
        val range = if (RecurrenceCodec.isRecurring(parsed.master)) {
            TimeWindow(horizon, maxOf(context.windowEnd, horizon))
        } else {
            WIDE
        }
        val alarmsOf = IdentityHashMap<IcsComponent, List<AlarmInfo>>()
        val absoluteDone = IdentityHashMap<IcsComponent, MutableSet<String>>()
        val rows = ArrayList<Planned>()
        for (spec in reader.occurrences(parsed, range, zone).occurrences) {
            if (reader.isCancelled(spec.source)) continue
            val start = startOf(spec.time, zone)
            val end = endOf(spec.time, zone)
            if (!end.isAfter(horizon)) continue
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
                    if (alarm.isAcknowledged(trigger)) continue
                    rows.add(Planned(spec.recurrenceKey, key, trigger.toEpochMilli(), start.toEpochMilli(), end.toEpochMilli()))
                    if (rows.size >= MAX_ROWS_PER_OBJECT) return rows
                }
            }
        }
        return rows
    }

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

    private companion object {
        /** Without an expansion window yet: plan this many months ahead (the same as the window the materializer creates). */
        const val FALLBACK_AHEAD_MONTHS = 25L

        /** A hostile file (a minutely series with 99 repeats) cannot make one object flood the table. */
        const val MAX_ROWS_PER_OBJECT = 20_000

        /** Practically unbounded range for events without a rule (year 1 to 9998). */
        val WIDE: TimeWindow = TimeWindow(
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
