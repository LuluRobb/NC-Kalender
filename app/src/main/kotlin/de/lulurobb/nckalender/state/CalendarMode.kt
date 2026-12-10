package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.period.Period
import de.lulurobb.nckalender.viewlogic.period.Periods
import java.time.LocalDate
import java.time.YearMonth

/**
 * UI state of the calendar tab (9.2). The persisted `AppSettings.lastView` ([CalendarView]) has no day view: the
 * day view is a state of the calendar view, not a stack entry (AN-05).
 */
sealed interface CalendarMode {
    data class WorkWeek(val monday: LocalDate) : CalendarMode
    data class Week(val start: LocalDate) : CalendarMode
    data class Month(val month: YearMonth, val selected: LocalDate?) : CalendarMode
    data class Day(val date: LocalDate) : CalendarMode

    /** The period of `:viewlogic` for this mode. */
    val period: Period
        get() = when (this) {
            is WorkWeek -> Period.WorkWeek(monday)
            is Week -> Period.Week(start)
            is Month -> Period.Month(month)
            is Day -> Period.Day(date)
        }

    /** The persisted view for this mode; the day view is stored as the month (AN-06). */
    val persistedView: CalendarView
        get() = when (this) {
            is WorkWeek -> CalendarView.WORK_WEEK
            is Week -> CalendarView.WEEK
            is Month, is Day -> CalendarView.MONTH
        }

    companion object {
        /** The mode for the persisted [view] that contains [today] (start of the app, AN-06). */
        fun initial(view: CalendarView, today: LocalDate, weekStart: WeekStart): CalendarMode =
            fromPeriod(Periods.of(view, today, weekStart), selected = null)

        /** The mode for [period]; [selected] is only used by the month. */
        fun fromPeriod(period: Period, selected: LocalDate?): CalendarMode = when (period) {
            is Period.WorkWeek -> WorkWeek(period.monday)
            is Period.Week -> Week(period.start)
            is Period.Month -> Month(period.month, selected)
            is Period.Day -> Day(period.date)
        }

        /** Back arrow in the day view (AN-05): the month of the shown day with that day selected. */
        fun leaveDay(day: Day): Month = Month(YearMonth.from(day.date), day.date)
    }
}
