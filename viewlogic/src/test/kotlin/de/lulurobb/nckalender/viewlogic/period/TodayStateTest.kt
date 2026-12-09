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

class TodayStateTest {

    private val today = date(2026, 12, 9)

    @Test
    fun `GE-11 today button is highlighted only when today is not visible`() {
        val here = TodayState.of(Period.Week(date(2026, 12, 7)), today)
        assertTrue(here.todayVisible)
        assertFalse(here.highlighted)
        assertEquals(TodayAction.SCROLL_TO_NOW, here.action)

        val away = TodayState.of(Period.Week(date(2026, 12, 14)), today)
        assertTrue(away.highlighted)
        assertEquals(TodayAction.GO_TO_TODAY, away.action)
    }

    @Test
    fun `GE-11 today in a weekend is not visible in the work week`() {
        assertFalse(TodayState.of(Period.WorkWeek(date(2026, 12, 7)), date(2026, 12, 12)).todayVisible)
        assertTrue(TodayState.of(Period.Week(date(2026, 12, 7)), date(2026, 12, 12)).todayVisible)
    }

    @Test
    fun `GE-11 month and day views`() {
        assertTrue(TodayState.of(Period.Month(YearMonth.of(2026, 12)), today).todayVisible)
        assertFalse(TodayState.of(Period.Month(YearMonth.of(2027, 1)), today).todayVisible)
        assertTrue(TodayState.of(Period.Day(today), today).todayVisible)
        assertFalse(TodayState.of(Period.Day(date(2026, 12, 10)), today).todayVisible)
    }
}
