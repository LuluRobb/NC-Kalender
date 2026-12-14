package de.lulurobb.nckalender.core.settings

import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.model.settings.AccentSource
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
    private val syncScheduler: SyncScheduler,
) {
    private val lock = Any()

    /** The current settings, as the UI observes them. */
    val settings: StateFlow<AppSettings> get() = store.settings

    /**
     * The one way to change settings; every typed setter goes through it, and so should a generic "update settings" call
     * of the UI. The result of [transform] is sanitised (the default duration snaps to the nearest allowed value, the hour
     * height is clamped) and a changed sync interval is handed to the [SyncScheduler]. Callers are serialised, so the stored
     * interval and the scheduler never disagree about which change came last.
     */
    fun update(transform: (AppSettings) -> AppSettings) {
        synchronized(lock) {
            val before = store.settings.value.syncInterval
            store.update { sanitize(transform(it)) }
            val after = store.settings.value.syncInterval
            if (after != before) syncScheduler.setInterval(after)
        }
    }

    /** ES-02. */
    fun setWeekStart(value: WeekStart) = update { it.copy(weekStart = value) }

    /** ES-03. */
    fun setShowWeekNumbers(value: Boolean) = update { it.copy(showWeekNumbers = value) }

    /**
     * ES-04.
     * @throws IllegalArgumentException when [minutes] is not one of [ALLOWED_DURATIONS_MINUTES].
     */
    fun setDefaultDurationMinutes(minutes: Int) {
        require(minutes in ALLOWED_DURATIONS_MINUTES) { "Default duration $minutes is not one of $ALLOWED_DURATIONS_MINUTES" }
        update { it.copy(defaultDurationMinutes = minutes) }
    }

    /** ES-05. */
    fun setDefaultTimedReminder(value: DefaultTimedReminder) = update { it.copy(defaultTimedReminder = value) }

    /** ES-06. */
    fun setDefaultAllDayReminder(value: DefaultAllDayReminder) = update { it.copy(defaultAllDayReminder = value) }

    /** DA-02. */
    fun setThemeMode(value: ThemeMode) = update { it.copy(themeMode = value) }

    /**
     * DA-07: where the accent color comes from (Nextcloud, wallpaper, standard). A device setting for all accounts; the
     * color of the server itself is cached per account by the [de.lulurobb.nckalender.core.theme.ServerThemeService].
     */
    fun setAccentSource(value: AccentSource) = update { it.copy(accentSource = value) }

    /** SY-06: stores the interval and reschedules the background sync. */
    fun setSyncInterval(value: SyncInterval) {
        update { it.copy(syncInterval = value) }
    }

    /** Hands the stored interval to the scheduler again, e.g. at app start (SY-06). Reads and calls under the same lock as [update], so a concurrent change cannot be overtaken. */
    fun applySyncInterval() {
        synchronized(lock) { syncScheduler.setInterval(store.settings.value.syncInterval) }
    }

    /** AN-06. The day view is stored as month (see [CalendarView]). */
    fun setLastView(value: CalendarView) = update { it.copy(lastView = value) }

    /** AN-08: values outside [MIN_HOUR_HEIGHT_DP]..[MAX_HOUR_HEIGHT_DP] are moved to the nearest limit (pinch input). */
    fun setHourHeightDp(value: Int) =
        update { it.copy(hourHeightDp = value.coerceIn(MIN_HOUR_HEIGHT_DP, MAX_HOUR_HEIGHT_DP)) }

    /** UP-01, epoch milliseconds, null = never checked. */
    fun setLastUpdateCheckAt(epochMillis: Long?) = update { it.copy(lastUpdateCheckAt = epochMillis) }

    /** 7.2: set after a remote wipe, cleared when the user has been told. */
    fun setWipeNoticePending(value: Boolean) = update { it.copy(wipeNoticePending = value) }

    /** KO-06, 7.11: a logout or remote wipe has started (true) or is finished (false). Set first and removed last by the account teardown. */
    fun setTeardownPending(value: Boolean) = update { it.copy(teardownPending = value) }

    /** KO-06: the app password could not be revoked at logout, set until the setup screen has told the user once. */
    fun setRevokeFailedNoticePending(value: Boolean) = update { it.copy(revokeFailedNoticePending = value) }

    /** The default duration of a new event (ES-04, GE-02, GE-08). */
    fun defaultDuration(): Duration = Duration.ofMinutes(store.settings.value.defaultDurationMinutes.toLong())

    private fun sanitize(value: AppSettings): AppSettings =
        value.copy(
            defaultDurationMinutes = ALLOWED_DURATIONS_MINUTES.minByOrNull { Math.abs(it - value.defaultDurationMinutes) } ?: 60,
            hourHeightDp = value.hourHeightDp.coerceIn(MIN_HOUR_HEIGHT_DP, MAX_HOUR_HEIGHT_DP),
        )

    companion object {
        /** ES-04. */
        val ALLOWED_DURATIONS_MINUTES: List<Int> = listOf(15, 30, 45, 60, 90, 120)

        /** AN-08. */
        const val MIN_HOUR_HEIGHT_DP: Int = 14

        /** AN-08. */
        const val MAX_HOUR_HEIGHT_DP: Int = 160
    }
}
