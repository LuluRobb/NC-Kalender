package de.lulurobb.nckalender.ui.form

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.state.AppSheet
import de.lulurobb.nckalender.ui.components.NcListRow
import de.lulurobb.nckalender.ui.components.NcSheetTitle
import de.lulurobb.nckalender.ui.theme.NcTheme
import androidx.compose.foundation.layout.ColumnScope
import java.time.ZoneId

/**
 * The content of the "+ Erinnerung" sheet (ER-01, DESIGN 6.9): the title and one 56 high row per reminder that is not in
 * the form yet; a tap picks it. [options] come from `FormModel.reminderOptions`, so only the kind of the event is offered.
 */
@Composable
fun ColumnScope.ReminderSheetContent(
    options: List<ReminderSpec>,
    onPick: (ReminderSpec) -> Unit,
    zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    val texts = rememberEventTexts(zone)
    NcSheetTitle(stringResource(R.string.rem_sheet_title))
    if (options.isEmpty()) {
        Text(
            stringResource(R.string.rem_sheet_all_added),
            style = NcTheme.type.bodySmall,
            color = NcTheme.colors.label2,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
    options.forEach { spec -> NcListRow(texts.reminders.text(spec), onClick = { onPick(spec) }) }
}

/** The sheet as an overlay of the app controller (back, scrim and the handle close it, AN-18 rule 2). */
fun reminderSheet(options: List<ReminderSpec>, title: String, zone: () -> ZoneId, onPick: (ReminderSpec) -> Unit): AppSheet =
    AppSheet { ReminderSheetContent(options, onPick, zone) }.titled(title)
