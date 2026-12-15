package de.lulurobb.nckalender.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.model.update.UpdateState
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcListRow
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSectionHeader
import de.lulurobb.nckalender.ui.components.NcSelectRow
import de.lulurobb.nckalender.ui.components.NcSwitchRow
import de.lulurobb.nckalender.ui.components.NcTextButton
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.setup.PermissionGroup
import de.lulurobb.nckalender.ui.theme.NcTheme

/*
 * The stateless screens of the settings root and the device settings pages (DESIGN 6.13, ES-01 to ES-06, DA-02,
 * ER-07). They take values and lambdas, so the gallery shows them without a model. The pages with their own logic
 * (account, sync, updates, about, licenses) are in their own files.
 */

/** The title of a sub page of the settings, also the text of its root row. */
@Composable
internal fun settingsPageTitle(page: SettingsPage): String = stringResource(
    when (page) {
        SettingsPage.ACCOUNT -> R.string.settings_page_account
        SettingsPage.APPEARANCE -> R.string.settings_row_appearance
        SettingsPage.CALENDAR -> R.string.settings_row_calendar
        SettingsPage.REMINDERS -> R.string.settings_row_reminders
        SettingsPage.PERMISSIONS -> R.string.settings_row_permissions
        SettingsPage.SYNC -> R.string.settings_row_sync
        SettingsPage.UPDATES -> R.string.settings_row_updates
        SettingsPage.ABOUT -> R.string.settings_row_about
    },
)

/**
 * The settings root (ES-01, DESIGN 6.13): "Einstellungen" 32/40, the account card, then "Allgemein" (Darstellung,
 * Kalender, Erinnerungen), "Synchronisation", the group of its own with "Berechtigungen" (what is missing in the danger
 * colour) and "App" (Updates, Über die App), each row with its current value.
 * [bottomBarHeight] is the navigation bar of the main view.
 */
@Composable
fun SettingsRootScreen(
    state: SettingsState,
    bottomBarHeight: Dp,
    onOpenPage: (SettingsPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = state.settings
    SettingsScrollPage(
        title = stringResource(R.string.settings_title),
        onBack = null,
        bottomBarHeight = bottomBarHeight,
        modifier = modifier,
        big = true,
    ) {
        state.account?.let { account ->
            NcGroup {
                NcAccountCard(
                    initials = accountInitials(account.displayName, account.loginName),
                    name = account.shownName(),
                    server = account.server,
                    onClick = { onOpenPage(SettingsPage.ACCOUNT) },
                    avatar = state.accountAvatar,
                    seed = state.accountAvatarSeed ?: account.shownName(),
                )
            }
        }
        NcSectionHeader(stringResource(R.string.settings_section_general))
        NcGroup {
            NcSettingsRow(NcIcons.Appearance, settingsPageTitle(SettingsPage.APPEARANCE), themeText(settings.themeMode), { onOpenPage(SettingsPage.APPEARANCE) })
            NcRowDivider(startInset = ROW_TEXT_INSET)
            NcSettingsRow(
                NcIcons.Calendar,
                settingsPageTitle(SettingsPage.CALENDAR),
                stringResource(R.string.settings_value_week_start, weekStartText(settings.weekStart)),
                { onOpenPage(SettingsPage.CALENDAR) },
            )
            NcRowDivider(startInset = ROW_TEXT_INSET)
            NcSettingsRow(
                NcIcons.Bell,
                settingsPageTitle(SettingsPage.REMINDERS),
                timedReminderText(settings.defaultTimedReminder),
                { onOpenPage(SettingsPage.REMINDERS) },
            )
        }
        NcSectionHeader(stringResource(R.string.settings_section_sync))
        NcGroup {
            NcSettingsRow(NcIcons.Sync, settingsPageTitle(SettingsPage.SYNC), intervalText(settings.syncInterval), { onOpenPage(SettingsPage.SYNC) })
        }
        val permissions = permissionSummary(state.permissions)
        NcGroup(Modifier.padding(top = 24.dp)) {
            NcSettingsRow(
                NcIcons.Shield,
                settingsPageTitle(SettingsPage.PERMISSIONS),
                permissionSummaryText(permissions),
                { onOpenPage(SettingsPage.PERMISSIONS) },
                valueColor = if (permissions == PermissionSummary.ALL_ALLOWED) NcTheme.colors.label2 else NcTheme.colors.danger,
            )
        }
        NcSectionHeader(stringResource(R.string.settings_section_app))
        NcGroup {
            NcSettingsRow(NcIcons.Download, settingsPageTitle(SettingsPage.UPDATES), updateSummary(state), { onOpenPage(SettingsPage.UPDATES) })
            NcRowDivider(startInset = ROW_TEXT_INSET)
            NcSettingsRow(NcIcons.Info, settingsPageTitle(SettingsPage.ABOUT), null, { onOpenPage(SettingsPage.ABOUT) })
        }
    }
}

/** The text start of a settings row: 16 padding, 40 circle, 16 gap. */
private val ROW_TEXT_INSET = 72.dp

/** The value line of the "Updates" row: the installed version, or the news when a version is on offer or on its way. */
@Composable
private fun updateSummary(state: SettingsState): String = when (val update = state.update) {
    is UpdateState.Available -> stringResource(R.string.settings_value_update_available, update.version)
    is UpdateState.NeedsInstallPermission -> stringResource(R.string.settings_value_update_available, update.version)
    is UpdateState.Downloading -> stringResource(R.string.settings_value_update_downloading, update.version)
    is UpdateState.Installing -> stringResource(R.string.settings_value_update_installing, update.version)
    else -> stringResource(R.string.settings_value_installed_version, state.versionName)
}

/** Darstellung (DA-02, DA-07): the select rows for System, Hell or Dunkel and for the accent colour source, and the language row that opens the system language screen (DA-04, DESIGN 6.13). */
@Composable
fun AppearanceScreen(
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
    onOpenLanguage: () -> Unit = {},
    accentSource: AccentSource = AccentSource.NEXTCLOUD,
    onAccentSource: (AccentSource) -> Unit = {},
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.APPEARANCE), onBack, bottomBarHeight, modifier) {
        NcGroup {
            NcSelectRow(
                title = stringResource(R.string.settings_label_theme),
                options = THEME_OPTIONS,
                selected = themeMode,
                optionText = { themeText(it) },
                onSelect = onThemeMode,
            )
            NcRowDivider(startInset = 16.dp)
            NcSelectRow(
                title = stringResource(R.string.settings_label_accent),
                options = ACCENT_SOURCE_OPTIONS,
                selected = accentSource,
                optionText = { accentSourceText(it) },
                onSelect = onAccentSource,
            )
            NcRowDivider(startInset = 16.dp)
            NcListRow(
                title = stringResource(R.string.settings_row_language),
                onClick = onOpenLanguage,
                trailing = { NcIcon(NcIcons.External, contentDescription = null, tint = NcTheme.colors.label3, size = 20.dp) },
            )
        }
    }
}

/** Kalender (ES-02 to ES-04): week start, week numbers and default duration in one group. */
@Composable
fun CalendarSettingsScreen(
    weekStart: WeekStart,
    showWeekNumbers: Boolean,
    durationMinutes: Int,
    onWeekStart: (WeekStart) -> Unit,
    onShowWeekNumbers: (Boolean) -> Unit,
    onDuration: (Int) -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.CALENDAR), onBack, bottomBarHeight, modifier) {
        NcGroup {
            NcSelectRow(
                title = stringResource(R.string.settings_label_week_start),
                options = WEEK_START_OPTIONS,
                selected = weekStart,
                optionText = { weekStartText(it) },
                onSelect = onWeekStart,
            )
            NcRowDivider(startInset = 16.dp)
            NcSwitchRow(stringResource(R.string.settings_switch_week_numbers), showWeekNumbers, onShowWeekNumbers)
            NcRowDivider(startInset = 16.dp)
            NcSelectRow(
                title = stringResource(R.string.settings_label_duration),
                options = DURATION_OPTIONS,
                selected = durationMinutes,
                optionText = { durationText(it) },
                onSelect = onDuration,
            )
        }
    }
}

/**
 * Erinnerungen (ES-05, ES-06, ER-07): the two defaults for new events (select rows) and, when a permission is missing ([permissionMissing]), a warning
 * with the button "Berechtigungen" that opens the permissions page ([onOpenPermissions]).
 */
@Composable
fun RemindersScreen(
    timed: DefaultTimedReminder,
    allDay: DefaultAllDayReminder,
    permissionMissing: Boolean,
    onTimed: (DefaultTimedReminder) -> Unit,
    onAllDay: (DefaultAllDayReminder) -> Unit,
    onOpenPermissions: () -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.REMINDERS), onBack, bottomBarHeight, modifier) {
        NcSectionHeader(stringResource(R.string.settings_section_reminder_defaults))
        NcGroup {
            NcSelectRow(
                title = stringResource(R.string.settings_label_reminder_timed),
                options = TIMED_REMINDER_OPTIONS,
                selected = timed,
                optionText = { timedReminderText(it) },
                onSelect = onTimed,
            )
            NcRowDivider(startInset = 16.dp)
            NcSelectRow(
                title = stringResource(R.string.settings_label_reminder_all_day),
                options = ALL_DAY_REMINDER_OPTIONS,
                selected = allDay,
                optionText = { allDayReminderText(it) },
                onSelect = onAllDay,
            )
        }
        if (permissionMissing) {
            NcNotice(
                stringResource(R.string.settings_reminders_permission_hint),
                Modifier.padding(top = 8.dp),
                warning = true,
                action = { NcTextButton(stringResource(R.string.settings_row_permissions), onOpenPermissions) },
            )
        }
    }
}

/**
 * Berechtigungen (ER-07, 8.6): the notifications and the exact alarms, in the same rows as the first run. A row shows
 * "Erlaubt", or "Noch nicht erlaubt" with the button "Erlauben" that leads to the system.
 */
@Composable
fun PermissionsSettingsScreen(
    notificationsAllowed: Boolean,
    exactAlarmsAllowed: Boolean,
    onOpenNotifications: () -> Unit,
    onOpenExactAlarms: () -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.PERMISSIONS), onBack, bottomBarHeight, modifier) {
        PermissionGroup(notificationsAllowed, exactAlarmsAllowed, onOpenNotifications, onOpenExactAlarms)
    }
}
