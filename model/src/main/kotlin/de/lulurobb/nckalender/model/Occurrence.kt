package de.lulurobb.nckalender.model

import java.time.Instant
import java.time.LocalDate

/** One occurrence: the object plus the RECURRENCE-ID value in the master's DTSTART form ("" for single events). */
data class OccurrenceRef(val objectId: ObjectId, val recurrenceKey: String)

/** Start and end of an event as shown to the user. */
sealed interface EventTime {
    /**
     * [endInclusive] is the last day shown (DTEND minus one day). DTEND <= DTSTART counts as one day,
     * so endInclusive >= start. The mapping from the source does that, this type holds no logic.
     */
    data class AllDay(val start: LocalDate, val endInclusive: LocalDate) : EventTime

    /** [zoneId] null = floating time (no TZID in the source). */
    data class Timed(val start: Instant, val end: Instant, val zoneId: String?) : EventTime
}

/** One entry of the calendar views. */
data class Occurrence(
    val ref: OccurrenceRef,
    val calendarId: CalendarId,
    val title: String,
    val location: String?,
    val time: EventTime,
    val color: Int,
    val isRecurring: Boolean,
    /** No edit, no gestures: calendar rights (TE-14) or invitation. */
    val readOnly: Boolean,
    val hasConflict: Boolean,
)
