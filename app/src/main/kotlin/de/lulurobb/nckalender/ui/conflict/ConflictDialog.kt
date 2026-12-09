package de.lulurobb.nckalender.ui.conflict

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.DialogActions
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcDialog
import de.lulurobb.nckalender.ui.components.NcDialogButton
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Opens the conflict dialog (SY-08) from the tap on the sync hint "Konflikt - hier tippen zum Lösen" (SY-09) or from
 * the detail view: the dialog goes through the controller like every other dialog, so back, tap outside and the
 * layer order follow AN-18. A tap while the dialog is open, or with no conflict left, does nothing.
 */
class ConflictFlow(
    private val controller: AppController,
    private val scope: CoroutineScope,
    private val time: TimeSource = TimeSource(),
) {
    val model = ConflictModel(controller.platform, scope, controller.messages, onFinished = controller::closeDialog)

    fun open() {
        if (model.isOpen) return
        scope.launch {
            if (model.open()) controller.showDialog(conflictDialog(model, time))
        }
    }
}

/**
 * The dialog of a [ConflictModel] session. Back, tap outside and "Später" end the session through the cancel effect
 * and keep all undecided conflicts.
 */
fun conflictDialog(model: ConflictModel, time: TimeSource = TimeSource()): AppDialog =
    AppDialog(onCancel = model::later) { actions -> ConflictDialog(model, actions, time) }

/**
 * The conflict dialog (SY-08, 7.7, klickdummy "Konflikt"): the wide dialog with the two versions side by side ("Deine
 * Version", "Server-Version", title, date, time and location, differences marked) and the choices.
 *
 * - Both versions changed, or own deletion against a changed server version: one button under each column, "Später" below.
 * - Deleted on the server: the server column says "Termin gelöscht"; "Später", "Löschung übernehmen" and "Eigene
 *   Fassung behalten" stand one below the other (three buttons).
 * - Several conflicts: the title counts "Konflikt 1 von 2"; after a choice the next one replaces the content, after the
 *   last one the dialog closes.
 */
@Composable
fun ConflictDialog(model: ConflictModel, actions: DialogActions, time: TimeSource = TimeSource()) {
    val current by model.step.collectAsState()
    // The dialog stays composed for its exit animation after the session ended: keep showing the last conflict.
    var last by remember { mutableStateOf(current) }
    if (current != null) last = current
    val step = current ?: last ?: return
    val texts = rememberConflictTexts()
    val zone = time.zone
    val mine = step.conflict.mine?.let { texts.describe(it, zone) }
    val server = step.conflict.server?.let { texts.describe(it, zone) }
    val deletedText = stringResource(R.string.conflict_event_deleted)
    val enabled = !step.busy

    val choose = { choice: ConflictChoice -> if (enabled) model.choose(choice) }
    val later = NcDialogButton(stringResource(R.string.conflict_later), actions.cancel)
    val buttons = when (step.kind) {
        ConflictKind.DELETED_ON_SERVER -> listOf(
            later,
            NcDialogButton(stringResource(R.string.conflict_accept_deletion), { choose(ConflictChoice.TAKE_SERVER) }, destructive = true),
            NcDialogButton(stringResource(R.string.conflict_keep_own), { choose(ConflictChoice.KEEP_MINE) }),
        )
        ConflictKind.BOTH_CHANGED, ConflictKind.DELETED_LOCALLY -> listOf(later)
    }
    val intro = when (step.kind) {
        ConflictKind.BOTH_CHANGED -> R.string.conflict_intro_changed
        ConflictKind.DELETED_ON_SERVER -> R.string.conflict_intro_deleted
        ConflictKind.DELETED_LOCALLY -> R.string.conflict_intro_local_delete
    }
    NcDialog(
        title = if (step.total > 1) stringResource(R.string.conflict_title_n, step.position, step.total) else stringResource(R.string.conflict_title),
        onDismissRequest = actions.cancel,
        buttons = buttons,
        wide = true,
    ) {
        Text(stringResource(intro), style = NcTheme.type.bodySmall, color = NcTheme.colors.label2, modifier = Modifier.padding(bottom = 12.dp))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VersionColumn(
                heading = stringResource(R.string.conflict_mine),
                fields = mine,
                other = server,
                deletedText = deletedText,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                button = if (step.kind == ConflictKind.DELETED_ON_SERVER) {
                    null
                } else {
                    Choice(
                        stringResource(if (step.kind == ConflictKind.DELETED_LOCALLY) R.string.conflict_keep_deletion else R.string.conflict_keep_mine),
                        enabled,
                    ) { choose(ConflictChoice.KEEP_MINE) }
                },
            )
            VersionColumn(
                heading = stringResource(R.string.conflict_server),
                fields = server,
                other = mine,
                deletedText = deletedText,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                button = if (step.kind == ConflictKind.DELETED_ON_SERVER) {
                    null
                } else {
                    Choice(stringResource(R.string.conflict_take_server), enabled, primary = true) { choose(ConflictChoice.TAKE_SERVER) }
                },
            )
        }
    }
}

/** A choice button of a column; [primary] is the filled one ("Server übernehmen", like the dummy), the other is tonal. */
private class Choice(val text: String, val enabled: Boolean, val primary: Boolean = false, val onClick: () -> Unit)

/** The words of the dialog from the resources. */
@Composable
internal fun rememberConflictTexts(): ConflictTexts {
    val untitled = stringResource(R.string.conflict_untitled)
    val allDay = stringResource(R.string.conflict_all_day)
    val noValue = stringResource(R.string.conflict_no_value)
    val weekdays = stringArrayResource(R.array.conflict_weekdays_short).toList()
    val months = stringArrayResource(R.array.conflict_months_short).toList()
    return remember(untitled, allDay, noValue, weekdays, months) { ConflictTexts(untitled, allDay, noValue, weekdays, months) }
}

/**
 * One column of the comparison: a card (`group`, radius 12, 12 inside) with the heading and the four fields; a field
 * that differs from [other] has a `warning-soft` background. [fields] null = this side is a deletion ([deletedText],
 * marked as the difference). The [button] stands at the bottom of the card.
 */
@Composable
private fun VersionColumn(
    heading: String,
    fields: VersionFields?,
    other: VersionFields?,
    deletedText: String,
    modifier: Modifier,
    button: Choice?,
) {
    val colors = NcTheme.colors
    Column(modifier.background(colors.group, NcShapes.field).padding(12.dp)) {
        Text(
            heading,
            style = NcTheme.type.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.label,
            modifier = Modifier.semantics { this.heading() },
        )
        if (fields == null) {
            Field(null, deletedText, differs = true)
        } else {
            val diff = fields.differences(other)
            Field(stringResource(R.string.conflict_label_title), fields.title, diff.title)
            Field(stringResource(R.string.conflict_label_date), fields.date, diff.date)
            Field(stringResource(R.string.conflict_label_time), fields.time, diff.time)
            Field(stringResource(R.string.conflict_label_location), fields.location, diff.location)
        }
        if (button != null) {
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(12.dp))
            NcButton(
                button.text,
                button.onClick,
                Modifier.fillMaxWidth(),
                style = if (button.primary) NcButtonStyle.Filled else NcButtonStyle.Tonal,
                enabled = button.enabled,
                horizontalPadding = 8.dp,
            )
        }
    }
}

/** Label (12, `label-2`) above the value (14, `label`); a difference is marked and announced as such. */
@Composable
private fun Field(label: String?, value: String, differs: Boolean) {
    val colors = NcTheme.colors
    val differsText = stringResource(R.string.conflict_differs)
    Column(
        Modifier
            .padding(top = 6.dp)
            .semantics(mergeDescendants = true) { if (differs) stateDescription = differsText },
        horizontalAlignment = Alignment.Start,
    ) {
        if (label != null) Text(label, style = NcTheme.type.label, color = colors.label2)
        Text(
            value,
            style = NcTheme.type.bodySmall,
            color = colors.label,
            modifier = if (differs) Modifier.background(colors.warningSoft, NcShapes.bar).padding(horizontal = 4.dp) else Modifier,
        )
    }
}
