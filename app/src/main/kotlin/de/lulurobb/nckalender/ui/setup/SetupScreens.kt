package de.lulurobb.nckalender.ui.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.SetupStep
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.ncContentWidth
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.components.NcSpinner
import de.lulurobb.nckalender.ui.components.NcTextField
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The setup screens (KO-02 to KO-05, ER-07) for one [SetupStep] of the route: the server entry, the checking, waiting and
 * discovery steps, or the permission page. Drawn from the [model]s; [onCancel] is the back action of the app controller
 * (`AppController.onBack`), because leaving a re-login also has to return to the main view (9.2); [onFinishPermissions]
 * is `AppController.finishPermissions`.
 *
 * The screen also does the two things of the flow that need the activity: it tells the platform when the app is visible
 * (polling runs only then, 7.2 step 6) and it opens the login page in the browser once ([LoginBrowser], also
 * [LocalLoginBrowser]).
 */
@Composable
fun SetupRoute(
    step: SetupStep,
    model: SetupModel,
    permissionsModel: PermissionsModel,
    onCancel: () -> Unit,
    onFinishPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    SetupSideEffects(model, state.pendingBrowserUrl)
    when (step) {
        SetupStep.PERMISSIONS -> PermissionsRoute(permissionsModel, onFinishPermissions, modifier)
        SetupStep.SERVER_ENTRY, SetupStep.WAITING -> {
            // The short discovery step has no cancel: back does nothing (it would otherwise leave a half set up account).
            BackHandler(enabled = state.screen.blocksBack) {}
            SetupScreenContent(state, model, onCancel, modifier)
        }
    }
}

/** Draws the screen of [state] (the screen follows the platform state, not the route step, so an exit animation shows no half state). */
@Composable
internal fun SetupScreenContent(state: SetupUiState, model: SetupModel, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    when (val screen = state.screen) {
        is SetupScreen.Entry -> {
            LaunchedEffect(state.notices) { model.noticesShown() }
            ServerEntryScreen(
                state = state,
                entry = screen,
                onAddressChange = model::onAddressChange,
                onSubmit = model::submit,
                onLater = onCancel,
                modifier = modifier,
            )
        }
        is SetupScreen.Checking -> ProgressScreen(
            title = stringResource(R.string.setup_checking_title),
            status = stringResource(R.string.setup_checking_status),
            modifier = modifier,
            onCancel = onCancel,
        )
        is SetupScreen.Waiting -> WaitingScreen(screen, state.browserFailed, model::reopenBrowser, onCancel, modifier)
        is SetupScreen.Discovering -> ProgressScreen(
            title = stringResource(R.string.setup_discovering_title),
            status = stringResource(R.string.setup_discovering_status),
            modifier = modifier,
            onCancel = null,
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Server entry
// ---------------------------------------------------------------------------------------------------------------

/**
 * The server entry (KO-02, DESIGN 6.19): no bar, 56 below the status bar, 24 at the sides, left aligned: the app name,
 * the title, the field "Serveradresse" with its help text, the error, the button "Im Browser anmelden". The footer line
 * sits at the bottom. The keyboard action "Go" submits. At a re-login (KO-04) there is no field: the stored address is
 * shown as text and a second button "Später" leaves the screen. In the add mode (KO-08, [SetupUiState.returnToName]) a line
 * "Zurück zu <Name>" stands above the title and the hint about the browser session below the field; both the line and back
 * call [onLater], which the app turns into the cancel of the add.
 */
@Composable
internal fun ServerEntryScreen(
    state: SetupUiState,
    entry: SetupScreen.Entry,
    onAddressChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onLater: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val submit = {
        keyboard?.hide()
        focus.clearFocus()
        onSubmit()
    }
    val addName = state.returnToName?.takeUnless { entry.relogin }
    SetupFrame(modifier, top = addName?.let { name -> { AddModeBack(name, onLater) } }) {
        SetupBrand()
        SetupTitle(stringResource(if (entry.relogin) R.string.setup_relogin_title else R.string.setup_title))
        Spacer(Modifier.height(32.dp))
        state.notices.forEach { notice ->
            HintBox(stringResource(notice.textRes))
            Spacer(Modifier.height(16.dp))
        }
        val errorText = entry.error?.takeUnless { entry.addressConfirmation }?.let { stringResource(it.messageRes(entry.relogin)) }
        if (entry.relogin) {
            ReloginBody(entry.address, errorText)
        } else {
            NcTextField(
                value = entry.address,
                onValueChange = onAddressChange,
                label = stringResource(R.string.setup_field_label),
                placeholder = stringResource(R.string.setup_field_placeholder),
                error = errorText,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { submit() }),
            )
            if (addName != null) {
                Text(
                    stringResource(R.string.setup_add_browser_hint),
                    style = NcTheme.type.bodySmall,
                    color = NcTheme.colors.label2,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
        if (entry.addressConfirmation && entry.error != null) {
            Spacer(Modifier.height(16.dp))
            HintBox(stringResource(entry.error.messageRes(entry.relogin)), warning = true, announce = true)
        }
        if (state.deviceEntryMayRemain) {
            Spacer(Modifier.height(16.dp))
            HintBox(stringResource(R.string.setup_hint_device_entry), warning = true, announce = true)
        }
        Spacer(Modifier.height(16.dp))
        if (entry.loginOffered) {
            NcButton(stringResource(R.string.setup_button_login), submit, wide = true, icon = NcIcons.Login)
        }
        if (entry.relogin) {
            if (entry.loginOffered) {
                Spacer(Modifier.height(8.dp))
                NcButton(stringResource(R.string.setup_relogin_later), onLater, style = NcButtonStyle.Tonal, wide = true)
            } else {
                // Without the login button "Später" is the main action.
                NcButton(stringResource(R.string.setup_relogin_later), onLater, wide = true)
            }
        }
    }
}

/** The text of a re-login: why, which server (not editable, KO-04), and the error. */
@Composable
private fun ColumnScope.ReloginBody(address: String, errorText: String?) {
    val colors = NcTheme.colors
    Text(stringResource(R.string.setup_relogin_text), style = NcTheme.type.body, color = colors.label2)
    Spacer(Modifier.height(16.dp))
    Row(
        Modifier
            .fillMaxWidth()
            .clip(NcShapes.field)
            .background(colors.group)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.setup_relogin_server), style = NcTheme.type.body, color = colors.label2)
        Text(address, style = NcTheme.type.body, color = colors.label, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
    }
    if (errorText != null) {
        Text(
            errorText,
            style = NcTheme.type.bodySmall,
            color = colors.danger,
            modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Checking, waiting, discovery
// ---------------------------------------------------------------------------------------------------------------

/**
 * Waiting for the browser (KO-02, DESIGN 6.19): the same grid, the explanation, the spinner with "Warte auf Bestätigung
 * ...", the buttons "Anmeldeseite noch einmal öffnen" and "Abbrechen". The status line is a live region. While the
 * server cannot be reached the hint of KO-05 appears; the app keeps polling.
 */
@Composable
internal fun WaitingScreen(
    screen: SetupScreen.Waiting,
    browserFailed: Boolean,
    onReopen: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SetupFrame(modifier) {
        SetupBrand()
        SetupTitle(stringResource(R.string.setup_waiting_title))
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.setup_waiting_text), style = NcTheme.type.body, color = NcTheme.colors.label2)
        Spacer(Modifier.height(24.dp))
        StatusRow(stringResource(R.string.setup_waiting_status))
        if (screen.serverUnreachable) {
            Spacer(Modifier.height(16.dp))
            HintBox(stringResource(R.string.setup_waiting_unreachable), warning = true, announce = true)
        }
        if (browserFailed) {
            Spacer(Modifier.height(16.dp))
            HintBox(stringResource(R.string.setup_browser_failed), warning = true, announce = true)
        }
        Spacer(Modifier.height(24.dp))
        // Opening the login page again is the way forward, so it is the stronger button; "Abbrechen" is the quiet one.
        NcButton(stringResource(R.string.setup_waiting_reopen), onReopen, style = NcButtonStyle.Tonal, wide = true, icon = NcIcons.External)
        Spacer(Modifier.height(8.dp))
        NcButton(stringResource(R.string.setup_waiting_cancel), onCancel, style = NcButtonStyle.Outlined, wide = true)
    }
}

/** The steps with a spinner and one status line: checking the address, setting up the account. [onCancel] null shows no button. */
@Composable
internal fun ProgressScreen(title: String, status: String, onCancel: (() -> Unit)?, modifier: Modifier = Modifier) {
    SetupFrame(modifier) {
        SetupBrand()
        SetupTitle(title)
        Spacer(Modifier.height(32.dp))
        StatusRow(status)
        if (onCancel != null) {
            Spacer(Modifier.height(24.dp))
            NcButton(stringResource(R.string.setup_waiting_cancel), onCancel, style = NcButtonStyle.Tonal, wide = true)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Parts
// ---------------------------------------------------------------------------------------------------------------

/**
 * The grid of the login screens (DESIGN 6.19): 56 below the status bar, 24 at the sides, the footer line "Inoffizielle App
 * für Nextcloud, GPLv3" at the bottom (12, `label-3`). The content scrolls and lifts above the keyboard, so the button
 * stays reachable on a small screen. [top] is the way back line of the add mode (KO-08), 48 dp high.
 */
@Composable
internal fun SetupFrame(modifier: Modifier = Modifier, top: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .background(NcTheme.colors.bg)
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .ncContentWidth()
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // The add mode puts its 48 dp way back line above the content, so brand and title keep their place (8 + 48 = 56).
                Column(Modifier.padding(top = if (top == null) 56.dp else 8.dp, bottom = 24.dp)) {
                    top?.invoke(this)
                    content()
                }
            }
        }
    }
}

/** The way back of the add mode (KO-08, DESIGN 6.19): the arrow and "Zurück zu <Name>" in 14 `accent-ink`, 48 dp high, one button for screen readers. */
@Composable
private fun AddModeBack(name: String, onClick: () -> Unit) {
    val colors = NcTheme.colors
    Row(
        Modifier
            .height(48.dp)
            .ncFocusRing(NcShapes.field)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcIcon(NcIcons.Back, contentDescription = null, tint = colors.accentInk, size = 20.dp)
        Text(stringResource(R.string.setup_add_back, name), style = NcTheme.type.bodySmallMedium, color = colors.accentInk)
    }
}

/** "NC Kalender" 14/600 in the accent above the title of the login screens. */
@Composable
internal fun SetupBrand() {
    Text(stringResource(R.string.setup_brand), style = NcTheme.type.button, color = NcTheme.colors.accentInk)
}

/** The title of the login screens, 32/40, a heading for screen readers. */
@Composable
internal fun SetupTitle(text: String) {
    Text(text, style = NcTheme.type.display, color = NcTheme.colors.label, modifier = Modifier.padding(top = 4.dp).semantics { heading() })
}

/** The spinner (24) with a status text; a live region, so a screen reader says the new state. */
@Composable
private fun StatusRow(text: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcSpinner()
        Text(text, style = NcTheme.type.body, color = NcTheme.colors.label)
    }
}

/** A hint area (DESIGN 6.8): `fill-3`, or the warning tone with [warning]; [announce] makes it a live region. */
@Composable
internal fun HintBox(text: String, warning: Boolean = false, announce: Boolean = false) {
    val colors = NcTheme.colors
    Text(
        text,
        style = NcTheme.type.bodySmall,
        color = colors.label,
        modifier = Modifier
            .fillMaxWidth()
            .clip(NcShapes.field)
            .background(if (warning) colors.warningSoft else colors.fill3)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .then(if (announce) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
    )
}
