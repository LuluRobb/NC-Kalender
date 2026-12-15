package de.lulurobb.nckalender.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.ui.components.DISABLED_ALPHA
import de.lulurobb.nckalender.ui.components.NcAccountAvatar
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcDialog
import de.lulurobb.nckalender.ui.components.NcDialogButton
import de.lulurobb.nckalender.ui.components.NcDropdownMenu
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcMenuItem
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSectionHeader
import de.lulurobb.nckalender.ui.components.NcSpinner
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The page "Konten" (KO-06 to KO-10, DESIGN 6.13). The group "Aktives Konto": server and user as a value group, a notice when the
 * server rejected the login (with "Erneut anmelden", KO-04), and "Abmelden" as a red outlined full width button. While the log out runs
 * ([working]) the button reads "Melde ab ..."; it is disabled whenever [enabled] is false (counting, running). After a failure
 * ([failed]) a message with "Erneut versuchen" stands above the button (7.11: a failing `logout()` never leaves the screen stuck). The
 * confirmation is [logoutDialog], shown by the route.
 *
 * Below, only when there are [others]: the section "Weitere Konten" with one row per account (avatar 40, name, server, "Anmeldung
 * abgelaufen" in the danger colour, KO-04). A tap on a row calls [onSwitch] (KO-07); the menu button at its end offers "Abmelden"
 * ([onLogoutOther], KO-10). Then the row "Konto hinzufügen" ([onAdd], KO-08) and the footnote that reminders, notifications and widgets
 * belong to the active account only (KO-09). The rows and that row are dimmed and silent while [rowsEnabled] is false. While the app
 * switches to the account [switching] a full screen overlay "Wechsle zu <Name> ..." covers everything ([SwitchingOverlay]).
 */
@Composable
fun AccountScreen(
    account: AccountView,
    others: List<AccountListItem>,
    working: Boolean,
    enabled: Boolean,
    rowsEnabled: Boolean,
    failed: Boolean,
    switching: AccountListItem?,
    onLogout: () -> Unit,
    onRetryLogout: () -> Unit,
    onRelogin: () -> Unit,
    onSwitch: (Int) -> Unit,
    onLogoutOther: (Int) -> Unit,
    onAdd: () -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
    avatars: Map<Int, AccountAvatar> = emptyMap(),
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.ACCOUNT), onBack, bottomBarHeight, modifier) {
        NcSectionHeader(stringResource(R.string.account_section_active))
        KeyValueGroup(
            listOf(
                stringResource(R.string.account_key_server) to account.server,
                stringResource(R.string.account_key_user) to account.loginName,
            ),
            topPadding = 0.dp,
        )
        if (account.state == AccountState.AUTH_INVALID) {
            Column(Modifier.padding(top = 8.dp)) {
                NcNotice(
                    stringResource(R.string.account_rejected),
                    warning = true,
                    action = { NcButton(stringResource(R.string.account_relogin), onRelogin, style = NcButtonStyle.Tonal, small = true) },
                )
            }
        }
        if (failed) {
            Column(Modifier.padding(top = 8.dp)) {
                NcNotice(
                    stringResource(R.string.account_logout_failed),
                    warning = true,
                    action = { NcButton(stringResource(R.string.account_logout_retry), onRetryLogout, style = NcButtonStyle.Tonal, small = true) },
                )
            }
        }
        WideButton(
            text = stringResource(if (working) R.string.account_logout_working else R.string.account_logout),
            onClick = onLogout,
            style = NcButtonStyle.OutlinedDestructive,
            enabled = enabled,
        )
        if (others.isNotEmpty()) {
            NcSectionHeader(stringResource(R.string.account_section_others))
            NcGroup {
                others.forEachIndexed { index, item ->
                    if (index > 0) NcRowDivider(startInset = ROW_TEXT_INSET)
                    OtherAccountRow(item, avatars[item.key], rowsEnabled, onSwitch = { onSwitch(item.key) }, onLogout = { onLogoutOther(item.key) })
                }
            }
        }
        NcGroup(Modifier.padding(top = 16.dp)) {
            NcSettingsRow(NcIcons.PersonAdd, stringResource(R.string.account_add), null, onAdd, enabled = rowsEnabled)
        }
        Text(
            stringResource(R.string.account_footnote),
            style = NcTheme.type.note,
            color = NcTheme.colors.label2,
            modifier = Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 8.dp),
        )
    }
    if (switching != null) SwitchingOverlay(switching.shownName())
}

/** The text start of an account row: 16 padding, avatar 40, 16 gap. */
private val ROW_TEXT_INSET = 72.dp

/**
 * One row of another account (DESIGN 6.13): at least 72 high, avatar 40 (the profile picture, else the initials on the palette colour of the name), the name (16/600), the server (14, `label-2`)
 * and, when the login expired, "Anmeldung abgelaufen" (14, `danger`). The row is one button for screen readers ("Zu <Name> wechseln";
 * the avatar is decoration, the name is in the text). At its end the menu button (48 touch target, 40 dp ripple) with "Abmelden" in
 * the danger colour. A row that is not [enabled] is dimmed and takes no taps.
 */
@Composable
private fun OtherAccountRow(item: AccountListItem, avatar: AccountAvatar?, enabled: Boolean, onSwitch: () -> Unit, onLogout: () -> Unit) {
    val colors = NcTheme.colors
    val name = item.shownName()
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else DISABLED_ALPHA),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .ncFocusRing(NcShapes.field)
                .clickable(enabled = enabled, onClickLabel = stringResource(R.string.account_switch_action, name), role = Role.Button, onClick = onSwitch)
                .defaultMinSize(minHeight = NcTheme.dimens.listRowTwoLine)
                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.clearAndSetSemantics {}) {
                NcAccountAvatar(accountInitials(item.displayName, item.loginName), item.avatarSeed(), avatar, size = 40.dp)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    name,
                    style = NcTheme.type.body.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(item.serverUrl, style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.authInvalid) {
                    Text(stringResource(R.string.account_auth_expired), style = NcTheme.type.bodySmall, color = colors.danger)
                }
            }
        }
        Box(Modifier.padding(end = 4.dp)) {
            NcIconButton(NcIcons.More, stringResource(R.string.account_more_cd, name), { menuOpen = true }, enabled = enabled)
            NcDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                NcMenuItem(
                    text = stringResource(R.string.account_logout),
                    onClick = {
                        menuOpen = false
                        onLogout()
                    },
                    destructive = true,
                )
            }
        }
    }
}

/**
 * The overlay of a running account switch (DESIGN 6.13, KO-07): a window of its own over the whole screen (also over the navigation
 * bar), the spinner with "Wechsle zu <Name> ...", a live region for screen readers. It takes every tap and back, so nothing can be started
 * while the app restarts.
 */
@Composable
private fun SwitchingOverlay(name: String) {
    val colors = NcTheme.colors
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.bg.copy(alpha = 0.94f))
                .pointerInput(Unit) { detectTapGestures { } },
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NcSpinner()
                Text(stringResource(R.string.account_switching, name), style = NcTheme.type.body, color = colors.label)
            }
        }
    }
}

/**
 * The log out dialog (KO-06, 7.11, KO-10): "Abmelden?". With waiting changes ([pendingChanges] above 0, the count includes
 * conflicts and rejected changes) it warns in bold with the number, and when the number is unknown (null) without one.
 * "Abbrechen" and back call [DialogActions.cancel][de.lulurobb.nckalender.state.DialogActions.cancel] (which runs
 * [onCancel] through the controller); "Abmelden" closes the dialog and calls [onConfirm]. The same dialog serves the active account
 * and every other account.
 */
fun logoutDialog(pendingChanges: Int?, onConfirm: () -> Unit, onCancel: () -> Unit): AppDialog = AppDialog(onCancel = onCancel) { actions ->
    val colors = NcTheme.colors
    NcDialog(
        title = stringResource(R.string.logout_title),
        onDismissRequest = actions.cancel,
        buttons = listOf(
            NcDialogButton(stringResource(R.string.logout_cancel), actions.cancel),
            NcDialogButton(
                text = stringResource(R.string.logout_confirm),
                onClick = {
                    actions.close()
                    onConfirm()
                },
                destructive = true,
            ),
        ),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val warning = when {
                pendingChanges == null -> stringResource(R.string.logout_pending_unknown)
                pendingChanges > 0 -> germanPlural(R.plurals.logout_pending_warning, pendingChanges, pendingChanges)
                else -> null
            }
            if (warning != null) {
                Text(warning, style = NcTheme.type.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = colors.danger)
                if (pendingChanges != null) {
                    Text(stringResource(R.string.logout_pending_includes), style = NcTheme.type.bodySmall, color = colors.label2)
                }
            }
            Text(stringResource(R.string.logout_body), style = NcTheme.type.bodySmall, color = colors.label2)
        }
    }
}
