package de.lulurobb.nckalender.ui.calendar.day

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.calendar.formatDe
import de.lulurobb.nckalender.viewlogic.agenda.AgendaSpanText
import de.lulurobb.nckalender.viewlogic.agenda.AgendaTime
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** The two lines of the time column of an agenda row (AN-19): [first] above [second], or just "Ganztägig" ([allDay]). */
internal data class TimeColumn(val first: String?, val second: String?, val allDay: Boolean)

/**
 * The words of the day list (AN-19, DESIGN 5.4) from the resources; pure otherwise, so the tests pass the German texts
 * directly. A time is "09:00"; an end exactly at midnight reads "24:00" (14.1 Nr. 20).
 *
 * @param weekdaysShort "Mo" to "So" (index 0 is Monday), printed as "Fr." in dates
 * @param monthsShort "Jan." to "Dez."
 */
internal class AgendaTexts(
    private val allDay: String,
    private val begin: String,
    private val end: String,
    private val shortDate: String,
    private val periodDays: String,
    private val periodTimes: String,
    private val withLocation: String,
    private val weekdaysShort: List<String>,
    private val monthsShort: List<String>,
) {
    /** The time column for [time]. */
    fun timeColumn(time: AgendaTime): TimeColumn = when (time) {
        AgendaTime.AllDay -> TimeColumn(allDay, null, allDay = true)
        is AgendaTime.Range -> TimeColumn(clock(time.start), clock(time.end, time.endsAtMidnight), allDay = false)
        is AgendaTime.StartOnly -> TimeColumn(clock(time.start), begin, allDay = false)
        is AgendaTime.EndOnly -> TimeColumn(clock(time.end, time.endsAtMidnight), end, allDay = false)
    }

    /**
     * The sub line: the period of a multi-day event ("Fr., 11. Dez. - So., 13. Dez.", with times "Fr., 11. Dez., 22:00 - Sa.,
     * 12. Dez., 02:00"), then a middle dot and the location; null when there is neither.
     */
    fun subLine(span: AgendaSpanText?, location: String?): String? {
        val period = when (span) {
            null -> null
            is AgendaSpanText.Days -> periodDays.formatDe(date(span.first), date(span.last))
            is AgendaSpanText.DateTimes -> periodTimes.formatDe(
                date(span.start.toLocalDate()), clock(span.start.toLocalTime()),
                date(span.end.toLocalDate()), clock(span.end.toLocalTime()),
            )
        }
        return when {
            period != null && location != null -> withLocation.formatDe(period, location)
            period != null -> period
            else -> location
        }
    }

    fun clock(time: LocalTime, midnightIs24: Boolean = false): String = if (midnightIs24) "24:00" else CLOCK.format(time)

    private fun date(day: LocalDate): String = shortDate.formatDe(weekdaysShort[day.dayOfWeek.value - 1], day.dayOfMonth, monthsShort[day.monthValue - 1])

    private companion object {
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}

@Composable
internal fun rememberAgendaTexts(): AgendaTexts {
    val allDay = stringResource(R.string.calendar_agenda_all_day)
    val begin = stringResource(R.string.calendar_agenda_begin)
    val end = stringResource(R.string.calendar_agenda_end)
    val shortDate = stringResource(R.string.calendar_agenda_short_date)
    val periodDays = stringResource(R.string.calendar_agenda_period_days)
    val periodTimes = stringResource(R.string.calendar_agenda_period_times)
    val withLocation = stringResource(R.string.calendar_agenda_sub_with_location)
    val weekdays = stringArrayResource(R.array.calendar_weekdays_short).toList()
    val months = stringArrayResource(R.array.calendar_months_short).toList()
    return remember(allDay, begin, end, shortDate, periodDays, periodTimes, withLocation, weekdays, months) {
        AgendaTexts(allDay, begin, end, shortDate, periodDays, periodTimes, withLocation, weekdays, months)
    }
}
