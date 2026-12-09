package de.lulurobb.nckalender.core.occurrence

import de.lulurobb.nckalender.core.store.ObjectContentUnavailableException
import de.lulurobb.nckalender.core.store.ObjectWriteListener
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.event.ParsedEvent
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsParser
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
 * (`updateObjectDerived`: component, summary, location, description, recurring, invitation, first start, last end), so
 * they always match the text, whatever the caller passed. An object that cannot be read (no iCalendar, no readable
 * DTSTART) gets no rows and never fails the transaction; its derived columns stay as the caller wrote them.
 *
 * **What is stored.**
 * - Only VEVENT objects. STATUS:CANCELLED events and cancelled overrides are not stored (6.4); the object stays untouched.
 * - A single event (no RRULE, no RDATE) always has its rows, wherever it lies in time. A recurring event has the
 *   rows inside the [window]; the window grows on demand ([ensureCovered]) and with the date ([refresh]), in steps of 12
 *   months, never beyond the years 1970 to 2100 (a hostile range cannot make the work unbounded). The expander
 *   caps one expansion at 5,000 occurrences, which also bounds one step of one object.
 * - All-day and floating rows are computed in the zone of the window; rows with a TZID keep their own zone in `zone_id`
 *   (TE-12). A device zone change ([onTimeZoneChanged]) rebuilds only objects with zone dependent rows.
 * - Hidden calendars keep their rows (KA-02); the queries filter them.
 *
 * **Entry points.** [objectWritten] (called by the store), [refresh] at app start and at a date change,
 * [onTimeZoneChanged] for `ACTION_TIMEZONE_CHANGED`, [ensureCovered] before a range query ([de.lulurobb.nckalender.core.event.EventQueries]
 * does that), [rebuild] after a flag flip that bypasses the listener (a tombstone that becomes visible again).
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

    /** Rebuilds all event objects (repair, parser upgrade). Returns the number of objects rebuilt. */
    fun rebuildAll(): Int =
        database.transactionWithResult {
            val window = windowOrCreate()
            rebuildAllIn(window)
        }

    /**
     * The window, or null before the first write or [refresh]. Read only; plain query.
     */
    fun window(): ExpansionWindow? = readWindow()

    /**
     * Makes sure the window covers [from, to) (5.3 rule 2), growing it in steps of 12 months and filling the new
     * parts for the recurring objects, in one transaction. Does nothing (and writes nothing) if the range is covered.
     * Ranges beyond the limits (see the class description) are clamped. Returns true if the window grew.
     */
    fun ensureCovered(from: Instant, to: Instant): Boolean {
        val current = readWindow()
        if (current != null && !current.from.isAfter(from) && !current.to.isBefore(to)) return false
        return database.transactionWithResult {
            val window = windowOrCreate()
            extend(window, from, if (to.isBefore(from)) from else to) != null
        }
    }

    /**
     * For the app start and for a change of the date (5.3 rule 1): creates the window if there is none, handles a device
     * zone that differs from the window's zone (as [onTimeZoneChanged]), and moves the end of the window forward so that
     * it covers the 24 months after the current month. One transaction. Tell the reminder planning if
     * [RefreshResult.changed].
     */
    fun refresh(): RefreshResult =
        database.transactionWithResult {
            val existing = readWindow()
            if (existing == null) {
                createWindow()
                RefreshResult(windowCreated = true, zoneChanged = false, rebuilt = emptySet(), extended = false)
            } else {
                val (window, rebuilt) = applyZone(existing)
                val today = LocalDate.ofInstant(time.now(), window.zone)
                val target = WindowMath.at(WindowMath.targetEnd(today), window.zone)
                val grown = extend(window, window.from, target)
                RefreshResult(windowCreated = false, zoneChanged = window.zone.id != existing.zone.id, rebuilt = rebuilt, extended = grown != null)
            }
        }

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
        rebuildAllIn(window)
        return window
    }

    /** Moves the window to the current device zone if it differs and rebuilds the zone dependent objects. */
    private fun applyZone(window: ExpansionWindow): Pair<ExpansionWindow, Set<ObjectId>> {
        val zone = time.zone()
        if (zone.id == window.zone.id) return window to emptySet()
        // The bounds are month starts: keep the same dates, now at midnight of the new zone.
        val moved = ExpansionWindow(WindowMath.at(window.fromDate, zone), WindowMath.at(window.toDate, zone), zone)
        writeWindow(moved)
        val ids = occurrences.selectZoneDependentObjectIds().executeAsList().map { ObjectId(it) }
        val addresses = userAddresses()
        val rebuilt = LinkedHashSet<ObjectId>()
        for (id in ids) if (rebuildFromStore(id, moved, addresses)) rebuilt.add(id)
        return moved to rebuilt
    }

    /**
     * Grows [window] in steps of [WindowMath.STEP_MONTHS] until it covers [from, to) (clamped to the limits) and fills
     * each new step for every recurring object (the text is parsed once per object). Returns the new window, or null if
     * nothing had to grow.
     */
    private fun extend(window: ExpansionWindow, from: Instant, to: Instant): ExpansionWindow? {
        val zone = window.zone
        val steps = ArrayList<TimeWindow>()
        var low = window.fromDate
        while (low.isAfter(WindowMath.MIN_DATE) && WindowMath.at(low, zone).isAfter(from)) {
            val next = low.minusMonths(WindowMath.STEP_MONTHS).coerceAtLeast(WindowMath.MIN_DATE)
            steps.add(TimeWindow(WindowMath.at(next, zone), WindowMath.at(low, zone)))
            low = next
        }
        var high = window.toDate
        while (high.isBefore(WindowMath.MAX_DATE) && WindowMath.at(high, zone).isBefore(to)) {
            val next = high.plusMonths(WindowMath.STEP_MONTHS).coerceAtMost(WindowMath.MAX_DATE)
            steps.add(TimeWindow(WindowMath.at(high, zone), WindowMath.at(next, zone)))
            high = next
        }
        if (steps.isEmpty()) return null
        for (rawId in objects.selectRecurringEventObjectIds().executeAsList()) {
            val id = ObjectId(rawId)
            val text = readContent(id) ?: continue
            val parsed = parseEventOrNull(text, zone) ?: continue
            val calendarId = objects.selectObjectById(rawId).executeAsOneOrNull()?.calendar_id ?: continue
            for (step in steps) insertRows(id, calendarId, rowsOf(parsed, zone, step))
        }
        val grown = ExpansionWindow(WindowMath.at(low, zone), WindowMath.at(high, zone), zone)
        writeWindow(grown)
        return grown
    }

    // ---- one object ----

    /** Replaces the rows and the derived columns of [id] by what [ics] says. Unreadable text leaves no rows. */
    private fun materialize(id: ObjectId, ics: String, window: ExpansionWindow, addresses: Collection<String>) {
        if (objects.selectObjectById(id.value).executeAsOneOrNull() == null) return
        occurrences.deleteOccurrencesOfObject(id.value)
        val reading = readOrNull(ics, window.zone, addresses) ?: return
        val derived = reading.derived
        objects.updateObjectDerived(
            component = reading.component.name,
            summary = derived.summary,
            location = derived.location,
            description = derived.description,
            isRecurring = derived.isRecurring,
            isInvitation = derived.isInvitation,
            firstStartUtc = derived.firstStartUtc,
            lastEndUtc = derived.lastEndUtc,
            id = id.value,
        )
        val parsed = reading.parsed ?: return
        val calendarId = objects.selectObjectById(id.value).executeAsOneOrNull()?.calendar_id ?: return
        val range = if (RecurrenceCodec.isRecurring(parsed.master)) TimeWindow(window.from, window.to) else ObjectDeriver.WIDE
        insertRows(id, calendarId, rowsOf(parsed, window.zone, range))
    }

    private fun rebuildFromStore(id: ObjectId, window: ExpansionWindow, addresses: Collection<String>): Boolean {
        val text = readContent(id) ?: return false
        materialize(id, text, window, addresses)
        return true
    }

    private fun rebuildAllIn(window: ExpansionWindow): Int {
        val addresses = userAddresses()
        var count = 0
        for (rawId in objects.selectEventObjectIds().executeAsList()) {
            if (rebuildFromStore(ObjectId(rawId), window, addresses)) count++
        }
        return count
    }

    private fun readContent(id: ObjectId): String? =
        try {
            content.content(id)
        } catch (_: ObjectContentUnavailableException) {
            null
        }

    /** Parses and reads the text; null if it is no iCalendar at all. Never throws for content problems. */
    private fun readOrNull(ics: String, zone: ZoneId, addresses: Collection<String>): ObjectReading? {
        val document: IcsDocument = try {
            IcsParser.parse(ics)
        } catch (_: Exception) {
            return null
        }
        return try {
            deriver.read(document, zone, addresses)
        } catch (_: Exception) {
            null
        }
    }

    /** Only the structure of an event, without the derived columns (cheaper; for the window extension). */
    private fun parseEventOrNull(ics: String, zone: ZoneId): ParsedEvent? =
        try {
            reader.parse(IcsParser.parse(ics), zone)
        } catch (_: Exception) {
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
    )

    /** The rows of the object within [range]. A cancelled event gives none, cancelled overrides are already left out by the expander. */
    private fun rowsOf(parsed: ParsedEvent, zone: ZoneId, range: TimeWindow): List<Row> {
        if (reader.isCancelled(parsed.master)) return emptyList()
        val expansion = try {
            reader.occurrences(parsed, range, zone)
        } catch (_: Exception) {
            return emptyList()
        }
        val fallback = usesDeviceZoneFallback(parsed, zone)
        return expansion.occurrences.mapNotNull { spec ->
            if (reader.isCancelled(spec.source)) null else rowOf(spec.recurrenceKey, spec.time, spec.isOverride, spec.source, zone, fallback)
        }
    }

    private fun rowOf(
        key: String,
        time: EventTime,
        isOverride: Boolean,
        source: IcsComponent,
        zone: ZoneId,
        fallback: Boolean,
    ): Row {
        // An override stores its own texts (NULL = inherit from the object, '' = explicitly empty); the master rows store NULL.
        val summary = if (isOverride) source.property("SUMMARY")?.text() else null
        val location = if (isOverride) source.property("LOCATION")?.text() else null
        return when (time) {
            is EventTime.AllDay -> {
                val start = time.start.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = time.endInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                Row(
                    key, start, maxOf(start, end), true, time.start.toEpochDay(), maxOf(time.start.toEpochDay(), time.endInclusive.toEpochDay()),
                    zoneDependent = true, zoneId = null, summary = summary, location = location, isOverride = isOverride,
                )
            }
            is EventTime.Timed -> {
                // The day columns of a timed row are the days in the event's own zone; the views use start_utc and end_utc.
                val eventZone = time.zoneId?.let(::zoneOrNull) ?: zone
                val startDay = LocalDate.ofInstant(time.start, eventZone).toEpochDay()
                val endDay = if (time.end.isAfter(time.start)) LocalDate.ofInstant(time.end.minusMillis(1), eventZone).toEpochDay() else startDay
                val dependent = time.zoneId == null || (fallback && time.zoneId == zone.id)
                Row(
                    key, time.start.toEpochMilli(), time.end.toEpochMilli(), false, startDay, maxOf(startDay, endDay),
                    zoneDependent = dependent, zoneId = time.zoneId, summary = summary, location = location, isOverride = isOverride,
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
}
