package de.lulurobb.nckalender.model.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** The defaults are the assumptions of architektur.md 10.2 and ANFORDERUNGEN.md ES-01 to ES-06. */
class AppSettingsTest {

    @Test
    fun `defaults follow section 10_2 of the plan`() {
        val settings = AppSettings()
        assertEquals(WeekStart.MONDAY, settings.weekStart)
        assertEquals(true, settings.showWeekNumbers)
        assertEquals(60, settings.defaultDurationMinutes)
        assertEquals(DefaultTimedReminder.MINUTES_15, settings.defaultTimedReminder)
        assertEquals(DefaultAllDayReminder.DAY_BEFORE_18, settings.defaultAllDayReminder)
        assertEquals(ThemeMode.SYSTEM, settings.themeMode)
        assertEquals(SyncInterval.HOUR_1, settings.syncInterval)
        assertEquals(CalendarView.WORK_WEEK, settings.lastView)
        assertEquals(60, settings.hourHeightDp)
        assertNull(settings.lastUpdateCheckAt)
        assertEquals(false, settings.wipeNoticePending)
        assertEquals(false, settings.teardownPending)
        assertEquals(false, settings.revokeFailedNoticePending)
        assertEquals(AccentSource.NEXTCLOUD, settings.accentSource)
    }

    @Test
    fun `choices match the requirements`() {
        assertEquals(listOf("MONDAY", "SATURDAY", "SUNDAY"), WeekStart.entries.map { it.name })
        assertEquals(listOf("MIN_15", "HOUR_1", "MANUAL"), SyncInterval.entries.map { it.name })
        assertEquals(
            listOf("NONE", "AT_START", "MINUTES_5", "MINUTES_10", "MINUTES_15", "MINUTES_30", "HOUR_1", "DAY_1"),
            DefaultTimedReminder.entries.map { it.name },
        )
        assertEquals(listOf("NONE", "SAME_DAY_9", "DAY_BEFORE_9", "DAY_BEFORE_18"), DefaultAllDayReminder.entries.map { it.name })
        assertEquals(listOf("SYSTEM", "LIGHT", "DARK"), ThemeMode.entries.map { it.name })
        assertEquals(listOf("NEXTCLOUD", "WALLPAPER", "DEFAULT"), AccentSource.entries.map { it.name })
    }

    @Test
    fun `persisted views have no day view`() {
        assertEquals(listOf("WORK_WEEK", "WEEK", "MONTH"), CalendarView.entries.map { it.name })
    }

    @Test
    fun `copy changes only the named field`() {
        val base = AppSettings()
        val changed = base.copy(syncInterval = SyncInterval.MANUAL)
        assertNotEquals(base, changed)
        assertEquals(base, changed.copy(syncInterval = SyncInterval.HOUR_1))
    }
}
