package de.lulurobb.nckalender.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcFooterBar
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcLargeTitle
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSectionHeader
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.barSource
import de.lulurobb.nckalender.ui.components.ncContentWidth
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The permission page of the first run (ER-07, 8.6) with the system actions: reads the permissions again at every
 * `onResume` and after the system dialog returned, and asks for them through [rememberPermissionActions].
 */
@Composable
internal fun PermissionsRoute(model: PermissionsModel, onContinue: () -> Unit, modifier: Modifier = Modifier) {
    val state by model.state.collectAsState()
    val actions = rememberPermissionActions(onChanged = model::refresh)
    RefreshOnResume(model::refresh)
    PermissionsScreen(state, actions::openNotifications, actions::openExactAlarms, onContinue, modifier)
}

/** Calls [refresh] at every `ON_RESUME` of the activity (8.6: the permissions are read again when the user comes back from the settings). */
@Composable
internal fun RefreshOnResume(refresh: () -> Unit) {
    val owner = rememberLifecycleOwner()
    val current by rememberUpdatedState(refresh)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) current() }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
}

/**
 * The page "Fast geschafft" (DESIGN 6.19): a large title, the intro with the account name, two permission rows and the
 * footer bar "Weiter zum Kalender". A row shows "Erlaubt" in `positive` or the solid button "Erlauben". The page never
 * blocks the way on (ER-07, the settings reach them later).
 */
@Composable
internal fun PermissionsScreen(
    state: PermissionsUiState,
    onOpenNotifications: () -> Unit,
    onOpenExactAlarms: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    Box(modifier.fillMaxSize().background(colors.bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .barSource()
                .verticalScroll(rememberScrollState())
                .ncContentWidth()
                .statusBarsPadding()
                .padding(top = NcTheme.dimens.topBar)
                .navigationBarsPadding()
                .padding(bottom = 96.dp),
        ) {
            NcLargeTitle(stringResource(R.string.perm_title), big = true)
            if (state.userName != null) {
                Text(
                    stringResource(R.string.perm_intro_user, state.userName),
                    style = NcTheme.type.body,
                    color = colors.label2,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            NcSectionHeader(stringResource(R.string.perm_section))
            PermissionGroup(state.notificationsAllowed, state.exactAlarmsAllowed, onOpenNotifications, onOpenExactAlarms)
        }
        NcTopBar(title = null, modifier = Modifier.align(Alignment.TopCenter))
        NcFooterBar(Modifier.align(Alignment.BottomCenter)) {
            NcButton(stringResource(R.string.perm_continue), onContinue, wide = true)
        }
    }
}

/**
 * The group of the two permission rows (ER-07): one design for the first run page and for Settings, Berechtigungen.
 * The notifications row asks the runtime permission, the exact alarm row only shows "Erlauben" when the system does not
 * allow them (8.6).
 */
@Composable
internal fun PermissionGroup(
    notificationsAllowed: Boolean,
    exactAlarmsAllowed: Boolean,
    onOpenNotifications: () -> Unit,
    onOpenExactAlarms: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NcGroup(modifier) {
        PermissionRow(
            title = stringResource(R.string.perm_notifications_title),
            allowed = notificationsAllowed,
            onOpen = onOpenNotifications,
        )
        NcRowDivider(startInset = 16.dp)
        PermissionRow(
            title = stringResource(R.string.perm_alarms_title),
            allowed = exactAlarmsAllowed,
            onOpen = onOpenExactAlarms,
        )
    }
}

/**
 * One row: the title. Allowed: "Erlaubt" at the
 * end. Missing: "Noch nicht erlaubt" in `danger` as the status and a solid "Erlauben" button as the action; the whole row
 * is the same action (one button node for a screen reader, the inner button is hidden from it).
 */
@Composable
private fun PermissionRow(title: String, allowed: Boolean, onOpen: () -> Unit) {
    val colors = NcTheme.colors
    val openDescription = stringResource(R.string.perm_open_cd, title)
    val status = stringResource(if (allowed) R.string.perm_allowed else R.string.perm_missing)
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (allowed) {
                    // Name and "Erlaubt" are one statement for a screen reader.
                    Modifier.semantics(mergeDescendants = true) { stateDescription = status }
                } else {
                    Modifier
                        .clickable(onClickLabel = openDescription, role = Role.Button, onClick = onOpen)
                        .semantics(mergeDescendants = true) {
                            contentDescription = openDescription
                            stateDescription = status
                        }
                },
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = NcTheme.type.body, color = colors.label)
            if (!allowed) Text(stringResource(R.string.perm_missing), style = NcTheme.type.bodySmallMedium, color = colors.danger)
        }
        if (allowed) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                NcIcon(NcIcons.Check, contentDescription = null, tint = colors.positive, size = 18.dp)
                Text(stringResource(R.string.perm_allowed), style = NcTheme.type.button, color = colors.positive)
            }
        } else {
            NcButton(
                stringResource(R.string.perm_open),
                onOpen,
                // The row is the one stop for keyboard and switch access and for screen readers; the button only looks like the action.
                modifier = Modifier.focusProperties { canFocus = false }.clearAndSetSemantics {},
                trailingIcon = NcIcons.External,
            )
        }
    }
}
