package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.viewlogic.period.Period
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals

class CalendarPagerTest {

    private val monday = LocalDate.of(2026, 12, 7)

    @Test
    fun `paging forward and back gives opposite directions`() {
        assertEquals(1, pagingDirection(Period.WorkWeek(monday), Period.WorkWeek(monday.plusWeeks(1))))
        assertEquals(-1, pagingDirection(Period.WorkWeek(monday), Period.WorkWeek(monday.minusWeeks(1))))
        assertEquals(1, pagingDirection(Period.Month(YearMonth.of(2026, 12)), Period.Month(YearMonth.of(2027, 1))))
        assertEquals(-1, pagingDirection(Period.Day(monday), Period.Day(monday.minusDays(1))))
    }

    @Test
    fun `a change of the kind of period has no direction`() {
        assertEquals(0, pagingDirection(Period.WorkWeek(monday), Period.Week(monday)))
        assertEquals(0, pagingDirection(Period.Week(monday), Period.Month(YearMonth.of(2026, 12))))
        assertEquals(0, pagingDirection(Period.WorkWeek(monday), Period.WorkWeek(monday)))
    }
}
