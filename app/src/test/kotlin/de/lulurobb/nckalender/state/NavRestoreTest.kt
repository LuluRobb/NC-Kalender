package de.lulurobb.nckalender.state

import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The tab and calendar mode that survive process death (9.2). */
class NavRestoreTest {

    private val day = LocalDate.of(2026, 12, 9)

    private val modes = listOf(
        CalendarMode.WorkWeek(LocalDate.of(2026, 12, 7)),
        CalendarMode.Week(LocalDate.of(2026, 12, 5)),
        CalendarMode.Month(YearMonth.of(2026, 12), null),
        CalendarMode.Month(YearMonth.of(2026, 12), day),
        CalendarMode.Day(day),
    )

    @Test
    fun `every calendar mode survives the round trip`() {
        for (mode in modes) assertEquals(mode, NavRestore.decodeMode(NavRestore.encodeMode(mode)), mode.toString())
    }

    @Test
    fun `unreadable modes give null`() {
        assertNull(NavRestore.decodeMode(null))
        assertNull(NavRestore.decodeMode(""))
        assertNull(NavRestore.decodeMode("X|2026-12-09"))
        assertNull(NavRestore.decodeMode("D|not-a-date"))
        assertNull(NavRestore.decodeMode("D"))
        assertNull(NavRestore.decodeMode("M|2026-13|"))
    }

    @Test
    fun `tabs round trip, the search tab and unknown names give the calendar tab`() {
        assertEquals(MainTab.SETTINGS, NavRestore.decodeTab(NavRestore.encodeTab(MainTab.SETTINGS)))
        assertEquals(MainTab.CALENDAR, NavRestore.decodeTab(NavRestore.encodeTab(MainTab.CALENDAR)))
        assertEquals(MainTab.CALENDAR, NavRestore.decodeTab(NavRestore.encodeTab(MainTab.SEARCH)))
        assertEquals(MainTab.CALENDAR, NavRestore.decodeTab(null))
        assertEquals(MainTab.CALENDAR, NavRestore.decodeTab("OTHER"))
    }

    @Test
    fun `restore combines both stored values`() {
        val restored = NavRestore.restore("SETTINGS", NavRestore.encodeMode(CalendarMode.Day(day)))
        assertEquals(RestoredNavigation(MainTab.SETTINGS, CalendarMode.Day(day)), restored)
        assertEquals(RestoredNavigation(MainTab.CALENDAR, null), NavRestore.restore(null, null))
    }
}
