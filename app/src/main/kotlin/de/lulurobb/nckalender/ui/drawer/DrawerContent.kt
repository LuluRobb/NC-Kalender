package de.lulurobb.nckalender.ui.drawer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.ui.components.NcColorDot
import de.lulurobb.nckalender.ui.components.NcDrawerAccountHeader
import de.lulurobb.nckalender.ui.components.NcDrawerItem
import de.lulurobb.nckalender.ui.components.NcDrawerNote
import de.lulurobb.nckalender.ui.components.NcDrawerSectionHeader
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcSeparator
import de.lulurobb.nckalender.ui.components.NcSwitch
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.setup.rememberPermissionActions
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The tap on the account head of the drawer (KA-07): closes the drawer and opens "Einstellungen > Konto". There is no
 * account switch (KO-01).
 */
fun AppController.openAccountSettings() {
    closeDrawer()
    selectTab(MainTab.SETTINGS)
    openSettingsPage(SettingsPage.ACCOUNT)
}

/**
 * The content of the drawer (KA-07, DESIGN 5.6); pass it as `drawerContent` of `AppRoot`:
 * account head, the groups "Eigene Kalender" and "Geteilt" with a row per calendar, the hint, a separator and the
 * entry ".ics-Datei importieren".
 *
 * - A row has a colour dot (tap: the colour sheet, KA-03), the name with "nur lesen" below for a read only calendar,
 *   and a switch (KA-02). Since stage 2 a tap on the name opens the calendar settings (KA-08) and the switch is a control
 *   of its own ("<name> anzeigen"); the dot is a button with the colour name in its description. A shared or group calendar
 *   has a bell (ER-08) before the switch: on in the accent colour, off struck through; it toggles the change notifications.
 * - "Neuer Kalender" (KA-04) opens the full-screen dialog of the same name; the drawer closes.
 * - The account head opens the account settings ([openAccountSettings]).
 * - [onImportFile] is the request to open the system file picker (IM-05); the drawer closes first. The picker itself
 *   belongs to the activity, the import screen to the import package.
 */
@Composable
fun ColumnScope.DrawerContent(model: DrawerModel, controller: AppController, onImportFile: () -> Unit) {
    val state by model.state.collectAsState()
    val sheetTitle = stringResource(R.string.drawer_color_sheet_title)
    val permissions = rememberPermissionActions(onChanged = {})
    state.account?.let { account ->
        NcDrawerAccountHeader(account.initials, account.name, account.server, onClick = controller::openAccountSettings)
    }
    for (group in state.groups) {
        NcDrawerSectionHeader(
            stringResource(
                when (group.kind) {
                    DrawerGroupKind.OWN -> R.string.drawer_group_own
                    DrawerGroupKind.SHARED -> R.string.drawer_group_shared
                    DrawerGroupKind.SUBSCRIPTIONS -> R.string.drawer_group_subscriptions
                },
            ),
            Modifier.semantics { heading() },
        )
        for (calendar in group.calendars) {
            key(calendar.id.value) {
                DrawerCalendarRow(
                    calendar = calendar,
                    onVisibleChange = { model.setVisible(calendar.id, it) },
                    // Switching the bell on without the notification permission starts the permission flow (runtime request, then the settings).
                    onNotifyChange = {
                        model.setNotify(calendar.id, it)
                        if (it && !model.notificationsAllowed()) permissions.openNotifications()
                    },
                    onOpenSettings = { controller.openCalendarSettings(calendar.id) },
                    onColor = { controller.showSheet(colorSheet(model, calendar.id, sheetTitle, controller::closeSheet)) },
                )
            }
        }
    }
    NcDrawerNote(stringResource(R.string.drawer_hint))
    NcSeparator(Modifier.padding(horizontal = 28.dp))
    NcDrawerItem(
        icon = NcIcons.Add,
        text = stringResource(R.string.drawer_new_calendar),
        onClick = controller::openNewCalendar,
    )
    // FR-05: "Abonnement hinzufügen" opens the full-screen dialog of the same name.
    NcDrawerItem(
        icon = NcIcons.Link,
        text = stringResource(R.string.drawer_add_subscription),
        onClick = controller::openAddSubscription,
    )
    NcDrawerItem(
        icon = NcIcons.File,
        text = stringResource(R.string.drawer_import),
        onClick = {
            controller.closeDrawer()
            onImportFile()
        },
    )
}

/**
 * One calendar row, at least 56 high. The 48 dp touch target of the dot starts at 12, so the 16 dp dot stands at 28 like
 * the other drawer entries and the name starts at 60.
 */
@Composable
private fun DrawerCalendarRow(
    calendar: DrawerCalendar,
    onVisibleChange: (Boolean) -> Unit,
    onNotifyChange: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onColor: () -> Unit,
) {
    val colors = NcTheme.colors
    val names = stringArrayResource(R.array.drawer_color_names)
    val colorName = paletteIndexOf(calendar.color)?.let { names.getOrNull(it) } ?: stringResource(R.string.drawer_color_custom)
    val dotDescription = stringResource(R.string.drawer_color_dot_cd, calendar.name, colorName)
    val settingsDescription = stringResource(R.string.drawer_open_settings_cd, calendar.name)
    val switchDescription = stringResource(R.string.drawer_visible_cd, calendar.name)
    val bellState = stringResource(if (calendar.notifyChanges) R.string.drawer_bell_state_on else R.string.drawer_bell_state_off)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = NcTheme.dimens.listRow).padding(start = 12.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(NcTheme.dimens.touchTarget)
                .clip(NcShapes.circle)
                .ncFocusRing(NcShapes.circle)
                .clickable(role = Role.Button, onClick = onColor)
                .semantics { contentDescription = dotDescription },
            contentAlignment = Alignment.Center,
        ) {
            NcColorDot(Color(calendar.color))
        }
        // KA-08: the name opens the calendar settings.
        Column(
            Modifier
                .weight(1f)
                .heightIn(min = NcTheme.dimens.listRow)
                .ncFocusRing(NcShapes.field)
                .clickable(role = Role.Button, onClickLabel = settingsDescription, onClick = onOpenSettings)
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            // Without the bell the row has room for one line only next to the switch: a long name ends with "..." there
            // instead of wrapping (design review of 09.12.2026); with the bell two lines keep more of it readable.
            Text(
                calendar.name,
                style = NcTheme.type.body,
                color = colors.label,
                maxLines = if (calendar.canNotify) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            // "Abonnement" and "nur lesen" in the one helper style (12 regular, `label-2`, DESIGN 5.6).
            if (calendar.subscription) {
                Text(stringResource(R.string.drawer_subscription), style = NcTheme.type.note, color = colors.label2)
            } else if (calendar.readOnly) {
                Text(stringResource(R.string.drawer_read_only), style = NcTheme.type.note, color = colors.label2)
            }
        }
        // ER-08: the bell of a shared or group calendar; on: accent, off: struck through and quiet.
        if (calendar.canNotify) {
            NcIconButton(
                icon = if (calendar.notifyChanges) NcIcons.Bell else NcIcons.BellOff,
                contentDescription = stringResource(if (calendar.notifyChanges) R.string.drawer_bell_on_cd else R.string.drawer_bell_off_cd, calendar.name),
                onClick = { onNotifyChange(!calendar.notifyChanges) },
                tint = if (calendar.notifyChanges) colors.accent else colors.label3,
                modifier = Modifier.semantics { stateDescription = bellState },
            )
        }
        // KA-02: the switch alone toggles the visibility.
        NcSwitch(
            checked = !calendar.hidden,
            onCheckedChange = onVisibleChange,
            modifier = Modifier.semantics { contentDescription = switchDescription },
        )
    }
}
