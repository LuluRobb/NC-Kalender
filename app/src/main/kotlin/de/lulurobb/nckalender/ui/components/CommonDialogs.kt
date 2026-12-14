package de.lulurobb.nckalender.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * "Änderungen verwerfen?" (AN-18 rule 5, DESIGN 6.9): shown when back closes a form with unsaved changes. "Weiter
 * bearbeiten" cancels (the form stays), "Verwerfen" runs [onDiscard] (the form is closed).
 */
fun discardChangesDialog(onDiscard: () -> Unit): AppDialog = AppDialog { actions ->
    NcDialog(
        title = stringResource(R.string.dialog_discard_title),
        text = stringResource(R.string.dialog_discard_text),
        onDismissRequest = actions.cancel,
        buttons = listOf(
            NcDialogButton(stringResource(R.string.dialog_discard_keep), actions.cancel),
            NcDialogButton(
                text = stringResource(R.string.dialog_discard_confirm),
                onClick = {
                    actions.close()
                    onDiscard()
                },
                destructive = true,
            ),
        ),
    )
}

/**
 * The one-time notice about an account (KO-09, DESIGN 8): shown after a start with an account when the data of an account was
 * deleted at the server's instruction ([wiped]) or the app password of a logged out account could not be ended on the server
 * ([revokeFailed], the device entry can be removed there). Only a text and "OK": "OK" runs [onConfirm] (the flags are cleared there);
 * back or a tap outside only closes the dialog and runs [onCancel], so the notice stays pending and comes again at the next start.
 */
fun accountNoticeDialog(wiped: Boolean, revokeFailed: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit): AppDialog =
    AppDialog(onCancel = onCancel) { actions ->
        val texts = listOfNotNull(
            if (wiped) stringResource(R.string.dialog_account_notice_wiped) else null,
            if (revokeFailed) stringResource(R.string.setup_notice_revoke_failed) else null,
        )
        NcDialog(
            title = null,
            onDismissRequest = actions.cancel,
            buttons = listOf(
                NcDialogButton(
                    text = stringResource(R.string.dialog_account_notice_ok),
                    onClick = {
                        actions.close()
                        onConfirm()
                    },
                ),
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                texts.forEach { Text(it, style = NcTheme.type.body, color = NcTheme.colors.label) }
            }
        }
    }
