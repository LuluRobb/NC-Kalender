package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.period.Period
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals

class CalendarModeTest {

    private val wednesday = LocalDate.of(2026, 12, 9)

    @Test
    fun `the work week starts on the Monday whatever the week start is`() {
        assertEquals(
            CalendarMode.WorkWeek(LocalDate.of(2026, 12, 7)),
            CalendarMode.initial(CalendarView.WORK_WEEK, wednesday, WeekStart.SUNDAY),
        )
    }

    @Test
    fun `the week starts on the configured day`() {
        assertEquals(CalendarMode.Week(LocalDate.of(2026, 12, 7)), CalendarMode.initial(CalendarView.WEEK, wednesday, WeekStart.MONDAY))
        assertEquals(CalendarMode.Week(LocalDate.of(2026, 12, 6)), CalendarMode.initial(CalendarView.WEEK, wednesday, WeekStart.SUNDAY))
        assertEquals(CalendarMode.Week(LocalDate.of(2026, 12, 5)), CalendarMode.initial(CalendarView.WEEK, wednesday, WeekStart.SATURDAY))
    }

    @Test
    fun `the month starts without a selected day`() {
        assertEquals(CalendarMode.Month(YearMonth.of(2026, 12), null), CalendarMode.initial(CalendarView.MONTH, wednesday, WeekStart.MONDAY))
    }

    @Test
    fun `leaving the day view selects the day in its month`() {
        assertEquals(
            CalendarMode.Month(YearMonth.of(2026, 12), wednesday),
            CalendarMode.leaveDay(CalendarMode.Day(wednesday)),
        )
    }

    @Test
    fun `the day view is persisted as the month`() {
        assertEquals(CalendarView.MONTH, CalendarMode.Day(wednesday).persistedView)
        assertEquals(CalendarView.MONTH, CalendarMode.Month(YearMonth.of(2026, 12), null).persistedView)
        assertEquals(CalendarView.WEEK, CalendarMode.Week(wednesday).persistedView)
        assertEquals(CalendarView.WORK_WEEK, CalendarMode.WorkWeek(wednesday).persistedView)
    }

    @Test
    fun `modes and periods convert both ways`() {
        val modes = listOf(
            CalendarMode.WorkWeek(LocalDate.of(2026, 12, 7)),
            CalendarMode.Week(LocalDate.of(2026, 12, 5)),
            CalendarMode.Month(YearMonth.of(2026, 12), wednesday),
            CalendarMode.Day(wednesday),
        )
        for (mode in modes) {
            val selected = (mode as? CalendarMode.Month)?.selected
            assertEquals(mode, CalendarMode.fromPeriod(mode.period, selected))
        }
        assertEquals(Period.Day(wednesday), CalendarMode.Day(wednesday).period)
    }
}
