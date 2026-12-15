package de.lulurobb.nckalender.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.model.account.AccountListItem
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
import de.lulurobb.nckalender.ui.components.NcSpinner
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The page "Konten verwalten" (KO-06 to KO-10, KO-12, DESIGN 6.13). At the top the notices when needed: the server rejected the login of the
 * active account ([activeRejected], with "Erneut anmelden", KO-04) and a removal that did not finish ([failed], with "Erneut versuchen",
 * 7.11: a failing `logout()` never leaves the screen stuck). Then one group with ALL [accounts] (the caller orders them: the active account
 * first, then the others by key): per account a row with the avatar 40 (the profile picture, else the initials on the palette colour of the
 * name; the active account has a check badge), the name, "user@host" and, when the login expired, "Anmeldung abgelaufen" in the danger colour.
 * A tap on the row of another account switches to it ([onSwitch], KO-07); the row of the active account is not clickable. At the end of
 * a row stands the menu (48 touch target, 40 dp ripple) with "Zu diesem Konto wechseln" (not for the active account) and "Konto entfernen"
 * ([onRemove], KO-06, KO-10). The account with the key [removing] shows a spinner instead of the menu. The last item is "Konto
 * hinzufügen" ([onAdd], KO-08), below stands the footnote that reminders, notifications and widgets belong to the active account only
 * (KO-09). The rows and that item are dimmed and silent while [rowsEnabled] is false. The overlay of a running switch is
 * [AccountSwitchingHost] at the root of the app.
 */
@Composable
fun AccountScreen(
    accounts: List<AccountListItem>,
    activeRejected: Boolean,
    failed: Boolean,
    removing: Int?,
    rowsEnabled: Boolean,
    onRetryLogout: () -> Unit,
    onRelogin: () -> Unit,
    onSwitch: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onAdd: () -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
    avatars: Map<Int, AccountAvatar> = emptyMap(),
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.ACCOUNT), onBack, bottomBarHeight, modifier) {
        if (activeRejected) {
            NcNotice(
                stringResource(R.string.account_rejected),
                warning = true,
                action = { NcButton(stringResource(R.string.account_relogin), onRelogin, style = NcButtonStyle.Tonal, small = true) },
            )
        }
        if (failed) {
            NcNotice(
                stringResource(R.string.account_logout_failed),
                warning = true,
                action = { NcButton(stringResource(R.string.account_logout_retry), onRetryLogout, style = NcButtonStyle.Tonal, small = true) },
            )
        }
        NcGroup(Modifier.padding(top = 8.dp)) {
            accounts.forEach { item ->
                ManageAccountRow(
                    item = item,
                    avatar = avatars[item.key],
                    enabled = rowsEnabled,
                    removing = removing == item.key,
                    onSwitch = { onSwitch(item.key) },
                    onRemove = { onRemove(item.key) },
                )
                NcRowDivider(startInset = ROW_TEXT_INSET)
            }
            NcSettingsRow(NcIcons.PersonAdd, stringResource(R.string.account_add), null, onAdd, enabled = rowsEnabled)
        }
        Text(
            stringResource(R.string.account_footnote),
            style = NcTheme.type.note,
            color = NcTheme.colors.label2,
            modifier = Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 8.dp),
        )
    }
}

/** The text start of an account row: 16 padding, avatar 40, 16 gap. */
private val ROW_TEXT_INSET = 72.dp

/** The one sentence screen readers get for an account row: name, user@host, then "Aktives Konto" and "Anmeldung abgelaufen" when they apply. */
@Composable
internal fun accountRowDescription(item: AccountListItem, withActive: Boolean): String = buildList {
    add(item.shownName())
    add(item.userAtServer())
    if (withActive && item.active) add(stringResource(R.string.account_active))
    if (item.authInvalid) add(stringResource(R.string.account_auth_expired))
}.joinToString(", ")

/**
 * One row of the page (DESIGN 6.13): at least 72 high, avatar 40 (a check badge for the active account), the name (16/600), "user@host"
 * (14, `label-2`) and, when the login expired, "Anmeldung abgelaufen" (14, `danger`). For screen readers the row is one node (the avatar is
 * decoration), a button "Zu <Name> wechseln" for another account, plain for the active one. The menu button at its end is a node of its own
 * ("Weitere Optionen für <Name>"); while the account is [removing] a spinner takes its place. A row that is not [enabled] is dimmed and takes no taps.
 */
@Composable
private fun ManageAccountRow(
    item: AccountListItem,
    avatar: AccountAvatar?,
    enabled: Boolean,
    removing: Boolean,
    onSwitch: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = NcTheme.colors
    val name = item.shownName()
    val description = accountRowDescription(item, withActive = true)
    var menuOpen by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val rowModifier = Modifier
            .weight(1f)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .then(
                if (item.active) {
                    Modifier
                } else {
                    Modifier
                        .ncFocusRing(NcShapes.field)
                        .clickable(enabled = enabled, onClickLabel = stringResource(R.string.account_switch_action, name), role = Role.Button, onClick = onSwitch)
                },
            )
            .semantics(mergeDescendants = true) { contentDescription = description }
            .defaultMinSize(minHeight = NcTheme.dimens.listRowTwoLine)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp)
        Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clearAndSetSemantics {}) {
                NcAccountAvatar(accountInitials(item.displayName, item.loginName), item.avatarSeed(), avatar, size = 40.dp, badge = item.active)
            }
            Column(Modifier.weight(1f).clearAndSetSemantics {}) {
                Text(
                    name,
                    style = NcTheme.type.body.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(item.userAtServer(), style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.authInvalid) {
                    Text(stringResource(R.string.account_auth_expired), style = NcTheme.type.bodySmall, color = colors.danger)
                }
            }
        }
        Box(Modifier.padding(end = 4.dp)) {
            if (removing) {
                val working = stringResource(R.string.account_logout_working)
                Box(Modifier.size(NcTheme.dimens.touchTarget).semantics { contentDescription = working }, contentAlignment = Alignment.Center) { NcSpinner() }
            } else {
                NcIconButton(NcIcons.More, stringResource(R.string.account_more_cd, name), { menuOpen = true }, enabled = enabled)
                NcDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (!item.active) {
                        NcMenuItem(
                            text = stringResource(R.string.account_switch_this),
                            onClick = {
                                menuOpen = false
                                onSwitch()
                            },
                        )
                    }
                    NcMenuItem(
                        text = stringResource(R.string.account_logout),
                        onClick = {
                            menuOpen = false
                            onRemove()
                        },
                        destructive = true,
                    )
                }
            }
        }
    }
}

/** The account the dialog "Konto entfernen?" names (KO-10): the avatar ([avatar] picture, else initials on the palette colour of [seed]), the [name] and "user@host". */
class LogoutAccount(
    val initials: String,
    val seed: String,
    val avatar: AccountAvatar?,
    val name: String,
    val userAtServer: String,
) {
    /** The account holds names and stays out of logs (SE-02). */
    override fun toString(): String = "LogoutAccount"
}

/**
 * The dialog "Konto entfernen?" (KO-06, 7.11, KO-10). On top the account head ([account]: avatar 40, name 16/600, "user@host" 14 `label-2`,
 * one node for screen readers). With waiting changes ([pendingChanges] above 0, the count includes conflicts and rejected changes) it
 * warns in bold with the number, and when the number is unknown (null) without one. "Abbrechen" and back call
 * [DialogActions.cancel][de.lulurobb.nckalender.state.DialogActions.cancel] (which runs [onCancel] through the controller); "Entfernen" closes
 * the dialog and calls [onConfirm]. The same dialog serves the active account and every other account.
 */
fun logoutDialog(account: LogoutAccount?, pendingChanges: Int?, onConfirm: () -> Unit, onCancel: () -> Unit): AppDialog = AppDialog(onCancel = onCancel) { actions ->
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
            if (account != null) {
                val description = "${account.name}, ${account.userAtServer}"
                Row(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description },
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.clearAndSetSemantics {}) { NcAccountAvatar(account.initials, account.seed, account.avatar, size = 40.dp) }
                    Column(Modifier.weight(1f).clearAndSetSemantics {}) {
                        Text(
                            account.name,
                            style = NcTheme.type.body.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(account.userAtServer, style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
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
