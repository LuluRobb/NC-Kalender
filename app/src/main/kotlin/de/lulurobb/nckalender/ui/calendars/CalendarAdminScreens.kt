package de.lulurobb.nckalender.ui.calendars

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcBarButton
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcDialog
import de.lulurobb.nckalender.ui.components.NcDialogButton
import de.lulurobb.nckalender.ui.components.NcFieldLabel
import de.lulurobb.nckalender.ui.components.NcFooterBar
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcLargeTitle
import de.lulurobb.nckalender.ui.components.NcSpinner
import de.lulurobb.nckalender.ui.components.NcSwitchRow
import de.lulurobb.nckalender.ui.components.NcTextButton
import de.lulurobb.nckalender.ui.components.NcTextField
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.TopBarTitleAlign
import de.lulurobb.nckalender.ui.components.ncContentWidth
import de.lulurobb.nckalender.ui.drawer.CIRCLE_MARGIN
import de.lulurobb.nckalender.ui.drawer.CIRCLE_SIZE_LARGE
import de.lulurobb.nckalender.ui.drawer.ColorCircle
import de.lulurobb.nckalender.ui.drawer.colorOptions
import de.lulurobb.nckalender.ui.drawer.paletteIndexOf
import de.lulurobb.nckalender.ui.drawer.sameColor
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.settings.SettingsFrame
import de.lulurobb.nckalender.ui.setup.rememberPermissionActions
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * Places that later stage-2 packages fill on the calendar settings screen (KA-08). Each is null until its package
 * provides it; null shows nothing.
 *
 * @property notifications ER-08: "Bei Änderungen durch andere benachrichtigen" (shared and group calendars only).
 * @property shares FR-01/FR-02 (and FR-03): "Freigaben" and "Öffentlicher Link" (own calendars only).
 */
class CalendarSettingsSlots(
    val notifications: (@Composable ColumnScope.(CalendarSettingsState) -> Unit)? = null,
    val shares: (@Composable ColumnScope.(CalendarSettingsState) -> Unit)? = null,
)

/**
 * `AppRoute.CalendarSettings` (KA-08): follows the calendar; when it disappears (deleted here, or removed by a sync) the
 * screen closes itself.
 */
@Composable
fun CalendarSettingsRoute(
    id: CalendarId,
    model: CalendarAdminModel,
    controller: AppController,
    slots: CalendarSettingsSlots = CalendarSettingsSlots(),
) {
    val flow = remember(id) { model.settings(id) }
    // ER-08: the notification switch fills the slot of shared and group calendars unless a caller brings its own.
    // FR-01, FR-02: the entry to "Freigaben" fills the slot of own calendars likewise.
    val permissions = rememberPermissionActions(onChanged = {})
    val effective = CalendarSettingsSlots(
        notifications = slots.notifications ?: {
            ChangeNotificationSwitch(it) { enabled ->
                model.setNotifyChanges(id, enabled)
                // Without the notification permission the existing permission flow starts (runtime request, then the settings).
                if (enabled && !model.notificationsAllowed()) permissions.openNotifications()
            }
        },
        shares = slots.shares ?: { SharesEntry(onOpen = { controller.openShares(id) }) },
    )
    val state by flow.collectAsState(initial = model.current(id))
    val busy by model.busy.collectAsState()
    val pending by model.pendingColors.collectAsState()
    LaunchedEffect(state == null) { if (state == null) model.closeIfTop(InAppScreen.CalendarSettings(id)) }
    val current = state ?: return
    CalendarSettingsScreen(
        state = current,
        busy = busy,
        pendingColor = pending[id],
        onBack = controller::popScreen,
        onRename = { model.rename(id, it) },
        onColor = { color, alsoOnServer -> model.pickColor(id, color, alsoOnServer) },
        onResetColor = { model.resetLocalColor(id) },
        onPushColor = { model.pushColorToServer(id) },
        onVisible = { model.setVisible(id, it) },
        onDelete = { model.requestDelete(id) },
        slots = effective,
        onRemoveSubscription = { model.requestRemoveSubscription(id) },
    )
}

/**
 * The calendar settings (KA-08, DESIGN 6.1), a view screen with the calendar name as large title.
 *
 * - Own calendar: field "Name" (saved when the field is left, KA-04; Done on the keyboard leaves it), "Farbe" (KA-03)
 *   with the switch "Farbe auch auf dem Server ändern" (on every time the screen opens: a pick goes to the server, off:
 *   only on this device), "Anzeigen" (KA-02), the [CalendarSettingsSlots.shares] slot and the footer "Kalender löschen"
 *   (KA-05).
 * - Shared or group calendar: owner and rights as text, colour, "Anzeigen" and the [CalendarSettingsSlots.notifications]
 *   slot. No rename, no delete.
 * - [busy]: a server action runs ("Wird gespeichert …"); the server actions are disabled meanwhile.
 * - [pendingColor]: a colour on its way to the server, shown as the selected circle until the answer is there.
 * - [onColor] gets the picked colour and whether it should also go to the server.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarSettingsScreen(
    state: CalendarSettingsState,
    busy: Boolean,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onColor: (Int, Boolean) -> Unit,
    onResetColor: () -> Unit,
    onPushColor: () -> Unit,
    onVisible: (Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    slots: CalendarSettingsSlots = CalendarSettingsSlots(),
    onRemoveSubscription: () -> Unit = {},
    pendingColor: Int? = null,
) {
    val colors = NcTheme.colors
    // The name of the button is its visible text; this is what a tap does (WCAG 2.5.3: the name contains the label).
    val resetDescription = stringResource(R.string.calsettings_color_reset_cd)
    // Not persisted beyond the screen: it starts on every time the screen opens (it survives rotation only).
    var colorToServer by rememberSaveable(state.id.value) { mutableStateOf(true) }
    val footer: Dp = if (state.own || state.subscription) FOOTER_HEIGHT + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
    Box(modifier.fillMaxSize()) {
        SettingsFrame(onBack, bottomBarHeight = footer) { padding ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).ncContentWidth().padding(padding)) {
                TitleWithBusy(state.name, busy)
                if (state.own) {
                    NameField(state, busy, onRename)
                } else if (state.subscription) {
                    SubscriptionInfo(state)
                } else if (state.system) {
                    Text(
                        stringResource(R.string.calsettings_system),
                        style = NcTheme.type.bodySmall,
                        color = colors.label2,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                } else {
                    val owner = state.ownerName?.let { stringResource(R.string.calsettings_shared_by, it) }
                        ?: stringResource(R.string.calsettings_shared)
                    val rights = stringResource(if (state.readOnly) R.string.calsettings_read_only else R.string.calsettings_read_write)
                    Text(
                        "$owner\n$rights",
                        style = NcTheme.type.bodySmall,
                        color = colors.label2,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                // A label above content that is no group (the circles) stands 16 from the edge like "Name" (DESIGN 4, 6.1).
                NcFieldLabel(stringResource(R.string.calsettings_color), top = 24.dp)
                ColorChoice(pendingColor ?: state.color) { onColor(it, colorToServer && state.own) }
                if (state.hasColorOverride) {
                    // A small text button under the circles; the 12 dp inner padding puts the text at the 16 dp edge.
                    NcTextButton(
                        stringResource(R.string.calsettings_color_reset),
                        onClick = onResetColor,
                        modifier = Modifier.padding(start = 4.dp),
                        onClickLabel = resetDescription,
                        height = NcTheme.dimens.touchTarget,
                    )
                }
                if (state.own) {
                    NcGroup(Modifier.padding(top = 8.dp)) {
                        NcSwitchRow(
                            stringResource(R.string.calsettings_color_to_server),
                            checked = colorToServer,
                            onCheckedChange = {
                                colorToServer = it
                                // Turning it on while this device holds its own colour sends that colour now.
                                if (it && state.hasColorOverride) onPushColor()
                            },
                        )
                    }
                }
                NcGroup(Modifier.padding(top = 24.dp)) {
                    NcSwitchRow(stringResource(R.string.calsettings_visible), checked = !state.hidden, onCheckedChange = onVisible)
                }
                // Slots of later packages (ER-08 for shared calendars, FR-01 to FR-03 for own ones).
                if (state.own) {
                    slots.shares?.invoke(this, state)
                } else if (!state.subscription && !state.system) {
                    slots.notifications?.invoke(this, state)
                }
            }
        }
        if (state.subscription) {
            NcFooterBar(Modifier.align(Alignment.BottomCenter)) {
                NcButton(
                    text = stringResource(R.string.subsettings_remove),
                    onClick = onRemoveSubscription,
                    style = NcButtonStyle.OutlinedDestructive,
                    wide = true,
                    enabled = !busy,
                    icon = NcIcons.Delete,
                )
            }
        }
        if (state.own) {
            NcFooterBar(Modifier.align(Alignment.BottomCenter)) {
                NcButton(
                    text = stringResource(R.string.calsettings_delete),
                    onClick = onDelete,
                    style = NcButtonStyle.OutlinedDestructive,
                    wide = true,
                    enabled = !busy,
                    icon = NcIcons.Delete,
                )
            }
        }
    }
}

/**
 * ER-08: the switch "Bei Änderungen durch andere benachrichtigen" (default off) for the slot
 * [CalendarSettingsSlots.notifications]; the setting is stored on this device only.
 */
@Composable
fun ChangeNotificationSwitch(state: CalendarSettingsState, onChange: (Boolean) -> Unit) {
    NcGroup(Modifier.padding(top = 24.dp)) {
        NcSwitchRow(stringResource(R.string.calsettings_notify), checked = state.notifyChanges, onCheckedChange = onChange)
    }
}

/** Footer bar without the system inset: 12 + 48 + 12 and the 1 px separator. */
private val FOOTER_HEIGHT = 73.dp

/**
 * The large title with the saving indicator at its end: a small spinner (a polite live region with the text "Wird
 * gespeichert …") that takes no row of its own, so the form does not move when an action starts. The room for it is
 * always reserved, so the title does not reflow either.
 */
@Composable
private fun TitleWithBusy(title: String, busy: Boolean) {
    val saving = stringResource(R.string.calsettings_saving)
    Box {
        NcLargeTitle(title, Modifier.padding(end = 28.dp))
        if (busy) {
            NcSpinner(
                Modifier
                    // On the first title line: 8 dp above the title plus half of (36 dp line - 16 dp spinner).
                    .align(Alignment.TopEnd)
                    .padding(top = 18.dp, end = 16.dp)
                    .semantics {
                        contentDescription = saving
                        liveRegion = LiveRegionMode.Polite
                        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                    },
                size = 16.dp,
            )
        }
    }
}

@Composable
internal fun BusyRow() {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        NcSpinner(size = 16.dp)
        Text(
            stringResource(R.string.calsettings_saving),
            style = NcTheme.type.label,
            color = NcTheme.colors.label2,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/**
 * The name field of an own calendar: saved when it loses the focus (DESIGN 12.3). The text follows the stored name; after
 * a failed rename it shows the stored name again.
 */
@Composable
private fun NameField(state: CalendarSettingsState, busy: Boolean, onRename: (String) -> Unit) {
    var text by remember(state.name) { mutableStateOf(state.name) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    LaunchedEffect(busy, state.name) { if (!busy && !focused) text = state.name }
    NcTextField(
        value = text,
        onValueChange = { text = it },
        label = stringResource(R.string.calsettings_name),
        enabled = !busy,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .onFocusChanged {
                if (focused && !it.hasFocus) onRename(text)
                focused = it.hasFocus
            },
    )
}

/** The colour circles of 36 (KA-03, DESIGN 6.1): the palette, with the current colour first when it is not part of it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorChoice(current: Int, onPick: (Int) -> Unit) {
    val names = stringArrayResource(R.array.drawer_color_names)
    val custom = stringResource(R.string.drawer_color_custom)
    FlowRow(Modifier.fillMaxWidth().padding(start = 16.dp - CIRCLE_MARGIN, end = 16.dp).selectableGroup()) {
        for (color in colorOptions(current)) {
            val name = paletteIndexOf(color)?.let { names.getOrNull(it) } ?: custom
            ColorCircle(color, name, selected = sameColor(color, current), size = CIRCLE_SIZE_LARGE) { onPick(color) }
        }
    }
}

/** `AppRoute.NewCalendar` (KA-04): name and colour survive rotation. */
@Composable
fun NewCalendarRoute(model: CalendarAdminModel, controller: AppController) {
    var name by rememberSaveable { mutableStateOf("") }
    var color by rememberSaveable { mutableStateOf(model.suggestedColor()) }
    val busy by model.busy.collectAsState()
    NewCalendarScreen(
        name = name,
        color = color,
        busy = busy,
        onName = { name = it },
        onColor = { color = it },
        onClose = controller::popScreen,
        onCreate = { model.create(name, color) },
    )
}

/**
 * "Neuer Kalender" (KA-04, DESIGN 6.2), a full-screen dialog: close on the left, "Anlegen" on the right (disabled while
 * the name is blank or the request runs), fields "Name" and "Farbe".
 */
@Composable
fun NewCalendarScreen(
    name: String,
    color: Int,
    busy: Boolean,
    onName: (String) -> Unit,
    onColor: (Int) -> Unit,
    onClose: () -> Unit,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().background(NcTheme.colors.bg)) {
        NcTopBar(
            title = stringResource(R.string.newcal_title),
            titleAlign = TopBarTitleAlign.Start,
            navigation = NavAction(NcIcons.Close, stringResource(R.string.cd_close), onClose),
            actions = {
                NcBarButton(stringResource(R.string.newcal_create), onCreate, enabled = name.isNotBlank() && !busy)
            },
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).ncContentWidth().padding(bottom = 24.dp)) {
            if (busy) BusyRow()
            NcTextField(
                value = name,
                onValueChange = onName,
                label = stringResource(R.string.calsettings_name),
                placeholder = stringResource(R.string.newcal_name_placeholder),
                enabled = !busy,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            )
            NcFieldLabel(stringResource(R.string.calsettings_color), top = 24.dp)
            ColorChoice(color, onColor)
        }
    }
}

/** The dialog of a [CalendarPrompt]: the failure of an action (KA-06) or the delete question (KA-05). */
fun calendarPromptDialog(prompt: CalendarPrompt, model: CalendarAdminModel): AppDialog = AppDialog { actions ->
    when (prompt) {
        is CalendarPrompt.Failed -> {
            val (title, text) = failureTexts(prompt.result)
            NcDialog(
                title = stringResource(title),
                text = stringResource(text),
                onDismissRequest = actions.cancel,
                buttons = listOf(NcDialogButton(stringResource(R.string.calerror_ok), actions.close)),
            )
        }
        is CalendarPrompt.ConfirmUnsubscribe -> NcDialog(
            title = stringResource(R.string.subremove_title),
            text = stringResource(R.string.subremove_text, prompt.name),
            onDismissRequest = actions.cancel,
            buttons = listOf(
                NcDialogButton(stringResource(R.string.caldelete_cancel), actions.cancel),
                NcDialogButton(
                    text = stringResource(R.string.subremove_confirm),
                    onClick = {
                        actions.close()
                        model.confirmRemoveSubscription(prompt.id)
                    },
                    destructive = true,
                ),
            ),
        )
        is CalendarPrompt.ConfirmDelete -> {
            val main = stringResource(R.string.caldelete_text, prompt.info.displayName)
            val pending = prompt.info.pendingChanges
            val text = if (pending > 0) main + "\n\n" + pluralStringResource(R.plurals.caldelete_pending, pending, pending) else main
            NcDialog(
                title = stringResource(R.string.caldelete_title),
                text = text,
                onDismissRequest = actions.cancel,
                buttons = listOf(
                    NcDialogButton(stringResource(R.string.caldelete_cancel), actions.cancel),
                    NcDialogButton(
                        text = stringResource(R.string.caldelete_confirm),
                        onClick = {
                            actions.close()
                            model.confirmDelete(prompt.id)
                        },
                        destructive = true,
                    ),
                ),
            )
        }
    }
}

