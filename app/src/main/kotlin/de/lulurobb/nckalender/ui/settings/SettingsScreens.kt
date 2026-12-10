package de.lulurobb.nckalender.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.model.update.UpdateState
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSectionHeader
import de.lulurobb.nckalender.ui.components.NcSwitchRow
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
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
        SettingsPage.SYNC -> R.string.settings_row_sync
        SettingsPage.UPDATES -> R.string.settings_row_updates
        SettingsPage.ABOUT -> R.string.settings_row_about
    },
)

/**
 * The settings root (ES-01, DESIGN 6.13): "Einstellungen" 32/40, the account card, then "Allgemein" (Darstellung,
 * Kalender, Erinnerungen), "Synchronisation" and "App" (Updates, Über die App), each row with its current value.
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

/** Darstellung (DA-02): the choice System, Hell or Dunkel, and the language hint that opens the system language screen (DA-04, DESIGN 6.13). */
@Composable
fun AppearanceScreen(
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
    onOpenLanguage: () -> Unit = {},
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.APPEARANCE), onBack, bottomBarHeight, modifier) {
        ChipField(
            label = stringResource(R.string.settings_label_theme),
            options = THEME_OPTIONS,
            selected = themeMode,
            text = { themeText(it) },
            onSelect = onThemeMode,
        )
        NcGroup(Modifier.padding(top = 16.dp)) {
            NcSettingsRow(NcIcons.External, stringResource(R.string.settings_row_language), null, onOpenLanguage)
        }
    }
}

/** Kalender (ES-02 to ES-04): week start, week numbers, default duration. */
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
        ChipField(
            label = stringResource(R.string.settings_label_week_start),
            options = WEEK_START_OPTIONS,
            selected = weekStart,
            text = { weekStartText(it) },
            onSelect = onWeekStart,
        )
        NcGroup(Modifier.padding(top = 16.dp)) {
            NcSwitchRow(stringResource(R.string.settings_switch_week_numbers), showWeekNumbers, onShowWeekNumbers)
        }
        ChipField(
            label = stringResource(R.string.settings_label_duration),
            options = DURATION_OPTIONS,
            selected = durationMinutes,
            text = { durationText(it) },
            onSelect = onDuration,
        )
    }
}

/**
 * Erinnerungen (ES-05, ES-06, ER-07): the two defaults and the permission rows. Exact alarms show "Erlaubt" with the
 * `USE_EXACT_ALARM` permission; "Öffnen" appears only when a permission is missing (8.6).
 */
@Composable
fun RemindersScreen(
    timed: DefaultTimedReminder,
    allDay: DefaultAllDayReminder,
    notificationsAllowed: Boolean,
    exactAlarmsAllowed: Boolean,
    onTimed: (DefaultTimedReminder) -> Unit,
    onAllDay: (DefaultAllDayReminder) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenAlarmSettings: () -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.REMINDERS), onBack, bottomBarHeight, modifier) {
        ChipField(
            label = stringResource(R.string.settings_label_reminder_timed),
            options = TIMED_REMINDER_OPTIONS,
            selected = timed,
            text = { timedReminderText(it) },
            onSelect = onTimed,
        )
        ChipField(
            label = stringResource(R.string.settings_label_reminder_all_day),
            options = ALL_DAY_REMINDER_OPTIONS,
            selected = allDay,
            text = { allDayReminderText(it) },
            onSelect = onAllDay,
        )
        NcSectionHeader(stringResource(R.string.settings_section_permissions))
        NcGroup {
            PermissionRow(stringResource(R.string.settings_permission_notifications), notificationsAllowed, onOpenNotificationSettings)
            NcRowDivider(startInset = 16.dp)
            PermissionRow(stringResource(R.string.settings_permission_exact_alarms), exactAlarmsAllowed, onOpenAlarmSettings)
        }
    }
}

/**
 * A permission row (ER-07): the name and below it "Erlaubt" in the positive colour, or "Nicht erlaubt" in the danger
 * colour as the status and a solid "Erlauben" button as the action that leads to the system setting. The whole row is
 * the same action (one button node for a screen reader, the inner button is hidden from it).
 */
@Composable
private fun PermissionRow(title: String, allowed: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = NcTheme.colors
    val open = stringResource(R.string.settings_permission_open)
    val openDescription = stringResource(R.string.settings_permission_open_cd, title)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (allowed) {
                    // Name and "Erlaubt" are one statement for a screen reader.
                    Modifier.semantics(mergeDescendants = true) {}
                } else {
                    Modifier
                        .clickable(onClickLabel = openDescription, role = Role.Button, onClick = onOpen)
                        .semantics(mergeDescendants = true) { contentDescription = openDescription }
                },
            )
            .defaultMinSize(minHeight = NcTheme.dimens.listRowTwoLine)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = NcTheme.type.body, color = colors.label)
            if (allowed) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.settings_permission_allowed), style = NcTheme.type.bodySmallMedium, color = colors.positive)
                    NcIcon(NcIcons.Check, contentDescription = null, tint = colors.positive, size = 16.dp)
                }
            } else {
                Text(stringResource(R.string.settings_permission_denied), style = NcTheme.type.bodySmallMedium, color = colors.danger)
            }
        }
        if (!allowed) {
            NcButton(open, onOpen, Modifier.clearAndSetSemantics {}, trailingIcon = NcIcons.External)
        }
    }
}
