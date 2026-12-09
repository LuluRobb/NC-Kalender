package de.lulurobb.nckalender.ical.recur

import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.model.EventTime
import java.time.Instant
import java.time.ZoneId

/**
 * Expands a recurring event into its occurrences (WH-01 to WH-07, docs/architektur.md 6.5).
 *
 * This is the only interface the rest of the app uses for recurrence. The implementation behind it is
 * lib-recur ([LibRecurExpander]); it can be replaced without touching callers (6.1).
 */
interface RecurrenceExpander {

    /**
     * All occurrences that overlap [window], sorted by start and key.
     *
     * Time and zone come in as parameters: [deviceZone] is the zone for floating times, all-day values and
     * for TZIDs that cannot be resolved (6.3).
     */
    fun expand(source: RecurringEvent, window: TimeWindow, deviceZone: ZoneId): Expansion
}

/**
 * The text tree parts of one calendar object that the expander needs.
 *
 * @param document the document, used for VTIMEZONE lookup
 * @param master the VEVENT without RECURRENCE-ID
 * @param overrides the VEVENTs with RECURRENCE-ID (also `RANGE=THISANDFUTURE`) of the same UID
 */
class RecurringEvent(val document: IcsDocument, val master: IcsComponent, val overrides: List<IcsComponent> = emptyList())

/** A half-open range of time: [start, end). */
data class TimeWindow(val start: Instant, val end: Instant) {
    init {
        require(!end.isBefore(start)) { "Window end is before start" }
    }
}

/**
 * One occurrence of an event.
 *
 * @param recurrenceKey the RECURRENCE-ID value in the form of the master's DTSTART (6.5 step 7, for example
 * `20261026T180000`, `20261026T160000Z` or `20261026`); empty for a single event
 * @param time start and end as shown to the user; all-day events use dates
 * @param source the VEVENT that supplies the fields (summary, location, alarms): the master, or the override
 * @param isOverride true if [source] is an override with its own RECURRENCE-ID
 */
data class OccurrenceSpec(
    val recurrenceKey: String,
    val time: EventTime,
    val source: IcsComponent,
    val isOverride: Boolean,
)

/**
 * Result of an expansion.
 *
 * @param truncated true if the safety limit of occurrences was reached, the list is incomplete
 * @param invalidRule true if an RRULE could not be read (the rest of the series is still returned)
 * @param multipleRules true if the master has more than one RRULE (the rules are united; the form cannot map this)
 */
data class Expansion(
    val occurrences: List<OccurrenceSpec>,
    val truncated: Boolean = false,
    val invalidRule: Boolean = false,
    val multipleRules: Boolean = false,
)
