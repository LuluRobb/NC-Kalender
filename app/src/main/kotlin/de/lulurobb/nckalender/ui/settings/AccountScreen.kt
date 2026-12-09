package de.lulurobb.nckalender.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcDialog
import de.lulurobb.nckalender.ui.components.NcDialogButton
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The account page (KO-06, DESIGN 5.11): server and user as a value group, a notice when the server rejected the login
 * (with "Erneut anmelden", KO-04), and "Abmelden" as a red outlined full width button. While the log out runs
 * ([working]) the button reads "Melde ab ..."; it is disabled whenever [enabled] is false (counting, running). After
 * a failure ([failed]) a message with "Erneut versuchen" stands above the button (7.11: a failing `logout()` never
 * leaves the screen stuck). The confirmation is [logoutDialog], shown by the route.
 */
@Composable
fun AccountScreen(
    account: AccountView,
    working: Boolean,
    enabled: Boolean,
    failed: Boolean,
    onLogout: () -> Unit,
    onRetryLogout: () -> Unit,
    onRelogin: () -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.ACCOUNT), onBack, bottomBarHeight, modifier) {
        KeyValueGroup(
            listOf(
                stringResource(R.string.account_key_server) to account.server,
                stringResource(R.string.account_key_user) to account.loginName,
            ),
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
    }
}

/**
 * The log out dialog (KO-06, 7.11): "Abmelden?". With waiting changes ([pendingChanges] above 0, the count includes
 * conflicts and rejected changes) it warns in bold with the number, and when the number is unknown (null) without one.
 * "Abbrechen" and back call [DialogActions.cancel][de.lulurobb.nckalender.state.DialogActions.cancel] (which runs
 * [onCancel] through the controller); "Abmelden" closes the dialog and calls [onConfirm].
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
                pendingChanges > 0 -> pluralStringResource(R.plurals.logout_pending_warning, pendingChanges, pendingChanges)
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
