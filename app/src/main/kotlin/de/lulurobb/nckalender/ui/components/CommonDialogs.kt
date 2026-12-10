package de.lulurobb.nckalender.ui.components

import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.AppDialog

/**
 * "Änderungen verwerfen?" (AN-18 rule 5, DESIGN 5.9): shown when back closes a form with unsaved changes. "Weiter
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
