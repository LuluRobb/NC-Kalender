package de.lulurobb.nckalender.ui.setup

import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcFooterBar
import de.lulurobb.nckalender.ui.components.NcLargeTitle
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.barSource
import de.lulurobb.nckalender.ui.components.ncContentWidth
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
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
 * The page "Fast geschafft" (DESIGN 5.12): a large title, the intro with the account name, two permission rows and the
 * footer bar "Weiter zum Kalender". A row shows "Erlaubt" in `positive` or the button "Öffnen". The hint that reminders
 * may not arrive shows while one is missing; the page never blocks the way on (ER-07, the settings reach them later).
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
            Text(
                if (state.userName != null) stringResource(R.string.perm_intro_user, state.userName) else stringResource(R.string.perm_intro),
                style = NcTheme.type.body,
                color = colors.label2,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
            )
            PermissionGroup(state, onOpenNotifications, onOpenExactAlarms)
            if (state.missing) PermissionNote()
        }
        NcTopBar(title = null, modifier = Modifier.align(Alignment.TopCenter))
        NcFooterBar(Modifier.align(Alignment.BottomCenter)) {
            NcButton(stringResource(R.string.perm_continue), onContinue, wide = true)
        }
    }
}

/**
 * The group of the two permission rows (ER-07), also usable under Settings, Reminders. The notifications row asks the
 * runtime permission, the exact alarm row only shows "Öffnen" when the system does not allow them (8.6).
 */
@Composable
fun PermissionGroup(state: PermissionsUiState, onOpenNotifications: () -> Unit, onOpenExactAlarms: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .padding(horizontal = NcTheme.dimens.pageMargin)
            .fillMaxWidth()
            .clip(NcShapes.group)
            .background(NcTheme.colors.group),
    ) {
        PermissionRow(
            title = stringResource(R.string.perm_notifications_title),
            text = stringResource(R.string.perm_notifications_text),
            allowed = state.notificationsAllowed,
            onOpen = onOpenNotifications,
        )
        NcRowDivider(startInset = 16.dp)
        PermissionRow(
            title = stringResource(R.string.perm_alarms_title),
            text = stringResource(R.string.perm_alarms_text),
            allowed = state.exactAlarmsAllowed,
            onOpen = onOpenExactAlarms,
        )
    }
}

/** One row: the title and its explanation (no line limit, the text must be readable in full), at the end "Erlaubt" or "Öffnen" (tonal, small). */
@Composable
private fun PermissionRow(title: String, text: String, allowed: Boolean, onOpen: () -> Unit) {
    val colors = NcTheme.colors
    val openDescription = stringResource(R.string.perm_open_cd, title)
    Row(
        Modifier
            .fillMaxWidth()
            // Name and "Erlaubt" are one statement for a screen reader; with the button the row stays separate.
            .then(if (allowed) Modifier.semantics(mergeDescendants = true) {} else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = NcTheme.type.body, color = colors.label)
            Text(text, style = NcTheme.type.bodySmall, color = colors.label2)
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
                modifier = Modifier.semantics { contentDescription = openDescription },
                style = NcButtonStyle.Tonal,
                small = true,
            )
        }
    }
}

/** The hint under the rows while a permission is missing. */
@Composable
private fun PermissionNote() {
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(R.string.perm_missing_note),
        style = NcTheme.type.bodySmall,
        color = NcTheme.colors.label2,
        // The same inset as the intro text above the group (16), so intro and footer note share one edge.
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
