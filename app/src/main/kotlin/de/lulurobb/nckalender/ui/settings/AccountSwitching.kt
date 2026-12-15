package de.lulurobb.nckalender.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.components.NcSpinner
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The overlay of a running account switch at the root of the app (KO-07, DESIGN 6.13): while [model] reports a switch it shows
 * [SwitchingOverlay], whichever screen or sheet started it (the account sheet or the page "Konten verwalten"), and back does nothing.
 * Compose it after the app root, so its back handler wins over the one of the root.
 */
@Composable
fun AccountSwitchingHost(model: AccountsModel) {
    val state by model.state.collectAsState()
    val switching = state.switching
    BackHandler(enabled = switching != null) {}
    if (switching != null) SwitchingOverlay(switching.shownName())
}

/**
 * The overlay of a running account switch (DESIGN 6.13, KO-07): a window of its own over the whole screen (also over the navigation
 * bar), the spinner with "Wechsle zu <Name> ...", a live region for screen readers. It takes every tap and back, so nothing can be started
 * while the app restarts.
 */
@Composable
private fun SwitchingOverlay(name: String) {
    val colors = NcTheme.colors
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.bg.copy(alpha = 0.94f))
                .pointerInput(Unit) { detectTapGestures { } },
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NcSpinner()
                Text(stringResource(R.string.account_switching, name), style = NcTheme.type.body, color = colors.label)
            }
        }
    }
}
