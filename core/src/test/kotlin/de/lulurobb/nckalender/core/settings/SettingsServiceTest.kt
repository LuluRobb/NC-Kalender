package de.lulurobb.nckalender.core.settings

import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.model.sync.SyncTrigger
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SettingsServiceTest {

    private class RecordingScheduler : SyncScheduler {
        val intervals = mutableListOf<SyncInterval>()
        override fun requestSoon(trigger: SyncTrigger) = Unit
        override fun setInterval(interval: SyncInterval) {
            intervals += interval
        }
        override fun cancelAll() = Unit
    }

    private val store = InMemorySettingsStore()
    private val scheduler = RecordingScheduler()
    private val service = SettingsService(store, scheduler)

    @Test
    fun `ES-02 to ES-06 defaults are the documented ones`() {
        val s = service.settings.value
        assertEquals(WeekStart.MONDAY, s.weekStart)
        assertEquals(true, s.showWeekNumbers)
        assertEquals(60, s.defaultDurationMinutes)
        assertEquals(DefaultTimedReminder.MINUTES_15, s.defaultTimedReminder)
        assertEquals(DefaultAllDayReminder.DAY_BEFORE_18, s.defaultAllDayReminder)
        assertEquals(ThemeMode.SYSTEM, s.themeMode)
        assertEquals(SyncInterval.HOUR_1, s.syncInterval)
        assertEquals(CalendarView.WORK_WEEK, s.lastView)
    }

    @Test
    fun `ES-02 the week start can be changed`() {
        service.setWeekStart(WeekStart.SUNDAY)
        assertEquals(WeekStart.SUNDAY, service.settings.value.weekStart)
        service.setWeekStart(WeekStart.SATURDAY)
        assertEquals(WeekStart.SATURDAY, service.settings.value.weekStart)
    }

    @Test
    fun `ES-03 week numbers can be switched off`() {
        service.setShowWeekNumbers(false)
        assertEquals(false, service.settings.value.showWeekNumbers)
    }

    @Test
    fun `ES-04 only the listed durations are accepted`() {
        for (minutes in listOf(15, 30, 45, 60, 90, 120)) {
            service.setDefaultDurationMinutes(minutes)
            assertEquals(minutes, service.settings.value.defaultDurationMinutes)
            assertEquals(Duration.ofMinutes(minutes.toLong()), service.defaultDuration())
        }
        service.setDefaultDurationMinutes(45)
        assertFailsWith<IllegalArgumentException> { service.setDefaultDurationMinutes(50) }
        assertFailsWith<IllegalArgumentException> { service.setDefaultDurationMinutes(0) }
        assertEquals(45, service.settings.value.defaultDurationMinutes)
    }

    @Test
    fun `ES-05 and ES-06 default reminders are stored independently`() {
        service.setDefaultTimedReminder(DefaultTimedReminder.NONE)
        service.setDefaultAllDayReminder(DefaultAllDayReminder.SAME_DAY_9)
        val s = service.settings.value
        assertEquals(DefaultTimedReminder.NONE, s.defaultTimedReminder)
        assertEquals(DefaultAllDayReminder.SAME_DAY_9, s.defaultAllDayReminder)
    }

    @Test
    fun `SY-06 a new sync interval is stored and handed to the scheduler`() {
        service.setSyncInterval(SyncInterval.MIN_15)
        assertEquals(SyncInterval.MIN_15, service.settings.value.syncInterval)
        service.setSyncInterval(SyncInterval.MANUAL)
        assertEquals(listOf(SyncInterval.MIN_15, SyncInterval.MANUAL), scheduler.intervals)
    }

    @Test
    fun `applySyncInterval hands the stored interval to the scheduler again`() {
        store.update { it.copy(syncInterval = SyncInterval.MIN_15) }
        service.applySyncInterval()
        assertEquals(listOf(SyncInterval.MIN_15), scheduler.intervals)
    }

    @Test
    fun `AN-08 the hour height is kept between 14 and 160`() {
        service.setHourHeightDp(80)
        assertEquals(80, service.settings.value.hourHeightDp)
        service.setHourHeightDp(5)
        assertEquals(14, service.settings.value.hourHeightDp)
        service.setHourHeightDp(500)
        assertEquals(160, service.settings.value.hourHeightDp)
    }

    @Test
    fun `last view theme and one-time flags are stored`() {
        service.setLastView(CalendarView.MONTH)
        service.setThemeMode(ThemeMode.DARK)
        service.markDraftHintDone()
        service.setLastUpdateCheckAt(1_700_000_000_000)
        service.setWipeNoticePending(true)
        assertEquals(
            AppSettings(
                lastView = CalendarView.MONTH, themeMode = ThemeMode.DARK, draftHintDone = true,
                lastUpdateCheckAt = 1_700_000_000_000, wipeNoticePending = true,
            ),
            service.settings.value,
        )
        service.setWipeNoticePending(false)
        service.setLastUpdateCheckAt(null)
        assertEquals(false, service.settings.value.wipeNoticePending)
        assertEquals(null, service.settings.value.lastUpdateCheckAt)
    }

    @Test
    fun `a change leaves the other values untouched`() {
        service.setWeekStart(WeekStart.SUNDAY)
        service.setThemeMode(ThemeMode.LIGHT)
        service.setWeekStart(WeekStart.MONDAY)
        assertEquals(AppSettings(themeMode = ThemeMode.LIGHT), service.settings.value)
    }
}
