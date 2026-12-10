package de.lulurobb.nckalender.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcDialog
import de.lulurobb.nckalender.ui.components.NcDialogButton
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSectionHeader
import de.lulurobb.nckalender.ui.components.NcSelectRow
import de.lulurobb.nckalender.ui.components.NcTextButton
import de.lulurobb.nckalender.ui.theme.NcTheme

/** The choices of the sync interval (SY-06) in the order of the select menu. */
internal val INTERVAL_OPTIONS: List<SyncInterval> = listOf(SyncInterval.MIN_15, SyncInterval.HOUR_1, SyncInterval.MANUAL)

/**
 * The sync details (Einstellungen > Synchronisation, SY-05, SY-06, SY-10, 7.10, DESIGN 6.13): the figures as a value
 * group ("Letzter Sync", "Wartende Änderungen", "Konflikte" only when there are some, "Fehler", "Letzter Lauf" once a
 * run happened), the notes with "OK" (they stay until acknowledged), the rejected events with "Erneut versuchen" and
 * "Server-Version übernehmen" (7.7; "Vom Gerät entfernen" for an event the server never knew), then the interval select row and "Jetzt synchronisieren" (tonal, full width).
 */
@Composable
fun SyncDetailsScreen(
    state: SyncDetailsState,
    onInterval: (SyncInterval) -> Unit,
    onSyncNow: () -> Unit,
    onAcknowledge: (Long) -> Unit,
    onRetry: (ObjectId) -> Unit,
    onTakeServerVersion: (RejectedRow) -> Unit,
    onReload: () -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.SYNC), onBack, bottomBarHeight, modifier) {
        val rows = buildList {
            add(
                stringResource(R.string.sync_key_last_sync) to
                    (state.lastSyncAt?.let { dayTimeText(it) } ?: stringResource(R.string.sync_value_never)),
            )
            add(stringResource(R.string.sync_key_pending) to state.pendingCount.toString())
            if (state.conflictCount > 0) add(stringResource(R.string.sync_key_conflicts) to state.conflictCount.toString())
            add(stringResource(R.string.sync_key_error) to syncIssueText(state.issue))
            state.lastRun?.let { add(stringResource(R.string.sync_key_last_run) to runSummaryText(it)) }
        }
        KeyValueGroup(rows)
        if (state.notices.isNotEmpty()) {
            NcSectionHeader(stringResource(R.string.sync_section_notices))
            NcGroup {
                state.notices.forEachIndexed { index, notice ->
                    if (index > 0) NcRowDivider(startInset = 16.dp)
                    NoticeRow(notice, onAcknowledge = { onAcknowledge(notice.id) })
                }
            }
        }
        if (state.rejectedLoadFailed) {
            NcSectionHeader(stringResource(R.string.sync_section_rejected))
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 32.dp, end = 16.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.sync_rejected_load_failed),
                    style = NcTheme.type.bodySmall,
                    color = NcTheme.colors.danger,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                NcTextButton(stringResource(R.string.sync_rejected_reload), onReload)
            }
        } else if (state.rejected.isNotEmpty()) {
            NcSectionHeader(stringResource(R.string.sync_section_rejected))
            Text(
                stringResource(R.string.sync_rejected_note),
                style = NcTheme.type.bodySmall,
                color = NcTheme.colors.label2,
                modifier = Modifier.padding(start = 32.dp, end = 32.dp, bottom = 8.dp),
            )
            NcGroup {
                state.rejected.forEachIndexed { index, row ->
                    if (index > 0) NcRowDivider(startInset = 16.dp)
                    RejectedItem(row, onRetry = { onRetry(row.objectId) }, onTakeServerVersion = { onTakeServerVersion(row) })
                }
            }
        }
        NcGroup(Modifier.padding(top = 16.dp)) {
            NcSelectRow(
                title = stringResource(R.string.sync_label_interval),
                options = INTERVAL_OPTIONS,
                selected = state.interval,
                optionText = { intervalText(it) },
                onSelect = onInterval,
            )
        }
        WideButton(
            text = stringResource(if (state.running) R.string.sync_now_running else R.string.sync_now),
            onClick = onSyncNow,
            enabled = !state.running,
        )
    }
}

/** A note of the list (SY-07): the text and "OK". */
@Composable
private fun NoticeRow(notice: Notice, onAcknowledge: () -> Unit) {
    val description = stringResource(R.string.sync_notice_ok_cd)
    Row(
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = NcTheme.dimens.listRow).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(noticeText(notice), style = NcTheme.type.bodySmall, color = NcTheme.colors.label, modifier = Modifier.weight(1f))
        NcTextButton(
            stringResource(R.string.sync_notice_ok),
            onAcknowledge,
            Modifier.semantics { contentDescription = description },
        )
    }
}

/** A rejected event (7.7): title, when and where, and the two actions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RejectedItem(row: RejectedRow, onRetry: () -> Unit, onTakeServerVersion: () -> Unit) {
    val colors = NcTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            row.title.ifBlank { stringResource(R.string.sync_rejected_untitled) },
            style = NcTheme.type.body,
            color = colors.label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val whenText = rejectedWhenText(row)
        Text(
            row.calendarName?.let { stringResource(R.string.sync_rejected_with_calendar, whenText, it) } ?: whenText,
            style = NcTheme.type.bodySmall,
            color = colors.label2,
        )
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NcButton(stringResource(R.string.sync_rejected_retry), onRetry, style = NcButtonStyle.Tonal, small = true, enabled = !row.busy)
            NcButton(
                stringResource(if (row.knownToServer) R.string.sync_rejected_take_server else R.string.sync_rejected_remove_local),
                onTakeServerVersion,
                style = NcButtonStyle.Outlined,
                small = true,
                enabled = !row.busy,
            )
        }
    }
}

@Composable
private fun rejectedWhenText(row: RejectedRow): String {
    val date = formatShortDate(row.date)
    return if (row.time == null) {
        stringResource(R.string.sync_rejected_all_day, date)
    } else {
        stringResource(R.string.sync_rejected_timed, date, formatClock(row.time))
    }
}

/**
 * "Server-Version übernehmen?" (7.7): the local version of the event is dropped, so the page asks first. For an event
 * the server never knew ([knownToServer] false) there is no server version: the dialog says that the event is removed
 * from this device and the button reads "Vom Gerät entfernen". "Abbrechen" or back leave everything as it is; the
 * confirming button closes the dialog and calls [onConfirm].
 */
fun takeServerVersionDialog(title: String, knownToServer: Boolean, onConfirm: () -> Unit): AppDialog = AppDialog { actions ->
    NcDialog(
        title = stringResource(if (knownToServer) R.string.sync_take_server_title else R.string.sync_remove_local_title),
        text = if (knownToServer) stringResource(R.string.sync_take_server_text, title) else stringResource(R.string.sync_remove_local_text),
        onDismissRequest = actions.cancel,
        buttons = listOf(
            NcDialogButton(stringResource(R.string.sync_take_server_cancel), actions.cancel),
            NcDialogButton(
                text = stringResource(if (knownToServer) R.string.sync_take_server_confirm else R.string.sync_rejected_remove_local),
                onClick = {
                    actions.close()
                    onConfirm()
                },
                destructive = true,
            ),
        ),
    )
}
