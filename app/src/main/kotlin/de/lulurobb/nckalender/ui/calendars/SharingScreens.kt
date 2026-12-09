package de.lulurobb.nckalender.ui.calendars

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarShare
import de.lulurobb.nckalender.model.ShareeCandidate
import de.lulurobb.nckalender.model.ShareeType
import de.lulurobb.nckalender.model.SubscriptionAddress
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.AppSheet
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcAvatar
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcDialog
import de.lulurobb.nckalender.ui.components.NcDialogButton
import de.lulurobb.nckalender.ui.components.NcFieldLabel
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcLargeTitle
import de.lulurobb.nckalender.ui.components.NcListRow
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.components.NcRadioRow
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSectionHeader
import de.lulurobb.nckalender.ui.components.NcSheetTitle
import de.lulurobb.nckalender.ui.components.NcSpinner
import de.lulurobb.nckalender.ui.components.NcTextButton
import de.lulurobb.nckalender.ui.components.NcTextField
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.TopBarTitleAlign
import de.lulurobb.nckalender.ui.components.ncContentWidth
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.drawer.initialsOf
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.settings.SettingsFrame
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

// ---- calendar settings parts (FR-01, FR-04) ----

/** FR-01, FR-02: section "Freigaben" of an own calendar with the row that opens the share list (DESIGN 6.1). */
@Composable
fun ColumnScope.SharesEntry(onOpen: () -> Unit) {
    NcSectionHeader(stringResource(R.string.shares_section))
    NcGroup {
        NcListRow(
            stringResource(R.string.shares_entry),
            subtitle = stringResource(R.string.shares_entry_note),
            icon = NcIcons.PersonAdd,
            onClick = onOpen,
            trailing = { NcIcon(NcIcons.ChevronRight, contentDescription = null, tint = NcTheme.colors.label3) },
        )
    }
}

/** FR-04, DESIGN 6.1: "Abonnement", the address (wrapping) and "Abonnements sind nur lesbar." in place of the name field. */
@Composable
internal fun SubscriptionInfo(state: CalendarSettingsState) {
    val colors = NcTheme.colors
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.subsettings_kind), style = NcTheme.type.bodySmall, color = colors.label2)
        state.source?.let {
            Text(it, style = NcTheme.type.bodySmall, color = colors.label2, modifier = Modifier.padding(top = 4.dp))
        }
        val updated = state.lastUpdated?.let { stringResource(R.string.subsettings_updated, formatUpdated(it)) }
            ?: stringResource(R.string.subsettings_never_updated)
        Text(updated, style = NcTheme.type.label, color = colors.label2, modifier = Modifier.padding(top = 8.dp))
        if (state.cacheUnavailable) {
            Text(stringResource(R.string.subsettings_unavailable), style = NcTheme.type.label, color = colors.label2, modifier = Modifier.padding(top = 4.dp))
        }
        Text(stringResource(R.string.subsettings_read_only), style = NcTheme.type.label, color = colors.label2, modifier = Modifier.padding(top = 8.dp))
    }
}

/** Date and time of the last update of a subscription in the app's language and the device zone, for example "9. Dezember 2026, 14:05". */
@Composable
private fun formatUpdated(at: java.time.Instant): String {
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val formatter = java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.LONG, java.time.format.FormatStyle.SHORT)
        .withLocale(locale)
    return at.atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().format(formatter)
}

/** The failure of a sharing action (KA-06), same texts as the calendar management. */
fun actionFailedDialog(result: CalendarActionResult): AppDialog = AppDialog { actions ->
    val (title, text) = failureTexts(result)
    NcDialog(
        title = stringResource(title),
        text = stringResource(text),
        onDismissRequest = actions.cancel,
        buttons = listOf(NcDialogButton(stringResource(R.string.calerror_ok), actions.close)),
    )
}

/** Title and text of the failure of a server action (KA-06; BUSY: a sync run did not end in time). */
internal fun failureTexts(result: CalendarActionResult): Pair<Int, Int> = when (result) {
    CalendarActionResult.BUSY -> R.string.calerror_busy_title to R.string.calerror_busy_text
    CalendarActionResult.OFFLINE -> R.string.calerror_offline_title to R.string.calerror_offline_text
    CalendarActionResult.NO_PERMISSION -> R.string.calerror_permission_title to R.string.calerror_permission_text
    CalendarActionResult.NOT_FOUND -> R.string.calerror_not_found_title to R.string.calerror_not_found_text
    CalendarActionResult.FAILED, CalendarActionResult.DONE -> R.string.calerror_failed_title to R.string.calerror_failed_text
}

// ---- "Freigaben" (FR-02, DESIGN 6.4) ----

/** `AppRoute.Shares`: reads the list when it opens; closes when the calendar disappears. */
@Composable
fun SharesRoute(id: CalendarId, model: ShareModel, admin: CalendarAdminModel, controller: AppController) {
    val calendar by remember(id) { admin.settings(id) }.collectAsState(initial = admin.current(id))
    val state by remember(id) { model.state(id) }.collectAsState()
    LaunchedEffect(id) { model.load(id) }
    LaunchedEffect(calendar == null) { if (calendar == null) admin.closeIfTop(InAppScreen.Shares(id)) }
    val sheetTitle = stringResource(R.string.shares_access_title)
    SharesScreen(
        calendarName = calendar?.name.orEmpty(),
        state = state,
        onBack = controller::popScreen,
        onAdd = {
            model.resetSearch()
            controller.openShareSearch(id)
        },
        onRetry = { model.load(id) },
        onAccess = { share -> controller.showSheet(shareAccessSheet(model, id, share, sheetTitle, controller::closeSheet)) },
    )
}

/**
 * "Freigaben": button "Person oder Gruppe hinzufügen", then one row per share (avatar, name, "Nutzer" or "Gruppe", rights chip),
 * "Noch mit niemandem geteilt." when empty, a notice with "Erneut versuchen" when the list could not be read.
 */
@Composable
fun SharesScreen(
    calendarName: String,
    state: SharesState,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onRetry: () -> Unit,
    onAccess: (CalendarShare) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    SettingsFrame(onBack, bottomBarHeight = 0.dp, modifier = modifier) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).ncContentWidth().padding(padding)) {
            NcLargeTitle(stringResource(R.string.shares_title))
            Text(calendarName, style = NcTheme.type.bodySmall, color = colors.label2, modifier = Modifier.padding(horizontal = 16.dp))
            NcButton(
                text = stringResource(R.string.shares_add),
                onClick = onAdd,
                style = NcButtonStyle.Tonal,
                wide = true,
                // S2-5 M1: only with the current list, so nobody who has a share is offered again.
                enabled = !state.busy && state.shares != null,
                icon = NcIcons.PersonAdd,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            )
            if (state.loading || state.busy) BusyRow()
            state.loadFailure?.let { failure ->
                NcNotice(
                    stringResource(failureTexts(failure).second),
                    warning = true,
                    modifier = Modifier.padding(top = 8.dp),
                    action = { NcTextButton(stringResource(R.string.shares_retry), onRetry) },
                )
            }
            val shares = state.shares
            when {
                shares == null -> Unit
                shares.isEmpty() -> Text(
                    stringResource(R.string.shares_empty),
                    style = NcTheme.type.bodySmall,
                    color = colors.label2,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp),
                )
                else -> NcGroup(Modifier.padding(top = 24.dp)) {
                    shares.forEachIndexed { index, share ->
                        if (index > 0) NcRowDivider(startInset = 72.dp)
                        ShareRow(share, enabled = !state.busy) { onAccess(share) }
                    }
                }
            }
        }
    }
}

/** An avatar of 40: initials for a user, the group icon for a group (DESIGN 6.4). */
@Composable
private fun ShareeAvatar(name: String, type: ShareeType) {
    if (type == ShareeType.GROUP) {
        Box(Modifier.size(40.dp).background(NcTheme.colors.accentSoft, NcShapes.circle), contentAlignment = Alignment.Center) {
            NcIcon(NcIcons.Group, contentDescription = null, tint = NcTheme.colors.accentInk, size = 20.dp)
        }
    } else {
        NcAvatar(initialsOf(name), size = 40.dp)
    }
}

@Composable
private fun typeText(type: ShareeType): String = stringResource(
    when (type) {
        ShareeType.USER -> R.string.shares_type_user
        ShareeType.GROUP -> R.string.shares_type_group
        ShareeType.OTHER -> R.string.shares_type_other
    },
)

@Composable
private fun ShareRow(share: CalendarShare, enabled: Boolean, onAccess: () -> Unit) {
    val colors = NcTheme.colors
    val access = stringResource(if (share.readWrite) R.string.shares_read_write else R.string.shares_read_only)
    val chipDescription = stringResource(R.string.shares_access_cd, share.name, access)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ShareeAvatar(share.name, share.type)
        Column(Modifier.weight(1f)) {
            Text(share.name, style = NcTheme.type.body, color = colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(typeText(share.type), style = NcTheme.type.bodySmall, color = colors.label2)
        }
        // S2-5 review m5: a team or e-mail share is only changeable in the web calendar, so it has no rights chip.
        if (share.type == ShareeType.OTHER) return@Row
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .ncFocusRing(NcShapes.chip)
                .clickable(enabled = enabled, role = Role.Button, onClick = onAccess)
                .semantics { contentDescription = chipDescription }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.background(colors.fill2, NcShapes.chip).padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(access, style = NcTheme.type.label, color = colors.label)
                NcIcon(NcIcons.ChevronDown, contentDescription = null, tint = colors.label2, size = 16.dp)
            }
        }
    }
}

/** FR-02: the sheet of one share: "Nur lesen", "Lesen und schreiben", then "Freigabe entfernen" in red. */
fun shareAccessSheet(model: ShareModel, id: CalendarId, share: CalendarShare, title: String, onDone: () -> Unit): AppSheet =
    AppSheet {
        NcSheetTitle(share.name)
        Column(Modifier.selectableGroup()) {
            NcRadioRow(stringResource(R.string.shares_read_only), selected = !share.readWrite, onClick = {
                model.setAccess(id, share, readWrite = false)
                onDone()
            })
            NcRadioRow(stringResource(R.string.shares_read_write), selected = share.readWrite, onClick = {
                model.setAccess(id, share, readWrite = true)
                onDone()
            })
        }
        NcListRow(
            stringResource(R.string.shares_remove),
            icon = NcIcons.Delete,
            titleColor = NcTheme.colors.danger,
            modifier = Modifier.padding(top = 8.dp),
            onClick = {
                model.remove(id, share)
                onDone()
            },
        )
    }.titled(title)

// ---- "Teilen mit" (FR-01, DESIGN 6.4) ----

/** `AppRoute.ShareSearch`: the search starts empty because "Person oder Gruppe hinzufügen" resets it; rotation keeps it. */
@Composable
fun ShareSearchRoute(id: CalendarId, model: ShareModel, controller: AppController) {
    val state by model.search.collectAsState()
    val busy by remember(id) { model.state(id) }.collectAsState()
    ShareSearchScreen(
        state = state,
        busy = busy.busy,
        onBack = controller::popScreen,
        onQuery = { model.onQuery(id, it) },
        onPick = { model.pick(id, it) },
    )
}

/**
 * "Teilen mit": bar with back and title, the search field ("Name von Person oder Gruppe"), hits as rows of 72 (avatar, name,
 * "Nutzer"/"Gruppe" and the e-mail address). A tap shares read only. Hints: at least two characters, searching, no hits,
 * failure (KA-06).
 */
@Composable
fun ShareSearchScreen(
    state: ShareSearchState,
    busy: Boolean,
    onBack: () -> Unit,
    onQuery: (String) -> Unit,
    onPick: (ShareeCandidate) -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = true,
) {
    val colors = NcTheme.colors
    Column(modifier.fillMaxSize().background(colors.bg)) {
        NcTopBar(
            title = stringResource(R.string.sharesearch_title),
            titleAlign = TopBarTitleAlign.Start,
            navigation = NavAction(NcIcons.Back, stringResource(R.string.cd_back), onBack),
        )
        ShareeField(state.query, onQuery, autoFocus)
        if (busy) BusyRow()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).ncContentWidth()) {
            val message = when {
                state.tooShort -> stringResource(R.string.sharesearch_hint)
                state.failure != null -> stringResource(failureTexts(state.failure).second)
                state.searching || state.searchedTerm == null -> null
                state.candidates.isEmpty() -> stringResource(R.string.sharesearch_none)
                else -> null
            }
            if (state.searching) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    NcSpinner(size = 16.dp)
                    Text(stringResource(R.string.sharesearch_searching), style = NcTheme.type.label, color = colors.label2, modifier = Modifier.padding(start = 8.dp))
                }
            }
            message?.let {
                Text(it, style = NcTheme.type.bodySmall, color = colors.label2, modifier = Modifier.padding(16.dp))
            }
            if (!state.tooShort && state.candidates.isNotEmpty()) {
                for (candidate in state.candidates) {
                    CandidateRow(candidate, enabled = !busy) { onPick(candidate) }
                }
            }
        }
    }
}

@Composable
private fun ShareeField(query: String, onQuery: (String) -> Unit, autoFocus: Boolean) {
    val colors = NcTheme.colors
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    val label = stringResource(R.string.sharesearch_placeholder)
    if (autoFocus) LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
            .heightIn(min = 52.dp)
            .background(colors.group, RoundedCornerShape(26.dp))
            .padding(start = 16.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcIcon(NcIcons.Search, contentDescription = null, tint = colors.label2, size = 24.dp)
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.weight(1f).focusRequester(requester).semantics { contentDescription = label },
            textStyle = NcTheme.type.body.copy(color = colors.label),
            cursorBrush = SolidColor(colors.accent),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, capitalization = KeyboardCapitalization.Words),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            decorationBox = { inner ->
                Box(Modifier.padding(vertical = 14.dp)) {
                    if (query.isEmpty()) Text(label, style = NcTheme.type.body, color = colors.label3, maxLines = 1)
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) NcIconButton(NcIcons.Close, stringResource(R.string.sharesearch_clear_cd), { onQuery("") })
    }
}

@Composable
private fun CandidateRow(candidate: ShareeCandidate, enabled: Boolean, onClick: () -> Unit) {
    val colors = NcTheme.colors
    val secondary = listOfNotNull(typeText(candidate.type), candidate.detail).joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .ncFocusRing(NcShapes.field)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ShareeAvatar(candidate.name, candidate.type)
        Column(Modifier.weight(1f)) {
            Text(candidate.name, style = NcTheme.type.body, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(secondary, style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---- "Abonnement hinzufügen" (FR-05, DESIGN 6.6) ----

/** `AppRoute.AddSubscription`: address, name and colour survive rotation. */
@Composable
fun AddSubscriptionRoute(model: CalendarAdminModel, controller: AppController) {
    var address by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var color by rememberSaveable { mutableStateOf(model.suggestedColor()) }
    val busy by model.busy.collectAsState()
    AddSubscriptionScreen(
        address = address,
        name = name,
        color = color,
        busy = busy,
        onAddress = { address = it },
        onName = { name = it },
        onColor = { color = it },
        onClose = controller::popScreen,
        onAdd = { model.addSubscription(address, name, color) },
    )
}

/**
 * The full-screen dialog "Abonnement hinzufügen": "Adresse" (an https or webcal address, an error under it for an address
 * the app does not accept), "Name" (blank takes the name from the address, shown as placeholder), "Farbe" and the note that the
 * subscription is created in Nextcloud. "Hinzufügen" is enabled for an accepted address while nothing runs.
 */
@Composable
fun AddSubscriptionScreen(
    address: String,
    name: String,
    color: Int,
    busy: Boolean,
    onAddress: (String) -> Unit,
    onName: (String) -> Unit,
    onColor: (Int) -> Unit,
    onClose: () -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val valid = SubscriptionAddress.normalize(address) != null
    val suggested = SubscriptionAddress.suggestedName(address)
    Column(modifier.fillMaxSize().background(NcTheme.colors.bg)) {
        NcTopBar(
            title = stringResource(R.string.addsub_title),
            titleAlign = TopBarTitleAlign.Start,
            navigation = NavAction(NcIcons.Close, stringResource(R.string.cd_close), onClose),
            actions = {
                NcButton(stringResource(R.string.addsub_add), onAdd, enabled = valid && !busy, horizontalPadding = 20.dp)
            },
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).ncContentWidth().padding(bottom = 24.dp)) {
            if (busy) BusyRow()
            NcTextField(
                value = address,
                onValueChange = onAddress,
                label = stringResource(R.string.addsub_address),
                placeholder = stringResource(R.string.addsub_address_placeholder),
                error = if (address.isNotBlank() && !valid) stringResource(R.string.addsub_address_invalid) else null,
                enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            )
            NcTextField(
                value = name,
                onValueChange = onName,
                label = stringResource(R.string.calsettings_name),
                placeholder = suggested ?: stringResource(R.string.addsub_name_placeholder),
                enabled = !busy,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            )
            NcFieldLabel(stringResource(R.string.calsettings_color), Modifier.padding(horizontal = 16.dp), top = 24.dp)
            ColorChoice(color, onColor)
            Text(
                stringResource(R.string.addsub_note),
                style = NcTheme.type.label,
                color = NcTheme.colors.label2,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            )
        }
    }
}
