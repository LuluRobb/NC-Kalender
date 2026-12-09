package de.lulurobb.nckalender.viewlogic.period

import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.date
import java.time.LocalDateTime
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NewEventDefaultsTest {

    private val workWeek = Period.WorkWeek(date(2026, 12, 7))
    private val nextWeek = Period.WorkWeek(date(2026, 12, 14))
    private val month = Period.Month(YearMonth.of(2026, 12))
    private val today = date(2026, 12, 9)

    @Test
    fun `GE-08 plus button day follows the view`() {
        assertEquals(date(2026, 12, 15), NewEventDefaults.plusButtonDay(month, date(2026, 12, 15), today))
        assertEquals(today, NewEventDefaults.plusButtonDay(month, null, today))
        assertEquals(date(2026, 12, 20), NewEventDefaults.plusButtonDay(Period.Day(date(2026, 12, 20)), null, today))
        assertEquals(today, NewEventDefaults.plusButtonDay(workWeek, null, today))
        assertEquals(date(2026, 12, 14), NewEventDefaults.plusButtonDay(nextWeek, null, today))
        val week = Periods.of(CalendarView.WEEK, date(2026, 12, 15), WeekStart.SATURDAY)
        assertEquals(date(2026, 12, 12), NewEventDefaults.plusButtonDay(week, null, today))
    }

    @Test
    fun `GE-08 start is the next full hour with the default duration`() {
        val times = NewEventDefaults.plusButton(today, LocalDateTime.of(2026, 12, 9, 10, 15), 60)
        assertEquals(LocalDateTime.of(2026, 12, 9, 11, 0), times.start)
        assertEquals(LocalDateTime.of(2026, 12, 9, 12, 0), times.end)
        assertFalse(times.allDay)
        val long = NewEventDefaults.plusButton(today, LocalDateTime.of(2026, 12, 9, 10, 15), 90)
        assertEquals(LocalDateTime.of(2026, 12, 9, 12, 30), long.end)
    }

    @Test
    fun `GE-08 today at 23 30 starts at midnight of the next day`() {
        val times = NewEventDefaults.plusButton(today, LocalDateTime.of(2026, 12, 9, 23, 30), 60)
        assertEquals(LocalDateTime.of(2026, 12, 10, 0, 0), times.start)
        assertEquals(LocalDateTime.of(2026, 12, 10, 1, 0), times.end)
    }

    @Test
    fun `GE-08 another day at 23 30 starts at 23 00 of that day`() {
        val times = NewEventDefaults.plusButton(date(2026, 12, 15), LocalDateTime.of(2026, 12, 9, 23, 30), 60)
        assertEquals(LocalDateTime.of(2026, 12, 15, 23, 0), times.start)
        assertEquals(LocalDateTime.of(2026, 12, 16, 0, 0), times.end)
    }

    @Test
    fun `GE-08 the combined function takes the day from the view`() {
        val times = NewEventDefaults.plusButton(month, date(2026, 12, 15), LocalDateTime.of(2026, 12, 9, 8, 0), 30)
        assertEquals(LocalDateTime.of(2026, 12, 15, 9, 0), times.start)
        assertEquals(LocalDateTime.of(2026, 12, 15, 9, 30), times.end)
    }

    @Test
    fun `GE-15 a point on the axis starts at the quarter hour below it`() {
        val times = NewEventDefaults.atMinute(today, 10 * 60 + 29, 60)
        assertEquals(LocalDateTime.of(2026, 12, 9, 10, 15), times.start)
        assertEquals(LocalDateTime.of(2026, 12, 9, 11, 15), times.end)
    }

    @Test
    fun `GE-15 a point late in the day ends at 23 59 at the latest`() {
        val times = NewEventDefaults.atMinute(today, 23 * 60 + 50, 60)
        assertEquals(LocalDateTime.of(2026, 12, 9, 23, 45), times.start)
        assertEquals(LocalDateTime.of(2026, 12, 9, 23, 59), times.end)
        assertEquals(LocalDateTime.of(2026, 12, 9, 0, 0), NewEventDefaults.atMinute(today, -5, 15).start)
    }

    @Test
    fun `GE-07 dragging days in the month gives an all-day range in either direction`() {
        val times = NewEventDefaults.allDayRange(date(2026, 12, 12), date(2026, 12, 10))
        assertTrue(times.allDay)
        assertEquals(date(2026, 12, 10), times.start.toLocalDate())
        assertEquals(date(2026, 12, 12), times.end.toLocalDate())
    }
}
