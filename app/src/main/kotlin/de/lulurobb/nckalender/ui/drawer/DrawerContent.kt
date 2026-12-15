package de.lulurobb.nckalender.ui.drawer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.ui.components.NcColorDot
import de.lulurobb.nckalender.ui.components.NcDrawerAccountHeader
import de.lulurobb.nckalender.ui.components.NcDrawerItem
import de.lulurobb.nckalender.ui.components.NcDrawerSectionHeader
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcSeparator
import de.lulurobb.nckalender.ui.components.NcSwitch
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The content of the drawer (KA-07, DESIGN 6.6); pass it as `drawerContent` of `AppRoot`:
 * account head, the groups "Eigene Kalender", "Geteilt" and "Abonnements" with a row per calendar, a separator and the
 * entries "Neuer Kalender", "Abonnement hinzufügen" and ".ics-Datei importieren".
 *
 * - A row is [colour dot][name, with "nur lesen" below for a read only calendar][pencil][switch]. A tap on the row
 *   toggles the visibility (KA-02, one switch control "<name> anzeigen"); the dot is decoration only (the colour is
 *   changed in the calendar settings, KA-03); the pencil is a control of its own that opens the calendar settings
 *   (KA-08). The change notifications of shared calendars are switched in the calendar settings (ER-08).
 * - "Neuer Kalender" (KA-04) opens the full-screen dialog of the same name; the drawer closes.
 * - The account head closes the drawer and opens the account sheet ([onOpenAccounts], KO-07, DESIGN 6.13a); screen readers hear "Konto <Name>. Konten wechseln und verwalten".
 * - [onImportFile] is the request to open the system file picker (IM-05); the drawer closes first. The picker itself
 *   belongs to the activity, the import screen to the import package.
 */
@Composable
fun ColumnScope.DrawerContent(model: DrawerModel, controller: AppController, onImportFile: () -> Unit, onOpenAccounts: () -> Unit = {}) {
    val state by model.state.collectAsState()
    state.account?.let { account ->
        NcDrawerAccountHeader(
            account.initials,
            account.name,
            account.server,
            onClick = onOpenAccounts,
            description = stringResource(R.string.account_button_cd, account.name),
            avatar = account.avatar,
            seed = account.seed,
        )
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
                    onOpenSettings = { controller.openCalendarSettings(calendar.id) },
                )
            }
        }
    }
    // The list ends 16 above the separator (two-line names need the air, the hint note used to give it), 8 below it.
    Spacer(Modifier.height(16.dp))
    NcSeparator(Modifier.padding(horizontal = 28.dp))
    Spacer(Modifier.height(8.dp))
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
 * One calendar row, at least 56 high: dot at 28 like the other drawer entries, name at 60, pencil and switch at the end.
 *
 * The toggle is a layer below the content (not a modifier on the content row): a `toggleable` merges the semantics of
 * everything inside it, so a pencil inside it would not be a node of its own for a screen reader. The layer fills the
 * row, the content row has no pointer handling of its own, and the pencil (above the layer) takes its own taps.
 */
@Composable
private fun DrawerCalendarRow(
    calendar: DrawerCalendar,
    onVisibleChange: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = NcTheme.colors
    val settingsDescription = stringResource(R.string.drawer_open_settings_cd, calendar.name)
    val hint = when {
        calendar.subscription -> stringResource(R.string.drawer_subscription)
        calendar.readOnly -> stringResource(R.string.drawer_read_only)
        else -> null
    }
    // One announcement for the toggle: "<name> anzeigen" plus the hint, then the state (switch role). The texts of the row
    // are hidden from the screen reader so the name is not read twice.
    val switchDescription = stringResource(R.string.drawer_visible_cd, calendar.name).let { if (hint != null) "$it, $hint" else it }
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .matchParentSize()
                .ncFocusRing(NcShapes.field)
                .toggleable(value = !calendar.hidden, role = Role.Switch, onValueChange = onVisibleChange)
                .semantics { contentDescription = switchDescription },
        )
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = NcTheme.dimens.listRow).padding(start = 28.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Decoration: the colour is changed in the calendar settings only.
            NcColorDot(Color(calendar.color), Modifier.clearAndSetSemantics {}, outlineLight = true)
            Column(
                Modifier.weight(1f).padding(start = 16.dp, top = 8.dp, bottom = 8.dp).clearAndSetSemantics {},
                verticalArrangement = Arrangement.Center,
            ) {
                Text(calendar.name, style = NcTheme.type.body, color = colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                // "Abonnement" and "nur lesen" in the one helper style (12 regular, `label-2`, DESIGN 6.6).
                if (hint != null) Text(hint, style = NcTheme.type.note, color = colors.label2)
            }
            NcIconButton(icon = NcIcons.Edit, contentDescription = settingsDescription, onClick = onOpenSettings)
            // Display only: the row toggles.
            NcSwitch(checked = !calendar.hidden, onCheckedChange = null)
        }
    }
}
