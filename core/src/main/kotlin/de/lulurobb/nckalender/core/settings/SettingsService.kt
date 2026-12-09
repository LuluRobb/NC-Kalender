package de.lulurobb.nckalender.core.settings

import de.lulurobb.nckalender.core.sync.NoOpSyncScheduler
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.model.settings.WeekStart
import kotlinx.coroutines.flow.StateFlow
import java.time.Duration

/**
 * The settings of the app (ES-01 to ES-06) over a [SettingsStore]. Offers one typed setter per value, keeps
 * the values inside their allowed range and passes a changed sync interval on to the [SyncScheduler] (SY-06).
 *
 * Settings are device local and offline; nothing here touches the server.
 */
class SettingsService(
    private val store: SettingsStore,
    private val syncScheduler: SyncScheduler = NoOpSyncScheduler,
) {
    /** The current settings, as the UI observes them. */
    val settings: StateFlow<AppSettings> get() = store.settings

    /** ES-02. */
    fun setWeekStart(value: WeekStart) = store.update { it.copy(weekStart = value) }

    /** ES-03. */
    fun setShowWeekNumbers(value: Boolean) = store.update { it.copy(showWeekNumbers = value) }

    /**
     * ES-04.
     * @throws IllegalArgumentException when [minutes] is not one of [ALLOWED_DURATIONS_MINUTES].
     */
    fun setDefaultDurationMinutes(minutes: Int) {
        require(minutes in ALLOWED_DURATIONS_MINUTES) { "Default duration $minutes is not one of $ALLOWED_DURATIONS_MINUTES" }
        store.update { it.copy(defaultDurationMinutes = minutes) }
    }

    /** ES-05. */
    fun setDefaultTimedReminder(value: DefaultTimedReminder) = store.update { it.copy(defaultTimedReminder = value) }

    /** ES-06. */
    fun setDefaultAllDayReminder(value: DefaultAllDayReminder) = store.update { it.copy(defaultAllDayReminder = value) }

    /** DA-02. */
    fun setThemeMode(value: ThemeMode) = store.update { it.copy(themeMode = value) }

    /** SY-06: stores the interval and reschedules the background sync. */
    fun setSyncInterval(value: SyncInterval) {
        store.update { it.copy(syncInterval = value) }
        syncScheduler.setInterval(value)
    }

    /** Hands the stored interval to the scheduler again, e.g. at app start (SY-06). */
    fun applySyncInterval() = syncScheduler.setInterval(store.settings.value.syncInterval)

    /** AN-06. The day view is stored as month (see [CalendarView]). */
    fun setLastView(value: CalendarView) = store.update { it.copy(lastView = value) }

    /** AN-08: values outside [MIN_HOUR_HEIGHT_DP]..[MAX_HOUR_HEIGHT_DP] are moved to the nearest limit (pinch input). */
    fun setHourHeightDp(value: Int) =
        store.update { it.copy(hourHeightDp = value.coerceIn(MIN_HOUR_HEIGHT_DP, MAX_HOUR_HEIGHT_DP)) }

    /** GE-02: the "tap to create" hint was seen once, never shown again. */
    fun markDraftHintDone() = store.update { it.copy(draftHintDone = true) }

    /** UP-01, epoch milliseconds, null = never checked. */
    fun setLastUpdateCheckAt(epochMillis: Long?) = store.update { it.copy(lastUpdateCheckAt = epochMillis) }

    /** 7.2: set after a remote wipe, cleared when the user has been told. */
    fun setWipeNoticePending(value: Boolean) = store.update { it.copy(wipeNoticePending = value) }

    /** The default duration of a new event (ES-04, GE-02, GE-08). */
    fun defaultDuration(): Duration = Duration.ofMinutes(store.settings.value.defaultDurationMinutes.toLong())

    companion object {
        /** ES-04. */
        val ALLOWED_DURATIONS_MINUTES: List<Int> = listOf(15, 30, 45, 60, 90, 120)

        /** AN-08. */
        const val MIN_HOUR_HEIGHT_DP: Int = 14

        /** AN-08. */
        const val MAX_HOUR_HEIGHT_DP: Int = 160
    }
}
