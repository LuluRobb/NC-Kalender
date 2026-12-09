package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.alarm.AlarmCodec
import de.lulurobb.nckalender.ical.recur.Expansion
import de.lulurobb.nckalender.ical.recur.LibRecurExpander
import de.lulurobb.nckalender.ical.recur.OccurrenceSpec
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.recur.RecurrenceExpander
import de.lulurobb.nckalender.ical.recur.SeriesStart
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.model.EventTime
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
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

        val masterStart = master.property("DTSTART")?.let { IcsDateTime.parseOrNull(it.value, it.paramValue("TZID")?.trim(), isDateParam(it)) }
        val overrides = LinkedHashMap<String, IcsComponent>()
        val ranges = ArrayList<IcsComponent>()
        if (!standalone) {
            val keys = RecurrenceKeys(masterStart, document, resolver, deviceZone)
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
        val alarms = AlarmCodec.read(master, masterStart is IcsDateTime.Date, deviceZone)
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
        )
    }

    // ---- occurrences ----

    /** All occurrences of the object that overlap [window] (6.5), sorted; cancelled overrides are not in the list. */
    fun occurrences(parsed: ParsedEvent, window: TimeWindow, deviceZone: ZoneId): Expansion =
        expander.expand(parsed.recurringEvent(), window, deviceZone)

    /**
     * The occurrence with this key, or null if there is none (unknown key, cancelled override, no readable DTSTART).
     * The key is "" for a single event and otherwise the value of 6.5 step 7.
     */
    fun occurrence(parsed: ParsedEvent, recurrenceKey: String, deviceZone: ZoneId): OccurrenceSpec? {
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
        val invitationSource = if (source.property("ORGANIZER") == null && source.property("ATTENDEE") == null) parsed.master else source
        return EventContent(
            uid = parsed.uid,
            title = source.property("SUMMARY")?.text().orEmpty(),
            description = source.property("DESCRIPTION")?.text()?.takeIf { it.isNotEmpty() },
            location = source.property("LOCATION")?.text()?.takeIf { it.isNotEmpty() },
            time = time,
            alarms = if (source === parsed.master) parsed.alarms else AlarmCodec.read(source, time is EventTime.AllDay, deviceZone),
            recurrence = RecurrenceCodec.read(parsed.master, start),
            isRecurring = RecurrenceCodec.isRecurring(parsed.master),
            isInvitation = Invitations.isInvitation(invitationSource, userAddresses),
            isCancelled = isCancelled(source),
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
