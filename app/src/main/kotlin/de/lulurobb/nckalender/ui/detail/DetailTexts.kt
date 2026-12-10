package de.lulurobb.nckalender.ui.detail

import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.form.DateTexts
import de.lulurobb.nckalender.ui.form.TextSource
import java.time.LocalTime

/** The two lines of the time row of the detail view: [primary] is the date, [secondary] the clock times or "Ganztägig". */
data class TimeLines(val primary: String, val secondary: String?)

/**
 * The words of the detail view (DESIGN 5.8, dummy `fmtRange`), pure on top of [TextSource]:
 * - all-day, one day: "Mittwoch, 9. Dezember 2026" over "Ganztägig"
 * - all-day, several days: "Fr., 11. Dez. bis Sonntag, 13. Dezember 2026" over "Ganztägig, 3 Tage"
 * - timed, one day: the date over "09:00 - 10:00" (an end at midnight reads "24:00")
 * - timed, several days: "Fr., 11. Dez., 22:00" over "bis Sa., 12. Dez., 02:00"
 */
class DetailTexts(private val source: TextSource, val dates: DateTexts) {

    fun timeLines(time: TimeView): TimeLines = when (time) {
        is TimeView.AllDay -> allDay(time)
        is TimeView.Timed -> timed(time)
    }

    private fun allDay(time: TimeView.AllDay): TimeLines {
        if (time.first == time.last) return TimeLines(dates.longDate(time.first), source.string(R.string.detail_time_all_day))
        return TimeLines(
            source.string(R.string.detail_time_all_day_range, dates.shortDate(time.first), dates.longDate(time.last)),
            source.plural(R.plurals.detail_time_all_day_days, time.days, time.days),
        )
    }

    private fun timed(time: TimeView.Timed): TimeLines {
        val start = time.start
        val end = time.end
        // An event that ends exactly at midnight belongs to the day before (dummy `lastDay`, AN-19).
        val endsAtMidnight = end.toLocalTime() == LocalTime.MIDNIGHT && end.isAfter(start)
        val lastDay = if (endsAtMidnight) end.toLocalDate().minusDays(1) else end.toLocalDate()
        if (lastDay == start.toLocalDate()) {
            val endClock = if (endsAtMidnight) MIDNIGHT_24 else dates.clock(end.toLocalTime())
            return TimeLines(
                dates.longDate(start.toLocalDate()),
                source.string(R.string.detail_time_range, dates.clock(start.toLocalTime()), endClock),
            )
        }
        return TimeLines(
            source.string(R.string.detail_time_start, dates.shortDate(start.toLocalDate()), dates.clock(start.toLocalTime())),
            source.string(R.string.detail_time_end, dates.shortDate(end.toLocalDate()), dates.clock(end.toLocalTime())),
        )
    }

    /** The line under the calendar name: "Eigener Kalender", "Mit dir geteilt - nur lesen", ... */
    fun calendarNote(calendar: CalendarLine): String {
        val base = source.string(
            when (calendar.relation) {
                CalendarRelation.OWN -> R.string.detail_calendar_own
                CalendarRelation.SHARED -> R.string.detail_calendar_shared
                CalendarRelation.GROUP -> R.string.detail_calendar_group
                CalendarRelation.SUBSCRIPTION -> R.string.detail_calendar_subscription
            },
        )
        return if (calendar.readOnly) source.string(R.string.detail_calendar_read_only_suffix, base) else base
    }

    private companion object {
        const val MIDNIGHT_24 = "24:00"
    }
}
