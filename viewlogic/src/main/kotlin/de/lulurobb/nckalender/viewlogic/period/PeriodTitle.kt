package de.lulurobb.nckalender.viewlogic.period

import java.time.YearMonth

/**
 * Data of the title in the top bar (AN-17, AN-09); the UI formats the texts from string resources.
 *
 * - Month and day: [first] == [last], no [weekNumber]: "Dezember 2026".
 * - Week with one month: "Dezember 2026", plus "KW 50" when [weekNumber] is set.
 * - Week across two months: [first] != [last]: "Dez. / Jan. 2027", the year is the one of [last].
 */
data class PeriodTitle(val first: YearMonth, val last: YearMonth, val weekNumber: Int?) {

    val spansTwoMonths: Boolean get() = first != last

    companion object {
        /** [showWeekNumbers] is the setting ES-03; it only affects work week and week. */
        fun of(period: Period, showWeekNumbers: Boolean): PeriodTitle = when (period) {
            is Period.Month -> PeriodTitle(period.month, period.month, null)
            is Period.Day -> YearMonth.from(period.date).let { PeriodTitle(it, it, null) }
            is Period.WorkWeek, is Period.Week -> {
                val days = period.days
                PeriodTitle(
                    first = YearMonth.from(days.first()),
                    last = YearMonth.from(days.last()),
                    weekNumber = if (showWeekNumbers) IsoWeeks.weekNumberOf(days) else null,
                )
            }
        }
    }
}
