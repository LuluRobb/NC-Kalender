package de.lulurobb.nckalender.viewlogic.period

import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.date
import java.time.DayOfWeek
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MonthGridTest {

    @Test
    fun `AN-04 December 2026 with Monday start has five rows and the KW column`() {
        val grid = MonthGrid.of(YearMonth.of(2026, 12), WeekStart.MONDAY)
        assertEquals(5, grid.rows)
        assertEquals(date(2026, 11, 30), grid.firstDay)
        assertEquals(date(2027, 1, 3), grid.lastDay)
        assertEquals(listOf(49, 50, 51, 52, 53), grid.weeks.map { it.isoWeek })
        assertEquals(DayOfWeek.MONDAY, grid.weekdays.first())
        assertTrue(grid.isInMonth(date(2026, 12, 1)))
        assertFalse(grid.isInMonth(date(2026, 11, 30)))
    }

    @Test
    fun `a month can need six rows`() {
        // 1 Aug 2026 is a Saturday, 31 Aug a Monday
        val grid = MonthGrid.of(YearMonth.of(2026, 8), WeekStart.MONDAY)
        assertEquals(6, grid.rows)
        assertEquals(date(2026, 7, 27), grid.firstDay)
        assertEquals(date(2026, 9, 6), grid.lastDay)
    }

    @Test
    fun `a month can need only four rows`() {
        // February 2027 starts on a Monday and has 28 days
        val grid = MonthGrid.of(YearMonth.of(2027, 2), WeekStart.MONDAY)
        assertEquals(4, grid.rows)
        assertEquals(date(2027, 2, 1), grid.firstDay)
        assertEquals(date(2027, 2, 28), grid.lastDay)
    }

    @Test
    fun `the week start changes the grid and the KW is that of the Monday in the row`() {
        val sunday = MonthGrid.of(YearMonth.of(2027, 1), WeekStart.SUNDAY)
        assertEquals(date(2026, 12, 27), sunday.firstDay)
        assertEquals(DayOfWeek.SUNDAY, sunday.weekdays.first())
        // first row Sun 27 Dec to Sat 2 Jan: Monday 28 Dec is KW 53; second row Sun 3 Jan to Sat 9 Jan: Monday 4 Jan is KW 1
        assertEquals(listOf(53, 1), sunday.weeks.take(2).map { it.isoWeek })

        val saturday = MonthGrid.of(YearMonth.of(2027, 1), WeekStart.SATURDAY)
        assertEquals(date(2026, 12, 26), saturday.firstDay)
        assertEquals(53, saturday.weeks.first().isoWeek)
        assertEquals(DayOfWeek.SATURDAY, saturday.weekdays.first())
    }

    @Test
    fun `every row has seven consecutive days`() {
        val grid = MonthGrid.of(YearMonth.of(2026, 12), WeekStart.SUNDAY)
        val all = grid.weeks.flatMap { it.days }
        assertEquals(grid.rows * 7, all.size)
        all.zipWithNext().forEach { (a, b) -> assertEquals(a.plusDays(1), b) }
    }
}
