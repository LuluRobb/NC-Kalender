package de.lulurobb.nckalender.state

import java.time.DateTimeException
import java.time.LocalDate
import java.time.YearMonth

/**
 * The part of the navigation state that survives process death (9.2): the selected tab and the calendar mode. The
 * stack of sub screens, overlays and the first-run permission page are not restored.
 */
data class RestoredNavigation(val tab: MainTab, val calendarMode: CalendarMode?)

/** Encodes [RestoredNavigation] as plain strings for a `SavedStateHandle` (no Parcelable needed) and decodes them. */
object NavRestore {
    const val KEY_TAB = "nck_tab"
    const val KEY_MODE = "nck_calendar_mode"

    fun encodeTab(tab: MainTab): String = tab.name

    /** The tab for [stored]; null, an unknown name and the search tab give the calendar tab. */
    fun decodeTab(stored: String?): MainTab =
        MainTab.entries.firstOrNull { it.name == stored }?.takeIf { it != MainTab.SEARCH } ?: MainTab.CALENDAR

    fun encodeMode(mode: CalendarMode): String = when (mode) {
        is CalendarMode.WorkWeek -> "WW|${mode.monday}"
        is CalendarMode.Week -> "W|${mode.start}"
        is CalendarMode.Month -> "M|${mode.month}|${mode.selected ?: ""}"
        is CalendarMode.Day -> "D|${mode.date}"
    }

    /** The mode for [stored], or null when it is missing or not readable. */
    fun decodeMode(stored: String?): CalendarMode? {
        val parts = stored?.split('|') ?: return null
        return try {
            when (parts[0]) {
                "WW" -> CalendarMode.WorkWeek(LocalDate.parse(parts[1]))
                "W" -> CalendarMode.Week(LocalDate.parse(parts[1]))
                "M" -> CalendarMode.Month(YearMonth.parse(parts[1]), parts.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let(LocalDate::parse))
                "D" -> CalendarMode.Day(LocalDate.parse(parts[1]))
                else -> null
            }
        } catch (_: DateTimeException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }
    }

    fun restore(tab: String?, mode: String?): RestoredNavigation = RestoredNavigation(decodeTab(tab), decodeMode(mode))
}
