package de.lulurobb.nckalender.viewlogic.period

import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.date
import java.time.DayOfWeek
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PeriodsTest {

    @Test
    fun `AN-02 work week is Monday to Friday whatever the week start is`() {
        for (weekStart in WeekStart.entries) {
            val period = Periods.of(CalendarView.WORK_WEEK, date(2026, 12, 9), weekStart)
            assertEquals(Period.WorkWeek(date(2026, 12, 7)), period)
            assertEquals(
                listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
                period.days.map { it.dayOfWeek },
            )
        }
    }

    @Test
    fun `AN-02 a Sunday belongs to the work week that ends before it`() {
        val period = Periods.of(CalendarView.WORK_WEEK, date(2026, 12, 13), WeekStart.SUNDAY)
        assertEquals(date(2026, 12, 7), period.firstDay)
    }

    @Test
    fun `AN-03 week starts with the configured week start`() {
        assertEquals(date(2026, 12, 7), (Periods.of(CalendarView.WEEK, date(2026, 12, 9), WeekStart.MONDAY) as Period.Week).start)
        assertEquals(date(2026, 12, 5), (Periods.of(CalendarView.WEEK, date(2026, 12, 9), WeekStart.SATURDAY) as Period.Week).start)
        assertEquals(date(2026, 12, 6), (Periods.of(CalendarView.WEEK, date(2026, 12, 9), WeekStart.SUNDAY) as Period.Week).start)
        // the date itself is the week start: stays
        assertEquals(date(2026, 12, 5), (Periods.of(CalendarView.WEEK, date(2026, 12, 5), WeekStart.SATURDAY) as Period.Week).start)
        assertEquals(7, Periods.of(CalendarView.WEEK, date(2026, 12, 9), WeekStart.SUNDAY).days.size)
    }

    @Test
    fun `GE-10 neighbours shift weeks by seven days and months by one`() {
        assertEquals(Period.Week(date(2026, 12, 14)), Periods.shifted(Period.Week(date(2026, 12, 7)), 1))
        assertEquals(Period.WorkWeek(date(2026, 11, 30)), Periods.shifted(Period.WorkWeek(date(2026, 12, 7)), -1))
        assertEquals(Period.Month(YearMonth.of(2027, 1)), Periods.shifted(Period.Month(YearMonth.of(2026, 12)), 1))
        assertEquals(Period.Day(date(2026, 12, 31)), Periods.shifted(Period.Day(date(2027, 1, 1)), -1))
    }

    @Test
    fun `month paging drops a selected day outside the new month`() {
        val month = Period.Month(YearMonth.of(2026, 12))
        assertNull(Periods.page(month, date(2026, 12, 9), 1).selected)
        assertEquals(date(2026, 12, 9), Periods.page(month, date(2026, 12, 9), 0).selected)
    }

    @Test
    fun `AN-05 paging the day view selects the new day`() {
        val result = Periods.page(Period.Day(date(2026, 12, 9)), date(2026, 12, 9), 1)
        assertEquals(Period.Day(date(2026, 12, 10)), result.period)
        assertEquals(date(2026, 12, 10), result.selected)
    }

    @Test
    fun `AN-05 leaving the day view opens the month of the shown day with the day selected`() {
        val result = Periods.leaveDay(Period.Day(date(2027, 1, 1)))
        assertEquals(Period.Month(YearMonth.of(2027, 1)), result.period)
        assertEquals(date(2027, 1, 1), result.selected)
    }

    @Test
    fun `AN-05 the switcher from the day view shows the period that contains the day`() {
        val day = Period.Day(date(2026, 12, 9))
        val week = Periods.switchView(day, date(2026, 12, 9), CalendarView.WEEK, TODAY_FOR_TESTS, WeekStart.MONDAY)
        assertEquals(Period.Week(date(2026, 12, 7)), week.period)
        val work = Periods.switchView(day, date(2026, 12, 9), CalendarView.WORK_WEEK, TODAY_FOR_TESTS, WeekStart.MONDAY)
        assertEquals(Period.WorkWeek(date(2026, 12, 7)), work.period)
        val month = Periods.switchView(day, date(2026, 12, 9), CalendarView.MONTH, TODAY_FOR_TESTS, WeekStart.MONDAY)
        assertEquals(Period.Month(YearMonth.of(2026, 12)), month.period)
        assertEquals(date(2026, 12, 9), month.selected)
    }

    @Test
    fun `switching between week views keeps the anchor and does not change the same view`() {
        val week = Period.Week(date(2026, 12, 6)) // Sunday start
        val work = Periods.switchView(week, null, CalendarView.WORK_WEEK, TODAY_FOR_TESTS, WeekStart.SUNDAY)
        assertEquals(Period.WorkWeek(date(2026, 12, 7)), work.period)
        val back = Periods.switchView(work.period, null, CalendarView.WEEK, TODAY_FOR_TESTS, WeekStart.SUNDAY)
        assertEquals(week, back.period)
        assertEquals(week, Periods.switchView(week, null, CalendarView.WEEK, TODAY_FOR_TESTS, WeekStart.SUNDAY).period)
    }

    @Test
    fun `from the month the week view shows the selected day, else today, else the first of the month`() {
        val december = Period.Month(YearMonth.of(2026, 12))
        assertEquals(
            Period.Week(date(2026, 12, 14)),
            Periods.switchView(december, date(2026, 12, 15), CalendarView.WEEK, TODAY_FOR_TESTS, WeekStart.MONDAY).period,
        )
        assertEquals(
            Period.Week(date(2026, 12, 7)),
            Periods.switchView(december, null, CalendarView.WEEK, TODAY_FOR_TESTS, WeekStart.MONDAY).period,
        )
        val january = Period.Month(YearMonth.of(2027, 1))
        assertEquals(
            Period.Week(date(2026, 12, 28)),
            Periods.switchView(january, null, CalendarView.WEEK, TODAY_FOR_TESTS, WeekStart.MONDAY).period,
        )
    }

    @Test
    fun `from a week the month view shows the month of the middle day`() {
        // Monday 28 Dec to Sunday 3 Jan: the middle day is 31 Dec
        val week = Period.Week(date(2026, 12, 28))
        val result = Periods.switchView(week, null, CalendarView.MONTH, TODAY_FOR_TESTS, WeekStart.MONDAY)
        assertEquals(Period.Month(YearMonth.of(2026, 12)), result.period)
        assertNull(result.selected)
    }

    @Test
    fun `GE-11 today goes to the period of the same kind`() {
        assertEquals(
            Period.Week(date(2026, 12, 6)),
            Periods.goToToday(Period.Week(date(2026, 1, 4)), null, date(2026, 12, 9), WeekStart.SUNDAY).period,
        )
        assertEquals(
            Period.Month(YearMonth.of(2026, 12)),
            Periods.goToToday(Period.Month(YearMonth.of(2027, 3)), null, date(2026, 12, 9), WeekStart.MONDAY).period,
        )
        val day = Periods.goToToday(Period.Day(date(2026, 1, 1)), null, date(2026, 12, 9), WeekStart.MONDAY)
        assertEquals(Period.Day(date(2026, 12, 9)), day.period)
        assertEquals(date(2026, 12, 9), day.selected)
    }

    @Test
    fun `GE-06 opening a day selects it`() {
        assertEquals(PeriodSelection(Period.Day(date(2026, 12, 9)), date(2026, 12, 9)), Periods.openDay(date(2026, 12, 9)))
    }

    @Test
    fun `data span of the month covers the whole grid`() {
        val span = Periods.dataSpan(Period.Month(YearMonth.of(2026, 12)), WeekStart.MONDAY)
        assertEquals(date(2026, 11, 30), span.start)
        assertEquals(date(2027, 1, 4), span.endExclusive)
        assertEquals(35, span.dayCount)
        assertTrue(date(2027, 1, 3) in span)
        assertFalse(date(2027, 1, 4) in span)
        assertEquals(DateSpan(date(2026, 12, 9), date(2026, 12, 10)), Periods.dataSpan(Period.Day(date(2026, 12, 9)), WeekStart.MONDAY))
    }

    @Test
    fun `contains uses the month itself and not the dimmed grid days`() {
        val december = Period.Month(YearMonth.of(2026, 12))
        assertTrue(Periods.contains(december, date(2026, 12, 31)))
        assertFalse(Periods.contains(december, date(2026, 11, 30)))
    }

    private companion object {
        val TODAY_FOR_TESTS = date(2026, 12, 9)
    }
}
