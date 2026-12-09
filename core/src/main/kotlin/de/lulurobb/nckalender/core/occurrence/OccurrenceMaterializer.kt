package de.lulurobb.nckalender.core.occurrence

import de.lulurobb.nckalender.core.store.ObjectContentUnavailableException
import de.lulurobb.nckalender.core.store.ObjectWriteListener
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.event.ParsedEvent
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.recur.OccurrenceSpec
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.store.db.Expansion_window
import de.lulurobb.nckalender.store.db.NcDatabase
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Where the materializer reads the raw text of an object when it has to rebuild rows without a fresh write (window
 * extension, zone change, repair). The wiring passes `{ store.objectContent(it) }` of the `LocalStore` that was built
 * with the materializer as its write listener (the two refer to each other, so the store is bound afterwards).
 * Returns null if the object does not exist. May throw [ObjectContentUnavailableException]; the materializer then
 * leaves the rows of that object as they are.
 */
fun interface ObjectContentSource {
    fun content(id: ObjectId): String?
}

/** What [OccurrenceMaterializer.refresh] did. The caller re-plans reminders if [changed] is true (ER-05, 8.9). */
data class RefreshResult(
    /** The window did not exist yet and was created. */
    val windowCreated: Boolean,
    /** The device zone differed from the window's zone; the zone dependent objects were rebuilt. */
    val zoneChanged: Boolean,
    /** Objects whose rows were rebuilt because of a zone change. */
    val rebuilt: Set<ObjectId>,
    /** The end (or start) of the window moved. */
    val extended: Boolean,
) {
    val changed: Boolean get() = windowCreated || zoneChanged || extended
}

/**
 * Keeps the table `occurrence` up to date: the pre-computed occurrences of all events in a sliding window
 * (5.3, SY-03, AN-04, AN-12, AN-15, WH-06, WH-07, TE-12, KA-02). The views read only that table.
 *
 * **Atomic with the write.** The materializer is the [ObjectWriteListener] of the `LocalStore`: it runs inside the
 * transaction of every write of an object's raw text, so object, derived columns, occurrences and queue row are
 * committed (or rolled back) together. In the same step it overwrites the derived columns of the object
 * (`updateObjectDerived`: component, summary, location, description, recurring, invitation, first start, last end, and the
 * marker "occurrences incomplete"), so they always match the text, whatever the caller passed. An object that is not a
 * VEVENT only gets component, summary, location and description; its event specific columns stay as they are. An object
 * that cannot be read (no iCalendar, no readable DTSTART) gets no rows and never fails the transaction; its derived columns
 * stay as the caller wrote them. The whole computation is guarded: a hostile object (an exception in the parser or the
 * expander) gives no rows and the marker instead of rolling the write back.
 *
 * **What is stored.**
 * - Only VEVENT objects. STATUS:CANCELLED events and cancelled overrides are not stored (6.4); a cancelled master hides
 *   the whole series, also an override that was confirmed later; the object stays untouched.
 * - A single event (no RRULE, no RDATE) always has its rows, wherever it lies in time. A recurring event has the
 *   rows inside the [window]; the window grows on demand ([ensureCovered]) and with the date ([refresh]), in steps of 12
 *   months, never beyond the [limit] (ten years back and ahead, [LIMIT_YEARS]). Every step is its own transaction that
 *   also writes the window, so a cancel or a crash leaves a consistent smaller window and other writes (the sync) can
 *   interleave between the steps.
 * - **Incomplete rows.** The expander caps one expansion at 5,000 occurrences and 3 seconds. If it reports `truncated`,
 *   `timedOut` or `invalidRule` for any expansion of an object (a write or a window step), the object is marked
 *   (`calendar_object.occurrences_incomplete`, read it with [de.lulurobb.nckalender.core.event.EventQueries.occurrencesIncomplete])
 *   and the detail screen can show a hint. A new write of the object recomputes the marker from scratch. There is no lazy
 *   re-expansion of single months.
 * - The window bounds are UTC month starts, so a device zone change leaves no hole at the window ends. All-day and floating
 *   rows are computed in the zone of the window; rows with a TZID keep their own zone in `zone_id` (TE-12). A device zone
 *   change ([onTimeZoneChanged]) rebuilds only objects with zone dependent rows.
 * - Tombstones are treated like the other objects (they keep their rows, the queries hide them), so a tombstone that
 *   becomes visible again ([de.lulurobb.nckalender.core.store.LocalStore.resetToServer]) has its rows.
 * - Hidden calendars keep their rows (KA-02); the queries filter them.
 *
 * **Entry points.** [objectWritten] (called by the store), [refresh] at app start and at a date change,
 * [onTimeZoneChanged] for `ACTION_TIMEZONE_CHANGED`, [ensureCovered] before a range query ([de.lulurobb.nckalender.core.event.EventQueries]
 * does that), [rebuild] after a flag flip that bypasses the listener, and [rebuildAll] when the addresses of the user changed:
 * `is_invitation` depends on them at write time, so the account refresh that stores new `user_addresses` must call
 * [rebuildAll] afterwards (the wiring does that), then re-plan reminders.
 *
 * Methods block and open a transaction; call them from a background dispatcher. They join an enclosing transaction.
 *
 * @param resolver the resolver of [reader]; used to find TZIDs that fell back to the device zone (they are zone dependent).
 */
class OccurrenceMaterializer(
    private val database: NcDatabase,
    private val time: TimeSource,
    private val reader: EventReader,
    private val resolver: TimeZoneResolver,
    private val content: ObjectContentSource,
) : ObjectWriteListener {

    private val occurrences get() = database.occurrenceQueries
    private val objects get() = database.calendarObjectQueries
    private val deriver = ObjectDeriver(reader)

    // ---- entry points ----

    /** Called by the store inside the write transaction (see the class description). */
    override fun objectWritten(id: ObjectId, ics: String) {
        val window = windowOrCreate()
        materialize(id, ics, window, userAddresses())
    }

    /**
     * Rebuilds the rows and derived columns of one object from its stored text (repair, a tombstone that became visible
     * again). Returns false if the object or its text is not there; the old rows stay then.
     */
    fun rebuild(id: ObjectId): Boolean =
        database.transactionWithResult {
            val window = windowOrCreate()
            rebuildFromStore(id, window, userAddresses())
        }

    /**
     * Rebuilds all event objects (tombstones included): repair, parser upgrade, and **after the addresses of the user
     * changed** (`is_invitation` depends on them). In batches of 50 objects, each batch in its own transaction, so a long
     * rebuild does not block the sync. Returns the number of objects rebuilt. The caller re-plans the reminders.
     */
    fun rebuildAll(): Int {
        var count = 0
        for (batch in objects.selectEventObjectRefs().executeAsList().chunked(REBUILD_BATCH)) {
            val done: Int = database.transactionWithResult {
                val window = windowOrCreate()
                val addresses = userAddresses()
                batch.count { rebuildFromStore(ObjectId(it.id), window, addresses) }
            }
            count += done
        }
        return count
    }

    /**
     * The window, or null before the first write or [refresh]. Read only; plain query.
     */
    fun window(): ExpansionWindow? = readWindow()

    /**
     * How far the window may grow at most, from the current date: [LIMIT_YEARS] years back and ahead (UTC month starts).
     * A view stops paging at these bounds.
     */
    fun limit(): MaterializationLimit {
        val today = LocalDate.ofInstant(time.now(), time.zone())
        return MaterializationLimit(WindowMath.at(WindowMath.limitFrom(today, LIMIT_YEARS)), WindowMath.at(WindowMath.limitTo(today, LIMIT_YEARS)))
    }

    /**
     * Makes sure the window covers [from, to) (5.3 rule 2), growing it in steps of 12 months and filling the new
     * parts for the recurring objects. The range is clamped to the [limit]; a range that lies completely outside it
     * changes nothing. Every step is its own transaction and writes the window, so [shouldContinue] returning false (a
     * cancelled view) or a crash leaves a consistent smaller window. The covered check uses the clamped bounds, so a
     * request outside the limit does not open a transaction. Returns true if the window grew.
     */
    fun ensureCovered(from: Instant, to: Instant, shouldContinue: () -> Boolean = { true }): Boolean =
        coverRange(from, to, shouldContinue) {}

    /** [ensureCovered] with a hook that runs between two steps (tests: another write or another extension in between). */
    internal fun coverRange(from: Instant, to: Instant, shouldContinue: () -> Boolean, betweenSteps: () -> Unit): Boolean {
        val limit = limit()
        val end = if (to.isBefore(from)) from else to
        if (!from.isBefore(limit.to) || !end.isAfter(limit.from)) return false
        val lo = maxOf(from, limit.from)
        val hi = minOf(end, limit.to)
        var grew = false
        var guard = 0
        while (guard++ < MAX_STEPS && shouldContinue()) {
            val current = readWindow()
            if (current != null && !current.from.isAfter(lo) && !current.to.isBefore(hi)) break
            val result = database.transactionWithResult { extendOneStep(lo, hi, limit) }
            if (result == Step.COVERED) break
            if (result == Step.GREW) {
                grew = true
                betweenSteps()
            }
        }
        return grew
    }

    /**
     * For the app start and for a change of the date (5.3 rule 1): creates the window if there is none, handles a device
     * zone that differs from the window's zone (as [onTimeZoneChanged]), and moves the end of the window forward so that
     * it covers the 24 months after the current month (in steps, each its own transaction). Tell the reminder planning if
     * [RefreshResult.changed].
     */
    fun refresh(): RefreshResult {
        val first: ZoneMove? = database.transactionWithResult {
            val existing = readWindow()
            if (existing == null) {
                createWindow()
                null
            } else {
                val (window, rebuilt) = applyZone(existing)
                ZoneMove(window, rebuilt, window.zone.id != existing.zone.id)
            }
        }
        if (first == null) return RefreshResult(windowCreated = true, zoneChanged = false, rebuilt = emptySet(), extended = false)
        val today = LocalDate.ofInstant(time.now(), first.window.zone)
        val extended = coverRange(first.window.from, WindowMath.at(WindowMath.targetEnd(today)), { true }) {}
        return RefreshResult(windowCreated = false, zoneChanged = first.zoneChanged, rebuilt = first.rebuilt, extended = extended)
    }

    private class ZoneMove(val window: ExpansionWindow, val rebuilt: Set<ObjectId>, val zoneChanged: Boolean)

    /**
     * The device zone changed (`ACTION_TIMEZONE_CHANGED`, 5.3 rule 4): moves the window to the new zone and rebuilds the
     * rows of all objects that have zone dependent rows (all-day, floating, or a TZID that fell back to the device zone).
     * Rows of events with their own zone stay as they are. Returns the objects that were rebuilt; the caller re-plans
     * their reminders (ER-05). Empty if the zone did not change.
     */
    fun onTimeZoneChanged(): Set<ObjectId> =
        database.transactionWithResult {
            val existing = readWindow()
            if (existing == null) {
                createWindow()
                emptySet()
            } else {
                applyZone(existing).second
            }
        }

    // ---- window ----

    private fun readWindow(): ExpansionWindow? = occurrences.selectExpansionWindow().executeAsOneOrNull()?.toWindow()

    private fun Expansion_window.toWindow(): ExpansionWindow {
        val zone = try {
            ZoneId.of(zone_id)
        } catch (_: DateTimeException) {
            time.zone()
        }
        return ExpansionWindow(Instant.ofEpochMilli(from_utc), Instant.ofEpochMilli(to_utc), zone)
    }

    private fun writeWindow(window: ExpansionWindow) {
        occurrences.upsertExpansionWindow(window.from.toEpochMilli(), window.to.toEpochMilli(), window.zone.id)
    }

    private fun windowOrCreate(): ExpansionWindow = readWindow() ?: createWindow()

    /** Creates the first window (5.3 rule 1) and fills it for objects that were written before there was a window. */
    private fun createWindow(): ExpansionWindow {
        val zone = time.zone()
        val window = WindowMath.initial(LocalDate.ofInstant(time.now(), zone), zone)
        writeWindow(window)
        val addresses = userAddresses()
        for (ref in objects.selectEventObjectRefs().executeAsList()) rebuildFromStore(ObjectId(ref.id), window, addresses)
        return window
    }

    /** Moves the window to the current device zone if it differs and rebuilds the zone dependent objects. */
    private fun applyZone(window: ExpansionWindow): Pair<ExpansionWindow, Set<ObjectId>> {
        val zone = time.zone()
        if (zone.id == window.zone.id) return window to emptySet()
        // The bounds are UTC month starts and stay as they are; only the zone for all-day and floating rows changes.
        val moved = ExpansionWindow(window.from, window.to, zone)
        writeWindow(moved)
        val ids = occurrences.selectZoneDependentObjectIds().executeAsList().map { ObjectId(it) }
        val addresses = userAddresses()
        val rebuilt = LinkedHashSet<ObjectId>()
        for (id in ids) if (rebuildFromStore(id, moved, addresses)) rebuilt.add(id)
        return moved to rebuilt
    }

    private enum class Step { CREATED, GREW, COVERED }

    /**
     * One transaction: grows the window by one step of [WindowMath.STEP_MONTHS] (the end first, then the start; never beyond
     * [limit]), fills the new part for every recurring object (tombstones included) and writes the window. The window is read
     * again inside the transaction, so two extensions (or a write that created the window) never do a step twice.
     */
    private fun extendOneStep(lo: Instant, hi: Instant, limit: MaterializationLimit): Step {
        val window = readWindow()
        if (window == null) {
            createWindow()
            return Step.CREATED
        }
        val step: TimeWindow
        val grown: ExpansionWindow
        if (hi.isAfter(window.to) && window.to.isBefore(limit.to)) {
            val low = window.toDate
            val next = minOf(low.plusMonths(WindowMath.STEP_MONTHS), limit.to.atOffset(ZoneOffset.UTC).toLocalDate())
            step = TimeWindow(WindowMath.at(low), WindowMath.at(next))
            grown = ExpansionWindow(window.from, WindowMath.at(next), window.zone)
        } else if (lo.isBefore(window.from) && window.from.isAfter(limit.from)) {
            val high = window.fromDate
            val next = maxOf(high.minusMonths(WindowMath.STEP_MONTHS), limit.from.atOffset(ZoneOffset.UTC).toLocalDate())
            step = TimeWindow(WindowMath.at(next), WindowMath.at(high))
            grown = ExpansionWindow(WindowMath.at(next), window.to, window.zone)
        } else {
            return Step.COVERED
        }
        for (ref in objects.selectRecurringEventObjectRefs().executeAsList()) {
            val id = ObjectId(ref.id)
            val text = readContent(id) ?: continue
            val (rows, incomplete) = stepRows(text, window.zone, step)
            insertRows(id, ref.calendar_id, rows)
            if (incomplete) objects.markObjectOccurrencesIncomplete(ref.id)
        }
        writeWindow(grown)
        return Step.GREW
    }

    /** The rows of one object within one window step, and whether the expander (or the guard) says that rows may be missing. */
    private fun stepRows(ics: String, zone: ZoneId, step: TimeWindow): Pair<List<Row>, Boolean> =
        try {
            val parsed = reader.parse(IcsParser.parse(ics), zone)
            if (parsed == null || (!parsed.isStandaloneOverride && reader.isCancelled(parsed.master))) {
                emptyList<Row>() to false
            } else {
                val expansion = reader.occurrences(parsed, step, zone)
                rowsOf(parsed, expansion.occurrences, zone) to (expansion.truncated || expansion.timedOut || expansion.invalidRule)
            }
        } catch (_: Exception) {
            emptyList<Row>() to true
        } catch (_: StackOverflowError) {
            emptyList<Row>() to true
        }

    // ---- one object ----

    /** What the guarded computation of one object gives; [reading] is null if nothing could be read. */
    private class Computed(val reading: ObjectReading?, val rows: List<Row>, val incomplete: Boolean)

    /** Replaces the rows and the derived columns of [id] by what [ics] says. Unreadable text leaves no rows. */
    private fun materialize(id: ObjectId, ics: String, window: ExpansionWindow, addresses: Collection<String>) {
        val obj = objects.selectObjectById(id.value).executeAsOneOrNull() ?: return
        occurrences.deleteOccurrencesOfObject(id.value)
        val computed = compute(ics, window, addresses)
        val reading = computed.reading
        if (reading == null) {
            objects.setObjectOccurrencesIncomplete(computed.incomplete, id.value)
            return
        }
        val event = reading.event
        if (event == null) {
            // Not a VEVENT: the event specific columns stay as they are.
            objects.updateObjectTextColumns(
                component = reading.component.name, summary = reading.text.summary, location = reading.text.location,
                description = reading.text.description, id = id.value,
            )
        } else {
            objects.updateObjectDerived(
                component = reading.component.name, summary = reading.text.summary, location = reading.text.location,
                description = reading.text.description, isRecurring = event.isRecurring, isInvitation = event.isInvitation,
                firstStartUtc = event.firstStartUtc, lastEndUtc = event.lastEndUtc, occurrencesIncomplete = computed.incomplete,
                id = id.value,
            )
        }
        insertRows(id, obj.calendar_id, computed.rows)
    }

    /** Parses, reads and maps to rows; every failure of the content (a hostile object) ends in "no rows, incomplete". */
    private fun compute(ics: String, window: ExpansionWindow, addresses: Collection<String>): Computed =
        try {
            val document: IcsDocument = IcsParser.parse(ics)
            val reading = deriver.read(document, window.zone, TimeWindow(window.from, window.to), addresses)
            val parsed = reading.parsed
            val rows = if (parsed == null) emptyList() else rowsOf(parsed, reading.specs, window.zone)
            Computed(reading, rows, reading.incomplete)
        } catch (_: Exception) {
            Computed(null, emptyList(), true)
        } catch (_: StackOverflowError) {
            Computed(null, emptyList(), true)
        }

    /**
     * TE-05: one full pass for rows written before schema version 2: reads the text of every event object through the content source
     * (also objects kept in a file) and rebuilds those that have a `COLOR` property (with or without parameters, at any level). The caller
     * persists that the pass is done and does not call it again. Returns the number of objects rebuilt.
     */
    fun backfillEventColors(): Int {
        var count = 0
        for (batch in objects.selectEventObjectIds().executeAsList().chunked(REBUILD_BATCH)) {
            val hits = batch.filter { id -> readContent(ObjectId(id))?.let { COLOR_LINE.containsMatchIn(it) } == true }
            if (hits.isEmpty()) continue
            val done: Int = database.transactionWithResult {
                val window = windowOrCreate()
                val addresses = userAddresses()
                hits.count { rebuildFromStore(ObjectId(it), window, addresses) }
            }
            count += done
        }
        return count
    }

    private fun rebuildFromStore(id: ObjectId, window: ExpansionWindow, addresses: Collection<String>): Boolean {
        val text = readContent(id) ?: return false
        materialize(id, text, window, addresses)
        return true
    }

    private fun readContent(id: ObjectId): String? =
        try {
            content.content(id)
        } catch (_: ObjectContentUnavailableException) {
            null
        }

    private fun userAddresses(): List<String> =
        database.accountQueries.selectAccount().executeAsOneOrNull()?.user_addresses.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }

    // ---- rows ----

    private class Row(
        val key: String,
        val startUtc: Long,
        val endUtc: Long,
        val allDay: Boolean,
        val startDay: Long,
        val endDay: Long,
        val zoneDependent: Boolean,
        val zoneId: String?,
        val summary: String?,
        val location: String?,
        val isOverride: Boolean,
        val color: String? = null,
    )

    /** The rows of [specs] (cancelled overrides are already left out by the expander). May throw for hostile content; callers guard. */
    private fun rowsOf(parsed: ParsedEvent, specs: List<OccurrenceSpec>, zone: ZoneId): List<Row> {
        if (specs.isEmpty()) return emptyList()
        val fallback = usesDeviceZoneFallback(parsed, zone)
        return specs.mapNotNull { spec ->
            if (reader.isCancelled(spec.source)) null else rowOf(spec, parsed.master, zone, fallback)
        }
    }

    private fun rowOf(spec: OccurrenceSpec, master: IcsComponent, zone: ZoneId, fallback: Boolean): Row {
        // Every occurrence whose texts come from another component than the master (an override, an instance moved by a
        // RANGE=THISANDFUTURE override, one of several standalone overrides) stores that component's own texts
        // (NULL = inherit from the object, '' = explicitly empty); the master rows store NULL.
        val own = spec.source !== master
        val summary = if (own) spec.source.property("SUMMARY")?.text() else null
        val location = if (own) spec.source.property("LOCATION")?.text() else null
        // TE-05: an override without its own COLOR shows the colour of the series.
        val color = (spec.source.property("COLOR") ?: master.property("COLOR"))?.value?.trim()?.takeIf { it.isNotEmpty() }
        val key = spec.recurrenceKey
        return when (val time = spec.time) {
            is EventTime.AllDay -> {
                val start = time.start.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = time.endInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                Row(
                    key, start, maxOf(start, end), true, time.start.toEpochDay(), maxOf(time.start.toEpochDay(), time.endInclusive.toEpochDay()),
                    zoneDependent = true, zoneId = null, summary = summary, location = location, isOverride = spec.isOverride, color = color,
                )
            }
            is EventTime.Timed -> {
                // The day columns of a timed row are the days in the event's own zone (the device zone if floating); the
                // views use start_utc and end_utc.
                val eventZone = time.zoneId?.let(::zoneOrNull) ?: zone
                val startDay = LocalDate.ofInstant(time.start, eventZone).toEpochDay()
                val endDay = if (time.end.isAfter(time.start)) LocalDate.ofInstant(time.end.minusMillis(1), eventZone).toEpochDay() else startDay
                val dependent = time.zoneId == null || (fallback && time.zoneId == zone.id)
                Row(
                    key, time.start.toEpochMilli(), time.end.toEpochMilli(), false, startDay, maxOf(startDay, endDay),
                    zoneDependent = dependent, zoneId = time.zoneId, summary = summary, location = location, isOverride = spec.isOverride, color = color,
                )
            }
        }
    }

    private fun insertRows(id: ObjectId, calendarId: Long, rows: List<Row>) {
        for (row in rows) {
            occurrences.insertOccurrence(
                objectId = id.value, recurrenceKey = row.key, calendarId = calendarId, startUtc = row.startUtc, endUtc = row.endUtc,
                allDay = row.allDay, startDay = row.startDay, endDay = row.endDay, zoneDependent = row.zoneDependent,
                zoneId = row.zoneId, summary = row.summary, location = row.location, isOverride = row.isOverride,
            )
            if (row.color != null) occurrences.setOccurrenceColor(eventColor = row.color, objectId = id.value, recurrenceKey = row.key)
        }
    }

    /**
     * True if a DTSTART names a TZID that resolves to nothing known, so the expander used the device zone for it (6.3 step 4).
     * Such rows must be recomputed when the device zone changes, like floating ones.
     */
    private fun usesDeviceZoneFallback(parsed: ParsedEvent, zone: ZoneId): Boolean =
        (listOf(parsed.master) + parsed.overrides.values).any { component ->
            val property = component.property("DTSTART") ?: return@any false
            val tzid = property.paramValue("TZID")?.trim()?.takeIf { it.isNotEmpty() } ?: return@any false
            val value = IcsDateTime.parseOrNull(property.value, tzid, false) as? IcsDateTime.Zoned ?: return@any false
            val resolved = resolver.resolve(value.tzid, parsed.document, value.dateTime.year, zone)
            !resolved.exact && resolved.zoneId == zone
        }

    private fun zoneOrNull(id: String): ZoneId? =
        try {
            ZoneId.of(id)
        } catch (_: DateTimeException) {
            null
        }

    companion object {
        /** The window grows at most this many years before and after the current month (5.3). A view stops paging there. */
        const val LIMIT_YEARS: Long = 10

        private val COLOR_LINE = Regex("(?im)^COLOR[;:]")

        /** Objects per transaction in [rebuildAll]. */
        private const val REBUILD_BATCH = 50

        /** The steps of one [ensureCovered] call never exceed the whole limit (about 2 x 10 years in 12 month steps, plus slack). */
        private const val MAX_STEPS = 50
    }
}
