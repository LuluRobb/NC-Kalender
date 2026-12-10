package de.lulurobb.nckalender.viewlogic.period

import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.date
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class IsoWeeksTest {

    @Test
    fun `ISO week numbers around the turn of the year`() {
        assertEquals(53, IsoWeeks.weekNumber(date(2026, 12, 28)))
        assertEquals(53, IsoWeeks.weekNumber(date(2027, 1, 1)))
        assertEquals(53, IsoWeeks.weekNumber(date(2027, 1, 3)))
        assertEquals(1, IsoWeeks.weekNumber(date(2027, 1, 4)))
        assertEquals(1, IsoWeeks.weekNumber(date(2024, 12, 30)))
        assertEquals(1, IsoWeeks.weekNumber(date(2025, 12, 29)))
        assertEquals(50, IsoWeeks.weekNumber(date(2026, 12, 9)))
    }

    @Test
    fun `AN-09 a week starting on Saturday carries the number of its Monday`() {
        // Saturday 26 Dec 2026 to Friday 1 Jan 2027, Monday is 28 Dec in KW 53
        val week = Periods.of(CalendarView.WEEK, date(2026, 12, 30), WeekStart.SATURDAY)
        assertEquals(date(2026, 12, 26), week.firstDay)
        assertEquals(53, IsoWeeks.weekNumberOf(week.days))
        // Saturday 2 Jan 2027 to Friday 8 Jan, Monday 4 Jan is KW 1
        val next = Periods.shifted(week, 1)
        assertEquals(1, IsoWeeks.weekNumberOf(next.days))
    }

    @Test
    fun `AN-09 a week starting on Sunday carries the number of its Monday`() {
        // Sunday 3 Jan 2027 itself is in KW 53, the week shows KW 1 because Monday 4 Jan is KW 1
        val week = Periods.of(CalendarView.WEEK, date(2027, 1, 6), WeekStart.SUNDAY)
        assertEquals(date(2027, 1, 3), week.firstDay)
        assertEquals(53, IsoWeeks.weekNumber(week.firstDay))
        assertEquals(1, IsoWeeks.weekNumberOf(week.days))
    }

    @Test
    fun `week number of a run without Monday uses the first day and an empty run is rejected`() {
        assertEquals(50, IsoWeeks.weekNumberOf(listOf(date(2026, 12, 9))))
        assertFailsWith<IllegalArgumentException> { IsoWeeks.weekNumberOf(emptyList()) }
    }

    @Test
    fun `AN-17 title of a week inside one month`() {
        val title = PeriodTitle.of(Periods.of(CalendarView.WORK_WEEK, date(2026, 12, 9), WeekStart.MONDAY), showWeekNumbers = true)
        assertEquals(PeriodTitle(YearMonth.of(2026, 12), YearMonth.of(2026, 12), 50), title)
        assertEquals(false, title.spansTwoMonths)
    }

    @Test
    fun `AN-17 title of a week across two months shows both and the year of the last`() {
        val title = PeriodTitle.of(Period.Week(date(2026, 12, 28)), showWeekNumbers = true)
        assertEquals(YearMonth.of(2026, 12), title.first)
        assertEquals(YearMonth.of(2027, 1), title.last)
        assertEquals(53, title.weekNumber)
        assertEquals(true, title.spansTwoMonths)
    }

    @Test
    fun `ES-03 week number is left out when switched off and for month and day`() {
        assertNull(PeriodTitle.of(Period.Week(date(2026, 12, 7)), showWeekNumbers = false).weekNumber)
        assertNull(PeriodTitle.of(Period.Month(YearMonth.of(2026, 12)), showWeekNumbers = true).weekNumber)
        assertNull(PeriodTitle.of(Period.Day(date(2026, 12, 9)), showWeekNumbers = true).weekNumber)
        assertEquals(YearMonth.of(2026, 12), PeriodTitle.of(Period.Day(date(2026, 12, 9)), true).first)
    }
}
