package de.lulurobb.nckalender.ui.detail

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.AppSheet
import de.lulurobb.nckalender.ui.components.NcListRow
import de.lulurobb.nckalender.ui.components.NcSheetTitle
import de.lulurobb.nckalender.ui.icons.NcIcons

/** The content of the sheet "Termin teilen" (TE-10, DESIGN 6.11): the title and the two rows "Als .ics-Datei" and "Als Text". */
@Composable
fun ColumnScope.ShareSheetContent(onFile: () -> Unit, onText: () -> Unit) {
    NcSheetTitle(stringResource(R.string.share_title))
    NcListRow(stringResource(R.string.share_as_file), icon = NcIcons.Share, onClick = onFile)
    NcListRow(stringResource(R.string.share_as_text), icon = NcIcons.Copy, onClick = onText)
}

/** The sheet as an overlay of the app controller (back, scrim and the handle close it); [title] is the title screen readers announce. */
fun shareSheet(title: String, onFile: () -> Unit, onText: () -> Unit): AppSheet =
    AppSheet { ShareSheetContent(onFile, onText) }.titled(title)
