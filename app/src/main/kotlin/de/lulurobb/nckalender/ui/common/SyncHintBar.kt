package de.lulurobb.nckalender.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.SyncHint
import de.lulurobb.nckalender.ui.components.NcSyncHint
import de.lulurobb.nckalender.ui.components.SyncHintTone
import de.lulurobb.nckalender.ui.icons.NcIcons

/** The text of a sync hint (SY-09). */
@Composable
fun SyncHint.text(): String = when (this) {
    SyncHint.AuthRejected -> stringResource(R.string.sync_hint_auth)
    SyncHint.Conflict -> stringResource(R.string.sync_hint_conflict)
    is SyncHint.Offline ->
        if (pendingCount > 0) pluralStringResource(R.plurals.sync_hint_offline_pending, pendingCount, pendingCount)
        else stringResource(R.string.sync_hint_offline)
    is SyncHint.Waiting -> pluralStringResource(R.plurals.sync_hint_waiting, pendingCount, pendingCount)
}

/** The icon of a sync hint: warning triangle, cloud off or the sync arrows. */
val SyncHint.icon: Int
    get() = when (this) {
        SyncHint.AuthRejected, SyncHint.Conflict -> NcIcons.Warning
        is SyncHint.Offline -> NcIcons.CloudOff
        is SyncHint.Waiting -> NcIcons.Sync
    }

/** The sync hint block for [hint] (see `syncHint`); a tap calls [onClick]. */
@Composable
fun SyncHintBar(hint: SyncHint, onClick: () -> Unit, modifier: Modifier = Modifier) {
    NcSyncHint(
        text = hint.text(),
        icon = hint.icon,
        tone = if (hint.isWarning) SyncHintTone.Warning else SyncHintTone.Neutral,
        onClick = onClick,
        modifier = modifier,
    )
}
