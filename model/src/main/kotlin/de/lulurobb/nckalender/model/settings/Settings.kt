package de.lulurobb.nckalender.model.settings

/** Dark or light appearance (DA-02). */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** First day of the week (ES-02). */
enum class WeekStart { MONDAY, SATURDAY, SUNDAY }

/** Background sync interval (SY-06). */
enum class SyncInterval { MIN_15, HOUR_1, MANUAL }

/** Default reminder for new timed events (ES-05). */
enum class DefaultTimedReminder { NONE, AT_START, MINUTES_5, MINUTES_10, MINUTES_15, MINUTES_30, HOUR_1, DAY_1 }

/** Default reminder for new all-day events (ES-06). */
enum class DefaultAllDayReminder { NONE, SAME_DAY_9, DAY_BEFORE_9, DAY_BEFORE_18 }

/**
 * Where the accent color of the app comes from (DA-07): the color of the Nextcloud server of the active account, the
 * wallpaper of the device, or the fixed standard blue. Falls back to the standard blue when the chosen source gives no
 * usable color.
 */
enum class AccentSource { NEXTCLOUD, WALLPAPER, DEFAULT }

/**
 * Persisted main view (AN-06); the day view is stored as MONTH. The UI state that also has the
 * day view is CalendarMode in :app.
 */
enum class CalendarView { WORK_WEEK, WEEK, MONTH }

/** Device settings (ES-01 to ES-06). Account-related local values live in the database instead. */
data class AppSettings(
    /** ES-02. */
    val weekStart: WeekStart = WeekStart.MONDAY,
    /** ES-03. */
    val showWeekNumbers: Boolean = true,
    /** ES-04: 15, 30, 45, 60, 90 or 120. */
    val defaultDurationMinutes: Int = 60,
    /** ES-05. */
    val defaultTimedReminder: DefaultTimedReminder = DefaultTimedReminder.MINUTES_15,
    /** ES-06. */
    val defaultAllDayReminder: DefaultAllDayReminder = DefaultAllDayReminder.DAY_BEFORE_18,
    /** DA-02. */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** DA-07: default is the color of the Nextcloud server. */
    val accentSource: AccentSource = AccentSource.NEXTCLOUD,
    /** SY-06. */
    val syncInterval: SyncInterval = SyncInterval.HOUR_1,
    /** AN-06. */
    val lastView: CalendarView = CalendarView.WORK_WEEK,
    /** AN-08, 14..160. */
    val hourHeightDp: Int = 60,
    /** UP-01, epoch milliseconds. */
    val lastUpdateCheckAt: Long? = null,
    /** A remote wipe happened and the user has not been told yet. */
    val wipeNoticePending: Boolean = false,
    /**
     * Marker of a logout or remote wipe that has started and is not finished (KO-06, 7.11). It lives in the device
     * settings because they survive the teardown; at the next start the app finishes the teardown before it opens any
     * database. Set first, removed last. Must be persisted durably (commit, not a lazy apply).
     *
     * Legacy since the multi-account registry (KO-06, KO-11): the teardown marker of an account lives in its registry
     * entry. This flag is only read by the one-time cleanup of the single-account version and by the temporary adapter
     * of the platform until the registry store is wired.
     */
    val teardownPending: Boolean = false,
    /** A logout could not revoke the app password on the server and the user has not been told yet (KO-06). */
    val revokeFailedNoticePending: Boolean = false,
    /**
     * TE-03: the public place search (Nominatim) asked us to stop; no request goes out before this wall clock time (epoch
     * milliseconds). Kept so the pause survives a restart. Null = no pause.
     */
    val placePausedUntil: Long? = null,
    /** TE-03: length of the last pause in milliseconds, 0 = none. A repeated refusal doubles it; a success resets it. */
    val placePauseMillis: Long = 0L,
)
