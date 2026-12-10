package de.lulurobb.nckalender.viewlogic.period

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.IsoFields

/** Calendar week numbers (KW) after ISO 8601 (AN-09). */
object IsoWeeks {

    /** ISO week number 1..53 of [date]. */
    fun weekNumber(date: LocalDate): Int = date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)

    /**
     * Week number shown for a run of [days]: the ISO week of the Monday among them. Weeks that start on
     * Saturday or Sunday therefore carry the number of the Monday of that week (AN-09, 9.6). Without a Monday
     * (fewer than seven days) the first day decides.
     */
    fun weekNumberOf(days: List<LocalDate>): Int {
        require(days.isNotEmpty()) { "no days" }
        val monday = days.firstOrNull { it.dayOfWeek == DayOfWeek.MONDAY } ?: days.first()
        return weekNumber(monday)
    }
}
