package de.lulurobb.nckalender.ui.detail

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.ui.components.NcDialog
import de.lulurobb.nckalender.ui.components.NcDialogButton

/**
 * The series scope question (WH-05, DESIGN dummy `askScope`): "Nur dieser Termin", "Dieser und alle folgenden", "Alle
 * Termine" and as tonal full-width choices, "Abbrechen" as a text button below. Only the scopes in [allowed] are offered (`allowedScopes`,
 * 14.1 Nr. 13). [onPick] runs after the dialog is closed; "Abbrechen", tapping outside and back call [onCancel].
 */
@Composable
fun SeriesScopeDialog(
    purpose: ScopePurpose,
    allowed: List<SeriesScope>,
    onPick: (SeriesScope) -> Unit,
    onCancel: () -> Unit,
) {
    val options = DetailModel.SCOPE_ORDER.filter { it in allowed }
    NcDialog(
        title = stringResource(if (purpose == ScopePurpose.EDIT) R.string.scope_title_edit else R.string.scope_title_delete),
        onDismissRequest = onCancel,
        choices = options.map { scope -> NcDialogButton(stringResource(scope.label()), { onPick(scope) }) },
        buttons = listOf(NcDialogButton(stringResource(R.string.scope_cancel), onCancel)),
    )
}

private fun SeriesScope.label(): Int = when (this) {
    SeriesScope.THIS -> R.string.scope_this
    SeriesScope.THIS_AND_FOLLOWING -> R.string.scope_following
    SeriesScope.ALL -> R.string.scope_all
}

/** The scope question as an overlay of the app controller, so back closes it first (AN-18 rule 1). */
fun seriesScopeDialog(purpose: ScopePurpose, allowed: List<SeriesScope>, onPick: (SeriesScope) -> Unit): AppDialog =
    AppDialog { actions ->
        SeriesScopeDialog(
            purpose = purpose,
            allowed = allowed,
            onPick = {
                actions.close()
                onPick(it)
            },
            onCancel = actions.cancel,
        )
    }

/** "Termin löschen?" (TE-11) for an event that is not a series: [title] is shown in quotes, an empty one as "(Ohne Titel)". */
@Composable
fun DeleteEventDialog(title: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    NcDialog(
        title = stringResource(R.string.delete_title),
        text = stringResource(R.string.delete_text, title.ifBlank { stringResource(R.string.event_untitled) }),
        onDismissRequest = onCancel,
        buttons = listOf(
            NcDialogButton(stringResource(R.string.delete_cancel), onCancel),
            NcDialogButton(stringResource(R.string.delete_confirm), onConfirm, destructive = true),
        ),
    )
}

/** The delete confirmation as an overlay of the app controller. */
fun deleteEventDialog(title: String, onConfirm: () -> Unit): AppDialog = AppDialog { actions ->
    DeleteEventDialog(
        title = title,
        onConfirm = {
            actions.close()
            onConfirm()
        },
        onCancel = actions.cancel,
    )
}
