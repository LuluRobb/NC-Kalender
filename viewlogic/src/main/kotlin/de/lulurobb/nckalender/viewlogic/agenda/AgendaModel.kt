package de.lulurobb.nckalender.viewlogic.agenda

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.OccurrenceRef
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** The time column of an agenda row (AN-19). The UI supplies the words "Ganztägig", "Beginn" and "Ende". */
sealed interface AgendaTime {
    /** "Ganztägig": all-day event, or a day between the first and last day of a multi-day event with times. */
    data object AllDay : AgendaTime

    /**
     * One-day event: start above end. [endsAtMidnight] is true when the end is 00:00 of the next day: the UI
     * prints "24:00" instead of "00:00" (same for [EndOnly]).
     */
    data class Range(val start: LocalTime, val end: LocalTime, val endsAtMidnight: Boolean = false) : AgendaTime

    /** First day of a multi-day event with times: the start above the word "Beginn". */
    data class StartOnly(val start: LocalTime) : AgendaTime

    /** Last day of a multi-day event with times: the end above the word "Ende". */
    data class EndOnly(val end: LocalTime, val endsAtMidnight: Boolean = false) : AgendaTime
}

/** Period of a multi-day event for the sub line; the UI formats the dates and joins the location with a middle dot separator (DESIGN 5.4). */
sealed interface AgendaSpanText {
    data class Days(val first: LocalDate, val last: LocalDate) : AgendaSpanText
    data class DateTimes(val start: LocalDateTime, val end: LocalDateTime) : AgendaSpanText
}

/**
 * One row of the day list (AN-19). The sub line is [spanText] (multi-day only) followed by [location].
 * [isPast] fades title, colour bar and start time (AN-15); [hasConflict] shows the warning symbol before the title;
 * [readOnly] is carried for a later marker (not shown in the MVP, 14.1).
 */
data class AgendaRow(
    val ref: OccurrenceRef,
    val calendarId: CalendarId,
    val title: String,
    val color: Int,
    val time: AgendaTime,
    val spanText: AgendaSpanText?,
    val location: String?,
    val isPast: Boolean,
    val hasConflict: Boolean,
    val readOnly: Boolean,
)

sealed interface AgendaItem {
    data class Row(val row: AgendaRow) : AgendaItem

    /** Divider between the all-day group and the events with times; only when both exist. */
    data object Separator : AgendaItem

    /** The now marker with the current [time] (AN-13); only on today and only with events with times. */
    data class NowMarker(val time: LocalTime) : AgendaItem
}

/** The list of one day. [nowIndex] is the position of the now marker in [items], or -1. */
data class AgendaModel(val items: List<AgendaItem>) {
    val isEmpty: Boolean get() = items.none { it is AgendaItem.Row }
    val nowIndex: Int get() = items.indexOfFirst { it is AgendaItem.NowMarker }
}
