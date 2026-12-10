package de.lulurobb.nckalender.ui.conflict

import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.ui.common.AppLocale
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The key fields of one version in the conflict dialog (SY-08, klickdummy "Konflikt"): title, date, time and
 * location, as the texts the dialog prints. Equal texts on both sides mean "no difference" and are not marked.
 */
data class VersionFields(val title: String, val date: String, val time: String, val location: String)

/**
 * Turns an [EventDetail] into [VersionFields] (pure, the German words are passed in so tests need no resources).
 *
 * - [weekdaysShort] "Mo" to "So" (index 0 is Monday), printed "Mi."; [monthsShort] "Jan." to "Dez.".
 * - A date reads "Mi., 9. Dez. 2026"; a period over several days "Mi., 9. Dez. 2026 - Fr., 11. Dez. 2026".
 * - A time reads "10:00 - 11:00"; an end exactly at midnight after the start day reads "24:00" and belongs to the day
 *   before (as in the day list, 14.1 Nr. 20). All day events read [allDay].
 * - Timed events are shown in the zone given to [describe] (the zone of the device, like the views do).
 */
class ConflictTexts(
    private val untitled: String,
    private val allDay: String,
    private val noValue: String,
    private val weekdaysShort: List<String>,
    private val monthsShort: List<String>,
) {
    fun describe(detail: EventDetail, zone: ZoneId): VersionFields {
        val (date, time) = when (val t = detail.time) {
            is EventTime.AllDay -> period(t.start, t.endInclusive) to allDay
            is EventTime.Timed -> timed(t, zone)
        }
        return VersionFields(
            title = detail.title.trim().ifEmpty { untitled },
            date = date,
            time = time,
            location = detail.location?.trim().orEmpty().ifEmpty { noValue },
        )
    }

    private fun timed(time: EventTime.Timed, zone: ZoneId): Pair<String, String> {
        val start = time.start.atZone(zone)
        val end = time.end.atZone(zone)
        val endsAtMidnight = end.toLocalTime() == LocalTime.MIDNIGHT && end.toLocalDate().isAfter(start.toLocalDate())
        val lastDay = if (endsAtMidnight) end.toLocalDate().minusDays(1) else end.toLocalDate()
        val endClock = AppLocale.clock(end.toLocalTime(), endsAtMidnight)
        return period(start.toLocalDate(), lastDay) to "${AppLocale.clock(start.toLocalTime())} - $endClock"
    }

    private fun period(first: LocalDate, last: LocalDate): String =
        if (last.isAfter(first)) "${date(first)} - ${date(last)}" else date(first)

    private fun date(day: LocalDate): String {
        val weekday = weekdaysShort[day.dayOfWeek.value - 1]
        val month = monthsShort[day.monthValue - 1]
        return if (AppLocale.isEnglish) "$weekday, $month ${day.dayOfMonth} ${day.year}"
        else "$weekday., ${day.dayOfMonth}. $month ${day.year}"
    }
}

/** The fields of [this] that differ from [other], for the marking in the dialog; all false without [other]. */
fun VersionFields.differences(other: VersionFields?): FieldDifferences =
    if (other == null) {
        FieldDifferences.NONE
    } else {
        FieldDifferences(title != other.title, date != other.date, time != other.time, location != other.location)
    }

data class FieldDifferences(val title: Boolean, val date: Boolean, val time: Boolean, val location: Boolean) {
    companion object {
        val NONE = FieldDifferences(title = false, date = false, time = false, location = false)
    }
}

/** The text of the snackbar after a choice (the six combinations of [ConflictKind] and [ConflictChoice]). */
fun conflictMessageRes(kind: ConflictKind, choice: ConflictChoice): Int = when (kind) {
    ConflictKind.BOTH_CHANGED ->
        if (choice == ConflictChoice.KEEP_MINE) R.string.msg_conflict_mine_upload else R.string.msg_conflict_server_taken
    ConflictKind.DELETED_ON_SERVER ->
        if (choice == ConflictChoice.KEEP_MINE) R.string.msg_conflict_own_upload else R.string.msg_conflict_deletion_accepted
    ConflictKind.DELETED_LOCALLY ->
        if (choice == ConflictChoice.KEEP_MINE) R.string.msg_conflict_deletion_upload else R.string.msg_conflict_server_taken
}
