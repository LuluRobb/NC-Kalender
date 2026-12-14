package de.lulurobb.nckalender.platform.settings

import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.model.settings.WeekStart

/**
 * Mapping between [AppSettings] and the key-value pairs of the settings file (10.2, ES-01 to ES-06). Keys are
 * constants; enums are stored by name. Unknown or damaged stored values fall back to the default of [AppSettings] so
 * a file from another version never crashes the app.
 */
internal object SettingsMapping {
    const val VERSION_KEY = "version"
    const val VERSION = 1

    // The theme key is also read synchronously by the app before the first frame (ThemeBootstrap in :app).
    const val KEY_THEME_MODE = "theme_mode"
    const val KEY_ACCENT_SOURCE = "accent_source"
    const val KEY_WEEK_START = "week_start"
    const val KEY_SHOW_WEEK_NUMBERS = "show_week_numbers"
    const val KEY_DEFAULT_DURATION = "default_duration_minutes"
    const val KEY_DEFAULT_TIMED_REMINDER = "default_timed_reminder"
    const val KEY_DEFAULT_ALL_DAY_REMINDER = "default_all_day_reminder"
    const val KEY_SYNC_INTERVAL = "sync_interval"
    const val KEY_LAST_VIEW = "last_view"
    const val KEY_HOUR_HEIGHT = "hour_height_dp"
    const val KEY_LAST_UPDATE_CHECK = "last_update_check_at"
    const val KEY_WIPE_NOTICE_PENDING = "wipe_notice_pending"
    const val KEY_TEARDOWN_PENDING = "teardown_pending"
    const val KEY_REVOKE_FAILED_NOTICE_PENDING = "revoke_failed_notice_pending"
    const val KEY_PLACE_PAUSED_UNTIL = "place_paused_until"
    const val KEY_PLACE_PAUSE_MILLIS = "place_pause_millis"

    /** ES-04. */
    val DURATIONS: Set<Int> = setOf(15, 30, 45, 60, 90, 120)

    /** AN-08. */
    val HOUR_HEIGHT_RANGE: IntRange = 14..160

    /** The settings of a stored snapshot; every missing or invalid value is the default. */
    fun read(values: Map<String, Any?>): AppSettings {
        val d = AppSettings()
        return AppSettings(
            weekStart = enumOr(values[KEY_WEEK_START], d.weekStart),
            showWeekNumbers = values[KEY_SHOW_WEEK_NUMBERS] as? Boolean ?: d.showWeekNumbers,
            defaultDurationMinutes = (values[KEY_DEFAULT_DURATION] as? Int)?.takeIf { it in DURATIONS } ?: d.defaultDurationMinutes,
            defaultTimedReminder = enumOr(values[KEY_DEFAULT_TIMED_REMINDER], d.defaultTimedReminder),
            defaultAllDayReminder = enumOr(values[KEY_DEFAULT_ALL_DAY_REMINDER], d.defaultAllDayReminder),
            themeMode = enumOr(values[KEY_THEME_MODE], d.themeMode),
            accentSource = enumOr<AccentSource>(values[KEY_ACCENT_SOURCE], d.accentSource),
            syncInterval = enumOr(values[KEY_SYNC_INTERVAL], d.syncInterval),
            lastView = enumOr(values[KEY_LAST_VIEW], d.lastView),
            hourHeightDp = (values[KEY_HOUR_HEIGHT] as? Int)?.coerceIn(HOUR_HEIGHT_RANGE) ?: d.hourHeightDp,
            lastUpdateCheckAt = (values[KEY_LAST_UPDATE_CHECK] as? Long) ?: (values[KEY_LAST_UPDATE_CHECK] as? Int)?.toLong(),
            wipeNoticePending = values[KEY_WIPE_NOTICE_PENDING] as? Boolean ?: d.wipeNoticePending,
            teardownPending = values[KEY_TEARDOWN_PENDING] as? Boolean ?: d.teardownPending,
            revokeFailedNoticePending = values[KEY_REVOKE_FAILED_NOTICE_PENDING] as? Boolean ?: d.revokeFailedNoticePending,
            placePausedUntil = (values[KEY_PLACE_PAUSED_UNTIL] as? Long) ?: (values[KEY_PLACE_PAUSED_UNTIL] as? Int)?.toLong(),
            placePauseMillis = ((values[KEY_PLACE_PAUSE_MILLIS] as? Long) ?: (values[KEY_PLACE_PAUSE_MILLIS] as? Int)?.toLong())
                ?.coerceAtLeast(0L) ?: d.placePauseMillis,
        )
    }

    /** All key-value pairs of [settings]; a null value means "remove the key". */
    fun toValues(settings: AppSettings): Map<String, Any?> = mapOf(
        VERSION_KEY to VERSION,
        KEY_WEEK_START to settings.weekStart.name,
        KEY_SHOW_WEEK_NUMBERS to settings.showWeekNumbers,
        KEY_DEFAULT_DURATION to settings.defaultDurationMinutes,
        KEY_DEFAULT_TIMED_REMINDER to settings.defaultTimedReminder.name,
        KEY_DEFAULT_ALL_DAY_REMINDER to settings.defaultAllDayReminder.name,
        KEY_THEME_MODE to settings.themeMode.name,
        KEY_ACCENT_SOURCE to settings.accentSource.name,
        KEY_SYNC_INTERVAL to settings.syncInterval.name,
        KEY_LAST_VIEW to settings.lastView.name,
        KEY_HOUR_HEIGHT to settings.hourHeightDp,
        KEY_LAST_UPDATE_CHECK to settings.lastUpdateCheckAt,
        KEY_WIPE_NOTICE_PENDING to settings.wipeNoticePending,
        KEY_TEARDOWN_PENDING to settings.teardownPending,
        KEY_REVOKE_FAILED_NOTICE_PENDING to settings.revokeFailedNoticePending,
        KEY_PLACE_PAUSED_UNTIL to settings.placePausedUntil,
        KEY_PLACE_PAUSE_MILLIS to settings.placePauseMillis,
    )

    private inline fun <reified E : Enum<E>> enumOr(stored: Any?, default: E): E =
        enumValues<E>().firstOrNull { it.name == stored } ?: default
}
