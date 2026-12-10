package de.lulurobb.nckalender.viewlogic.period

import de.lulurobb.nckalender.model.settings.WeekStart
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** First day of the week for the [WeekStart] setting (ES-02). */
val WeekStart.firstDayOfWeek: DayOfWeek
    get() = when (this) {
        WeekStart.MONDAY -> DayOfWeek.MONDAY
        WeekStart.SATURDAY -> DayOfWeek.SATURDAY
        WeekStart.SUNDAY -> DayOfWeek.SUNDAY
    }

/**
 * A period shown by the calendar view (9.6). The persisted main views are [WorkWeek], [Week] and [Month]
 * (AN-01); [Day] is the agenda list (AN-05) that is not part of the switcher.
 */
sealed interface Period {

    /** First calendar day of the period (for [Month] the first of the month, not the first grid cell). */
    val firstDay: LocalDate

    /** Last calendar day of the period (for [Month] the last of the month). */
    val lastDay: LocalDate

    /**
     * A day inside the period that stands for it when the view changes: the middle day of a week, the
     * first of a month, the day itself.
     */
    val anchor: LocalDate

    /** The days of the period in order. For [Month] the days of the month, not the grid cells (see [MonthGrid]). */
    val days: List<LocalDate>
        get() = generateSequence(firstDay) { it.plusDays(1) }.takeWhile { !it.isAfter(lastDay) }.toList()

    /** Work week: Monday to Friday, independent of the week start (AN-02). */
    data class WorkWeek(val monday: LocalDate) : Period {
        override val firstDay: LocalDate get() = monday
        override val lastDay: LocalDate get() = monday.plusDays(4)
        override val anchor: LocalDate get() = monday.plusDays(2)
    }

    /** Seven days starting with the configured week start (AN-03). [start] is that first day. */
    data class Week(val start: LocalDate) : Period {
        override val firstDay: LocalDate get() = start
        override val lastDay: LocalDate get() = start.plusDays(6)
        override val anchor: LocalDate get() = start.plusDays(3)
    }

    /** A calendar month (AN-04). */
    data class Month(val month: YearMonth) : Period {
        override val firstDay: LocalDate get() = month.atDay(1)
        override val lastDay: LocalDate get() = month.atEndOfMonth()
        override val anchor: LocalDate get() = firstDay
    }

    /** One day shown as agenda list (AN-05, AN-19). */
    data class Day(val date: LocalDate) : Period {
        override val firstDay: LocalDate get() = date
        override val lastDay: LocalDate get() = date
        override val anchor: LocalDate get() = date
    }
}
