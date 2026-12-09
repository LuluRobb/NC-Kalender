package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.alarm.AlarmCodec
import de.lulurobb.nckalender.ical.recur.Expansion
import de.lulurobb.nckalender.ical.recur.LibRecurExpander
import de.lulurobb.nckalender.ical.recur.OccurrenceSpec
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.recur.RecurrenceExpander
import de.lulurobb.nckalender.ical.recur.RecurringEvent
import de.lulurobb.nckalender.ical.recur.SeriesStart
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.EventVisibility
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.abs

/**
 * Reads a calendar object into the fields of the app (TE-01 to TE-03, TE-07, WH-01 to WH-07, ER-01,
 * docs/architektur.md 6.4).
 *
 * Tolerance, decided per field so that one broken property never makes the event unreadable and never throws:
 *
 * - SUMMARY, DESCRIPTION, LOCATION: unescaped text; missing gives an empty title and null for the others
 * - DTSTART missing or unreadable: the event cannot be placed, so it yields no occurrence (null / empty list)
 * - DTEND unreadable: falls back to DURATION, then to the default of 6.4 (all-day one day, timed length 0);
 *   DURATION unreadable: the same default (this is what the expander does, which supplies all times)
 * - VALARM: an alarm that cannot be understood is kept as an invisible [de.lulurobb.nckalender.model.event.ReminderSpec.Kept]
 * - RRULE not representable: `RecurrenceInfo.Custom`
 * - RECURRENCE-ID unreadable: that VEVENT is ignored (it stays in the text)
 *
 * Times of occurrences come from the [RecurrenceExpander], so single events, series, overrides and
 * `RANGE=THISANDFUTURE` all follow the same rules as the calendar views.
 *
 * Holds no state besides its collaborators; safe to share between threads as long as the documents it is
 * given are not shared (the text tree is mutable).
 */
class EventReader(
    private val resolver: TimeZoneResolver,
    private val expander: RecurrenceExpander = LibRecurExpander(resolver),
) {

    // ---- structure ----

    /** The distinct UIDs of the VEVENTs of the document, in order of appearance (a missing UID counts as ""). */
    fun uids(document: IcsDocument): List<String> = document.events.map { uidOf(it) }.distinct()

    /**
     * The structure of the object with [uid], by default the one of the first VEVENT that is not an override
     * (a calendar object has exactly one UID; other VEVENTs are reported in [ParsedEvent.otherEvents]).
     * Null if the document has no VEVENT with that UID.
     */
    fun parse(document: IcsDocument, deviceZone: ZoneId, uid: String? = null): ParsedEvent? {
        val all = document.events
        if (all.isEmpty()) return null
        val chosen = uid ?: uidOf((all.firstOrNull { it.property("RECURRENCE-ID") == null } ?: all.first()))
        val same = all.filter { uidOf(it) == chosen }
        if (same.isEmpty()) return null

        val used = HashSet<IcsComponent>()
        val withRid = same.filter { it.property("RECURRENCE-ID") != null }
        var master = same.firstOrNull { it.property("RECURRENCE-ID") == null }
        var standalone = false
        if (master == null) {
            master = withRid.firstOrNull { it.property("RECURRENCE-ID")?.paramValue("RANGE")?.uppercase(Locale.ROOT) != "THISANDFUTURE" }
                ?: withRid.first()
            standalone = true
        }
        used.add(master)
        val standalones = LinkedHashMap<String, IcsComponent>()
        if (standalone) {
            val singles = withRid.filter { it === master || it !in used }
            if (singles.size == 1) {
                standalones[""] = master
            } else {
                for (candidate in singles) {
                    val ridProperty = candidate.property("RECURRENCE-ID") ?: continue
                    val rid = IcsDateTime.parseOrNull(ridProperty.value, ridProperty.paramValue("TZID")?.trim(), isDateParam(ridProperty)) ?: continue
                    val ownStart = candidate.property("DTSTART")?.let { IcsDateTime.parseOrNull(it.value, it.paramValue("TZID")?.trim(), isDateParam(it)) }
                    val key = TimeFrame.of(ownStart ?: rid, document, resolver, deviceZone).keyOf(rid)
                    if (key in standalones) continue
                    standalones[key] = candidate
                    used.add(candidate)
                }
                if (standalones.isEmpty()) standalones[""] = master
            }
        }

        val masterStart = master.property("DTSTART")?.let { IcsDateTime.parseOrNull(it.value, it.paramValue("TZID")?.trim(), isDateParam(it)) }
        val overrides = LinkedHashMap<String, IcsComponent>()
        val ranges = ArrayList<IcsComponent>()
        if (!standalone) {
            val keys = TimeFrame.of(masterStart, document, resolver, deviceZone)
            for (candidate in withRid) {
                val ridProperty = candidate.property("RECURRENCE-ID") ?: continue
                val rid = IcsDateTime.parseOrNull(ridProperty.value, ridProperty.paramValue("TZID")?.trim(), isDateParam(ridProperty)) ?: continue
                val key = keys.keyOf(rid)
                if (key in overrides) continue
                overrides[key] = candidate
                used.add(candidate)
                if (ridProperty.paramValue("RANGE")?.trim().equals("THISANDFUTURE", ignoreCase = true)) ranges.add(candidate)
            }
        }
        val alarms = AlarmCodec.read(master, masterStart is IcsDateTime.Date, deviceZone, resolver, document)
        return ParsedEvent(
            document = document,
            uid = chosen,
            master = master,
            masterStart = masterStart,
            overrides = overrides,
            rangeOverrides = ranges,
            alarms = alarms,
            otherEvents = all.filter { it !in used },
            isStandaloneOverride = standalone,
            standalones = standalones,
        )
    }

    // ---- occurrences ----

    /**
     * All occurrences of the object that overlap [window] (6.5), sorted. Cancelled events are not in the list and get
     * no reminders (6.4): neither cancelled overrides nor a cancelled master or single event; [EventContent.isCancelled]
     * still tells about a component that is looked at directly.
     */
    fun occurrences(parsed: ParsedEvent, window: TimeWindow, deviceZone: ZoneId): Expansion {
        if (parsed.isStandaloneOverride) {
            val parts = parsed.standalones.map { (key, component) ->
                val one = expander.expand(RecurringEvent(parsed.document, component), window, deviceZone)
                one.copy(occurrences = one.occurrences.map { it.copy(recurrenceKey = key) })
            }
            val merged = parts.flatMap { it.occurrences }.filter { !isCancelled(it.source) }
                .sortedWith(compareBy<OccurrenceSpec> { startOf(it) }.thenBy { it.recurrenceKey })
            val first = parts.firstOrNull() ?: return Expansion(emptyList())
            return first.copy(occurrences = merged, truncated = parts.any { it.truncated }, timedOut = parts.any { it.timedOut })
        }
        val expansion = expander.expand(parsed.recurringEvent(), window, deviceZone)
        return expansion.copy(occurrences = expansion.occurrences.filter { !isCancelled(it.source) })
    }

    private fun startOf(spec: OccurrenceSpec): Instant =
        when (val time = spec.time) {
            is EventTime.Timed -> time.start
            is EventTime.AllDay -> time.start.atStartOfDay(ZoneOffset.UTC).toInstant()
        }

    /**
     * The occurrence with this key, or null if there is none (unknown key, cancelled event, no readable DTSTART).
     * The key is "" for a single event and otherwise the value of 6.5 step 7.
     */
    fun occurrence(parsed: ParsedEvent, recurrenceKey: String, deviceZone: ZoneId): OccurrenceSpec? {
        val found = findOccurrence(parsed, recurrenceKey, deviceZone) ?: return null
        return found.takeIf { !isCancelled(it.source) }
    }

    private fun findOccurrence(parsed: ParsedEvent, recurrenceKey: String, deviceZone: ZoneId): OccurrenceSpec? {
        if (parsed.isStandaloneOverride) {
            val component = parsed.standalones[recurrenceKey] ?: return null
            val start = component.property("DTSTART")?.let { instantOf(it.value, it.paramValue("TZID"), isDateParam(it), parsed, deviceZone) } ?: return null
            val window = TimeWindow(start.minus(Duration.ofDays(2)), start.plus(Duration.ofDays(2)))
            return expander.expand(RecurringEvent(parsed.document, component), window, deviceZone).occurrences.firstOrNull()?.copy(recurrenceKey = recurrenceKey)
        }
        val override = parsed.overrides[recurrenceKey]
        val center = (if (override != null) override.property("DTSTART")?.let { instantOf(it.value, it.paramValue("TZID"), isDateParam(it), parsed, deviceZone) } else null)
            ?: centerOfKey(parsed, recurrenceKey, deviceZone)
            ?: return null
        // A range override moves all later instances; widen the window by the largest move.
        val shift = parsed.rangeOverrides.maxOfOrNull { range ->
            val own = range.property("DTSTART")?.let { instantOf(it.value, it.paramValue("TZID"), isDateParam(it), parsed, deviceZone) }
            val rid = range.property("RECURRENCE-ID")?.let { instantOf(it.value, it.paramValue("TZID"), isDateParam(it), parsed, deviceZone) }
            if (own != null && rid != null) abs(Duration.between(rid, own).seconds) else 0L
        } ?: 0L
        val pad = Duration.ofDays(2).plusSeconds(shift)
        val window = TimeWindow(center.minus(pad), center.plus(pad))
        return expander.expand(parsed.recurringEvent(), window, deviceZone).occurrences.firstOrNull { it.recurrenceKey == recurrenceKey }
    }

    /**
     * The time of [component] as if it were a single event: its own DTSTART and DTEND or DURATION, whatever its RRULE,
     * RDATE and EXDATE say. Used for the slot of a series (the master's start and length). Null without a readable start.
     */
    internal fun ownTime(parsed: ParsedEvent, component: IcsComponent, deviceZone: ZoneId): EventTime? {
        val bare = component.deepCopy()
        for (name in listOf("RRULE", "RDATE", "EXDATE", "RECURRENCE-ID")) bare.removeProperties(name)
        val start = bare.property("DTSTART")?.let { instantOf(it.value, it.paramValue("TZID"), isDateParam(it), parsed, deviceZone) } ?: return null
        val window = TimeWindow(start.minus(Duration.ofDays(2)), start.plus(Duration.ofDays(2)))
        return expander.expand(RecurringEvent(parsed.document, bare), window, deviceZone).occurrences.firstOrNull()?.time
    }

    /** The instant of the master's start (floating and all-day in the device zone). */
    internal fun seriesStartInstant(parsed: ParsedEvent, start: IcsDateTime, deviceZone: ZoneId): Instant = instantOfValue(start, parsed, deviceZone)

    // ---- fields ----

    /**
     * The fields of the component [source] shown for an occurrence with [time] (normally from
     * [occurrences] or [occurrence]: the master, or the override of the occurrence).
     *
     * @param userAddresses the addresses of the account (`calendar-user-address-set`), for the invitation check
     */
    fun content(
        parsed: ParsedEvent,
        source: IcsComponent,
        time: EventTime,
        deviceZone: ZoneId,
        userAddresses: Collection<String>,
    ): EventContent {
        val start = parsed.masterStart?.let { seriesStart(it, parsed.document, deviceZone) }
        return EventContent(
            uid = parsed.uid,
            title = source.property("SUMMARY")?.text().orEmpty(),
            description = source.property("DESCRIPTION")?.text()?.takeIf { it.isNotEmpty() },
            location = source.property("LOCATION")?.text()?.takeIf { it.isNotEmpty() },
            time = time,
            alarms = if (source === parsed.master) parsed.alarms else AlarmCodec.read(source, time is EventTime.AllDay, deviceZone, resolver, parsed.document),
            recurrence = RecurrenceCodec.read(parsed.master, start),
            isRecurring = RecurrenceCodec.isRecurring(parsed.master),
            isInvitation = Invitations.isInvitation(source, userAddresses, fallback = parsed.master),
            isCancelled = isCancelled(source),
            color = source.property("COLOR")?.value?.trim()?.takeIf { it.isNotEmpty() },
            visibility = EventVisibility.fromIcs(source.property("CLASS")?.value),
            attendees = AttendeeLines.attendees(source, userAddresses, fallback = parsed.master),
            organizer = AttendeeLines.organizer(source, userAddresses, fallback = parsed.master),
        )
    }

    /** [occurrence] and [content] in one step; null if the occurrence does not exist. */
    fun readOccurrence(parsed: ParsedEvent, recurrenceKey: String, deviceZone: ZoneId, userAddresses: Collection<String>): EventContent? {
        val spec = occurrence(parsed, recurrenceKey, deviceZone) ?: return null
        return content(parsed, spec.source, spec.time, deviceZone, userAddresses)
    }

    /** The master DTSTART as [SeriesStart] for the recurrence codec (zone resolved as for the occurrences). */
    fun seriesStart(start: IcsDateTime, document: IcsDocument, deviceZone: ZoneId): SeriesStart {
        val zone = (start as? IcsDateTime.Zoned)?.let { resolver.resolve(it.tzid, document, it.dateTime.year, deviceZone).zoneId }
        return SeriesStart.of(start, zone, deviceZone)
    }

    /** True if the component has `STATUS:CANCELLED` (6.4: treated like deleted, not shown). */
    fun isCancelled(component: IcsComponent): Boolean =
        component.property("STATUS")?.value?.trim().equals("CANCELLED", ignoreCase = true)

    // ---- helpers ----

    private fun uidOf(event: IcsComponent): String = event.property("UID")?.text()?.trim().orEmpty()

    private fun isDateParam(property: IcsProperty): Boolean =
        property.paramValue("VALUE")?.trim().equals("DATE", ignoreCase = true)

    /** The point in time a recurrence key stands for, approximately (times of day in another zone are off by hours). */
    private fun centerOfKey(parsed: ParsedEvent, key: String, deviceZone: ZoneId): Instant? {
        if (key.isEmpty()) {
            val start = parsed.masterStart ?: return null
            return instantOfValue(start, parsed, deviceZone)
        }
        val value = IcsDateTime.parseOrNull(key) ?: return null
        return instantOfValue(value, parsed, deviceZone)
    }

    private fun instantOf(text: String, tzid: String?, isDate: Boolean, parsed: ParsedEvent, deviceZone: ZoneId): Instant? =
        IcsDateTime.parseOrNull(text, tzid?.trim(), isDate)?.let { instantOfValue(it, parsed, deviceZone) }

    private fun instantOfValue(value: IcsDateTime, parsed: ParsedEvent, deviceZone: ZoneId): Instant =
        when (value) {
            is IcsDateTime.Date -> value.date.atStartOfDay(deviceZone).toInstant()
            is IcsDateTime.Floating -> value.dateTime.atZone(deviceZone).toInstant()
            is IcsDateTime.Utc -> value.instant
            is IcsDateTime.Zoned ->
                ZonedDateTime.ofLocal(
                    value.dateTime,
                    resolver.resolve(value.tzid, parsed.document, value.dateTime.year, deviceZone).zoneId,
                    null,
                ).toInstant()
        }
}
