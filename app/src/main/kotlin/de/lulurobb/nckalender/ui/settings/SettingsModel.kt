package de.lulurobb.nckalender.ui.settings

import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.model.update.UpdateState
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.ui.drawer.serverWithoutScheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** The values the settings root and the pages of the device settings show (ES-01 to ES-06, ER-07). */
data class SettingsState(
    val settings: AppSettings,
    val account: AccountView?,
    val permissions: PermissionState,
    /** For the summary line of the "Updates" row on the root. */
    val update: UpdateState,
    val versionName: String,
    /** The profile picture of the active account (KO-12), null when it has none or the platform does not list the account. */
    val accountAvatar: AccountAvatar? = null,
    /** The seed of the placeholder colour of the active account (display name, else user id); null when the platform does not list it. */
    val accountAvatarSeed: String? = null,
) {
    /** The account holds the server address and the names and stays out of logs (SE-02). */
    override fun toString(): String =
        "SettingsState(settings=$settings, account=${if (account != null) "present" else "none"}, permissions=$permissions, " +
            "update=${update::class.simpleName}, versionName=$versionName)"
}

/** The choices of ES-04 in minutes, in the order of the menu. */
val DURATION_OPTIONS: List<Int> = listOf(15, 30, 45, 60, 90, 120)

/** The choices of ES-02, in the order of the menu. */
val WEEK_START_OPTIONS: List<WeekStart> = listOf(WeekStart.MONDAY, WeekStart.SATURDAY, WeekStart.SUNDAY)

/** The choices of DA-02. */
val THEME_OPTIONS: List<ThemeMode> = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)

/** The choices of DA-07, in the order of the menu: the colour of the Nextcloud server (default), the system accent of the wallpaper, the standard blue. */
val ACCENT_SOURCE_OPTIONS: List<AccentSource> = listOf(AccentSource.NEXTCLOUD, AccentSource.WALLPAPER, AccentSource.DEFAULT)

/** The choices of ES-05 (none, at start, 5, 10, 15, 30 minutes, 1 hour, 1 day before). */
val TIMED_REMINDER_OPTIONS: List<DefaultTimedReminder> = DefaultTimedReminder.entries

/** The choices of ES-06 (none, same day 9:00, day before 9:00 and 18:00). */
val ALL_DAY_REMINDER_OPTIONS: List<DefaultAllDayReminder> = DefaultAllDayReminder.entries

/** What the "Berechtigungen" row of the settings root says about the two permissions (ER-07). */
enum class PermissionSummary { ALL_ALLOWED, NOTIFICATIONS_MISSING, EXACT_ALARMS_MISSING, BOTH_MISSING }

/** The summary of [permissions] for the root row: which of the two permissions is missing, if any. */
fun permissionSummary(permissions: PermissionState): PermissionSummary = when {
    !permissions.notificationsAllowed && !permissions.exactAlarmsAllowed -> PermissionSummary.BOTH_MISSING
    !permissions.notificationsAllowed -> PermissionSummary.NOTIFICATIONS_MISSING
    !permissions.exactAlarmsAllowed -> PermissionSummary.EXACT_ALARMS_MISSING
    else -> PermissionSummary.ALL_ALLOWED
}

/**
 * State holder of the settings root and the device settings pages Darstellung, Kalender and Erinnerungen (9.1, ES-01
 * to ES-06, DA-02, DA-07, ER-07). It reads everything from the platform; every change goes through
 * [AppPlatform.updateSettings] with one `copy`, so the stored value is the only truth (DA-02 is app-local: the
 * platform persists the theme where `MainActivity` reads it before the first frame, 9.5). The sync interval belongs to
 * [SyncDetailsModel]. The scope must outlive the screen; the model stops collecting when it is cancelled.
 */
class SettingsModel(private val platform: AppPlatform, scope: CoroutineScope) {

    private fun activeAvatar(accounts: List<AccountListItem>, avatars: Map<Int, AccountAvatar>): Pair<AccountAvatar?, String?> {
        val active = accounts.firstOrNull { it.active } ?: return null to null
        return avatars[active.key] to active.avatarSeed()
    }

    val state: StateFlow<SettingsState> = combine(
        platform.settings,
        platform.account,
        platform.permissions,
        platform.update,
        combine(platform.accounts, platform.accountAvatars, ::activeAvatar),
    ) { settings, account, permissions, update, (avatar, seed) ->
        SettingsState(settings, account, permissions, update, platform.versionName, avatar, seed)
    }.stateIn(
        scope,
        SharingStarted.Eagerly,
        activeAvatar(platform.accounts.value, platform.accountAvatars.value).let { (avatar, seed) ->
            SettingsState(
                platform.settings.value,
                platform.account.value,
                platform.permissions.value,
                platform.update.value,
                platform.versionName,
                avatar,
                seed,
            )
        },
    )

    /** DA-02. */
    fun setThemeMode(mode: ThemeMode) = platform.updateSettings { it.copy(themeMode = mode) }

    /** DA-07: the accent colour source; the theme of the app and the widgets follow the stored value at once. */
    fun setAccentSource(source: AccentSource) = platform.updateSettings { it.copy(accentSource = source) }

    /** ES-02. */
    fun setWeekStart(start: WeekStart) = platform.updateSettings { it.copy(weekStart = start) }

    /** ES-03. */
    fun setShowWeekNumbers(show: Boolean) = platform.updateSettings { it.copy(showWeekNumbers = show) }

    /** ES-04; a value outside [DURATION_OPTIONS] is ignored. */
    fun setDefaultDuration(minutes: Int) {
        if (minutes !in DURATION_OPTIONS) return
        platform.updateSettings { it.copy(defaultDurationMinutes = minutes) }
    }

    /** ES-05. */
    fun setDefaultTimedReminder(value: DefaultTimedReminder) = platform.updateSettings { it.copy(defaultTimedReminder = value) }

    /** ES-06. */
    fun setDefaultAllDayReminder(value: DefaultAllDayReminder) = platform.updateSettings { it.copy(defaultAllDayReminder = value) }

    /** The page comes back from the system settings (ER-07): read the permissions again. */
    fun refreshPermissions() = platform.refreshPermissions()
}

/**
 * The letters of the avatar (DESIGN 6.13): the first letters of the first two words of the display name, else of the
 * login name (split at spaces, dots, dashes and underscores). Empty names give "?".
 */
fun accountInitials(displayName: String?, loginName: String): String {
    val source = displayName?.takeIf { it.isNotBlank() } ?: loginName
    val letters = source.split(' ', '.', '-', '_', '@').filter { it.isNotBlank() }.take(2).map { it.first().uppercaseChar() }
    return if (letters.isEmpty()) "?" else letters.joinToString("")
}

/** The name the account card shows: the display name, else the login name. */
fun AccountView.shownName(): String = displayName?.takeIf { it.isNotBlank() } ?: loginName

/** The name a row of the account list shows (KO-07): the display name, else the login name. */
fun AccountListItem.shownName(): String = displayName?.takeIf { it.isNotBlank() } ?: loginName

/**
 * The seed of the placeholder colour of an account avatar (KO-12): the display name, else the user id of the server (else the login name for
 * an entry without a user id). The same name always gives the same colour on every screen.
 */
fun AccountListItem.avatarSeed(): String = displayName?.takeIf { it.isNotBlank() } ?: userId.takeIf { it.isNotBlank() } ?: loginName

/** "user@host" of an account (the login name and the server without scheme), the second line of an account row (KO-07, DESIGN 6.13a). */
fun AccountListItem.userAtServer(): String = "$loginName@${serverWithoutScheme(serverUrl)}"

/** "user@host" of the account the platform reports as the active one. */
fun AccountView.userAtServer(): String = "$loginName@${serverWithoutScheme(server)}"
