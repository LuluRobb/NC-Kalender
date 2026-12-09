package de.lulurobb.nckalender.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.update.UpdateState
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.components.NcSpinner
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The updates page (Einstellungen > Updates, UP-01 to UP-05, 10.3, DESIGN 5.11): the installed version (and the last
 * check when known) as a value group, and below it what the [UpdateState] needs.
 * - not set up: a calm note ("Update-Prüfung ist noch nicht eingerichtet."), the check button dimmed, no error look
 * - idle, up to date: the check button; up to date adds "Du nutzt die neueste Version."
 * - checking: a spinner line
 * - available: version, size and "Aktualisieren" (UP-02)
 * - downloading: percent and a progress bar
 * - needs install permission: the explanation and "Einstellung öffnen" (UP-03)
 * - installing: a spinner line (Android asks for the confirmation itself)
 * - failed: the reason; an operational outcome (offline, nothing newer) in the neutral look, a defect as a warning;
 *   the installed version stays unchanged (UP-05)
 */
@Composable
fun UpdatesScreen(
    state: UpdateScreenState,
    onCheck: () -> Unit,
    onInstall: () -> Unit,
    onOpenInstallPermission: () -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.UPDATES), onBack, bottomBarHeight, modifier) {
        val rows = buildList {
            add(stringResource(R.string.update_key_installed) to state.installedVersion)
            state.lastCheckAt?.let { add(stringResource(R.string.update_key_last_check) to dayTimeText(it)) }
        }
        KeyValueGroup(rows)
        when (val update = state.update) {
            UpdateState.NotConfigured -> {
                Column(Modifier.padding(top = 8.dp)) { NcNotice(stringResource(R.string.update_not_configured)) }
                CheckButton(onCheck, enabled = false)
            }
            is UpdateState.Idle -> CheckButton(onCheck, enabled = true)
            UpdateState.Checking -> {
                BusyLine(stringResource(R.string.update_checking))
                CheckButton(onCheck, enabled = false)
            }
            is UpdateState.UpToDate -> {
                Column(Modifier.padding(top = 8.dp)) { NcNotice(stringResource(R.string.update_up_to_date)) }
                CheckButton(onCheck, enabled = true)
            }
            is UpdateState.Available -> {
                OfferCard(update, state.installedVersion)
                WideButton(stringResource(R.string.update_install), onInstall, style = NcButtonStyle.Filled)
            }
            is UpdateState.Downloading -> DownloadCard(update)
            is UpdateState.NeedsInstallPermission -> {
                Column(Modifier.padding(top = 16.dp)) {
                    PermissionNote()
                }
                WideButton(stringResource(R.string.update_permission_open), onOpenInstallPermission, style = NcButtonStyle.Filled)
            }
            is UpdateState.Installing -> BusyLine(stringResource(R.string.update_installing_text, update.version))
            is UpdateState.Failed -> {
                Column(Modifier.padding(top = 8.dp)) {
                    NcNotice(updateFailureText(update.reason), warning = !update.reason.isCalm)
                    NcNotice(stringResource(R.string.update_failed_unchanged))
                }
                CheckButton(onCheck, enabled = true)
            }
        }
    }
}

@Composable
private fun CheckButton(onCheck: () -> Unit, enabled: Boolean) {
    WideButton(stringResource(R.string.update_check), onCheck, style = NcButtonStyle.Tonal, enabled = enabled)
}

/** A line with a spinner, for the states in which the page waits. */
@Composable
private fun BusyLine(text: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcSpinner()
        Text(text, style = NcTheme.type.body, color = NcTheme.colors.label2, modifier = Modifier.weight(1f))
    }
}

/** "Update verfügbar": the new version, what is installed and the size (UP-02). */
@Composable
private fun OfferCard(offer: UpdateState.Available, installed: String) {
    val colors = NcTheme.colors
    NcGroup(Modifier.padding(top = 16.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.update_available_title), style = NcTheme.type.titleSmall, color = colors.label)
            Text(stringResource(R.string.update_available_text, offer.version, installed), style = NcTheme.type.bodySmall, color = colors.label2)
            offer.sizeBytes?.let {
                Text(stringResource(R.string.update_available_size, sizeLabel(it)), style = NcTheme.type.bodySmall, color = colors.label2)
            }
        }
    }
}

/** The download: "Version 0.2.0 wird heruntergeladen ... 42 %" and the bar. */
@Composable
private fun DownloadCard(download: UpdateState.Downloading) {
    val percent = progressPercent(download.progress)
    NcGroup(Modifier.padding(top = 16.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                germanString(R.string.update_downloading, download.version, percent),
                style = NcTheme.type.body,
                color = NcTheme.colors.label,
            )
            ProgressBar(download.progress, stringResource(R.string.update_downloading_cd))
        }
    }
}

/** "Erlaubnis nötig" (UP-03): why Android asks for "Unbekannte Apps installieren". */
@Composable
private fun PermissionNote() {
    val colors = NcTheme.colors
    NcGroup {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.update_permission_title), style = NcTheme.type.titleSmall, color = colors.label)
            Text(stringResource(R.string.update_permission_text), style = NcTheme.type.bodySmall, color = colors.label2)
        }
    }
}
