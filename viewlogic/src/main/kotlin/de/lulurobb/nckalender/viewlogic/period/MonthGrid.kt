package de.lulurobb.nckalender.viewlogic.period

import de.lulurobb.nckalender.model.settings.WeekStart
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** One row of the month grid. [isoWeek] is the KW shown in the KW column (ES-03, AN-09). */
data class MonthGridWeek(val days: List<LocalDate>, val isoWeek: Int) {
    val firstDay: LocalDate get() = days.first()
    val lastDay: LocalDate get() = days.last()
}

/**
 * The cells of the month view (AN-04): whole weeks from the week start on or before the first of the month to
 * the end of the week with the last of the month. Four, five or six rows (February of a non-leap year that
 * starts on the week start has four).
 */
data class MonthGrid(val month: YearMonth, val weekStart: WeekStart, val weeks: List<MonthGridWeek>) {

    val firstDay: LocalDate get() = weeks.first().firstDay
    val lastDay: LocalDate get() = weeks.last().lastDay
    val rows: Int get() = weeks.size

    /** The grid cells as day range for the data query. */
    val span: DateSpan get() = DateSpan(firstDay, lastDay.plusDays(1))

    /** Days of the neighbouring months are shown dimmed (DESIGN 6.5). */
    fun isInMonth(date: LocalDate): Boolean = YearMonth.from(date) == month

    /** Column headers in grid order. */
    val weekdays: List<DayOfWeek> get() = weeks.first().days.map { it.dayOfWeek }

    companion object {
        fun of(month: YearMonth, weekStart: WeekStart): MonthGrid {
            val first = Periods.weekStartOf(month.atDay(1), weekStart)
            val last = Periods.weekStartOf(month.atEndOfMonth(), weekStart).plusDays(6)
            val rowCount = ((last.toEpochDay() - first.toEpochDay() + 1) / 7).toInt()
            val weeks = (0 until rowCount).map { row ->
                val days = (0 until 7).map { first.plusDays(row * 7L + it) }
                MonthGridWeek(days, IsoWeeks.weekNumberOf(days))
            }
            return MonthGrid(month, weekStart, weeks)
        }
    }
}
