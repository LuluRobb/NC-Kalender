package de.lulurobb.nckalender.viewlogic.period

import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.WeekStart
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** A period plus the selected day of the month view (GE-05); the selection is only used by [Period.Month]. */
data class PeriodSelection(val period: Period, val selected: LocalDate?)

/**
 * Construction and navigation of periods (AN-01 to AN-05, GE-10, GE-11). All functions are pure: "today" and
 * the week start come in as parameters.
 */
object Periods {

    /** The first day of the week that contains [date] for the given week start (ES-02). */
    fun weekStartOf(date: LocalDate, weekStart: WeekStart): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(weekStart.firstDayOfWeek))

    /** The Monday of the ISO week that contains [date], independent of the week start (AN-02). */
    fun mondayOf(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** The period of a persisted main view that contains [date]. */
    fun of(view: CalendarView, date: LocalDate, weekStart: WeekStart): Period = when (view) {
        CalendarView.WORK_WEEK -> Period.WorkWeek(mondayOf(date))
        CalendarView.WEEK -> Period.Week(weekStartOf(date, weekStart))
        CalendarView.MONTH -> Period.Month(YearMonth.from(date))
    }

    /**
     * The period of the same kind that contains [date]; used when the week start setting changes (the week is
     * then rebuilt from its anchor) and for "Heute".
     */
    fun sameKind(period: Period, date: LocalDate, weekStart: WeekStart): Period = when (period) {
        is Period.WorkWeek -> of(CalendarView.WORK_WEEK, date, weekStart)
        is Period.Week -> of(CalendarView.WEEK, date, weekStart)
        is Period.Month -> of(CalendarView.MONTH, date, weekStart)
        is Period.Day -> Period.Day(date)
    }

    /** The neighbouring period, [delta] periods away (GE-10): weeks by 7 days, months by one, the day by one. */
    fun shifted(period: Period, delta: Int): Period = when (period) {
        is Period.WorkWeek -> Period.WorkWeek(period.monday.plusWeeks(delta.toLong()))
        is Period.Week -> Period.Week(period.start.plusWeeks(delta.toLong()))
        is Period.Month -> Period.Month(period.month.plusMonths(delta.toLong()))
        is Period.Day -> Period.Day(period.date.plusDays(delta.toLong()))
    }

    /** Whether [date] lies in [period]. For the month view that is the month itself, not the dimmed grid cells. */
    fun contains(period: Period, date: LocalDate): Boolean = !date.isBefore(period.firstDay) && !date.isAfter(period.lastDay)

    /** The days to query for [period]: for the month the whole grid including the dimmed days (AN-04). */
    fun dataSpan(period: Period, weekStart: WeekStart): DateSpan = when (period) {
        is Period.Month -> MonthGrid.of(period.month, weekStart).span
        else -> DateSpan(period.firstDay, period.lastDay.plusDays(1))
    }

    /** The visible day columns of a week type or the single day; empty for the month (use [MonthGrid]). */
    fun visibleDays(period: Period): List<LocalDate> = when (period) {
        is Period.Month -> emptyList()
        else -> period.days
    }

    /**
     * Swipe or paging by [delta] periods (GE-10). In the month view the selected day is dropped when it is not
     * in the new month; in the day view the shown day is the selected one (AN-05).
     */
    fun page(current: Period, selected: LocalDate?, delta: Int): PeriodSelection {
        val next = shifted(current, delta)
        return when (next) {
            is Period.Month -> PeriodSelection(next, selected?.takeIf { contains(next, it) })
            is Period.Day -> PeriodSelection(next, next.date)
            else -> PeriodSelection(next, selected)
        }
    }

    /**
     * Change of the main view through the switcher (AN-01) or from the day view (AN-05). The new period is the
     * one that contains the anchor of the old one; from the month the selected day is used, else today when it
     * lies in the month, else the first of the month. The day view selects its day in the month.
     * Choosing the view that is already shown changes nothing.
     */
    fun switchView(
        current: Period,
        selected: LocalDate?,
        target: CalendarView,
        today: LocalDate,
        weekStart: WeekStart,
    ): PeriodSelection {
        val same = when (target) {
            CalendarView.WORK_WEEK -> current is Period.WorkWeek
            CalendarView.WEEK -> current is Period.Week
            CalendarView.MONTH -> current is Period.Month
        }
        if (same) return PeriodSelection(current, selected)
        return when (target) {
            CalendarView.MONTH ->
                PeriodSelection(of(target, current.anchor, weekStart), (current as? Period.Day)?.date)
            else -> {
                val reference = when (current) {
                    is Period.Month -> selected ?: if (contains(current, today)) today else current.firstDay
                    else -> current.anchor
                }
                PeriodSelection(of(target, reference, weekStart), selected)
            }
        }
    }

    /** "Heute" (GE-11): the period of the same kind that contains [today]. */
    fun goToToday(current: Period, selected: LocalDate?, today: LocalDate, weekStart: WeekStart): PeriodSelection {
        val next = sameKind(current, today, weekStart)
        return when (next) {
            is Period.Month -> PeriodSelection(next, selected?.takeIf { contains(next, it) })
            is Period.Day -> PeriodSelection(next, today)
            else -> PeriodSelection(next, selected)
        }
    }

    /** Tap on the selected day with events in the month (GE-06): the day view with that day selected. */
    fun openDay(date: LocalDate): PeriodSelection = PeriodSelection(Period.Day(date), date)

    /** Back arrow, back gesture or Esc in the day view (AN-05): the month of the shown day with that day selected. */
    fun leaveDay(day: Period.Day): PeriodSelection =
        PeriodSelection(Period.Month(YearMonth.from(day.date)), day.date)
}
