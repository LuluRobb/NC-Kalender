package de.lulurobb.nckalender.ui.form

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.AttendeeCandidate
import de.lulurobb.nckalender.model.event.AttendeeStatus
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcAddChip
import de.lulurobb.nckalender.ui.components.NcAvatar
import de.lulurobb.nckalender.ui.components.NcBarButton
import de.lulurobb.nckalender.ui.components.NcFieldLabel
import de.lulurobb.nckalender.ui.components.NcFieldNote
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcInputChip
import de.lulurobb.nckalender.ui.components.NcPersonRow
import de.lulurobb.nckalender.ui.components.NcSearchField
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSectionHeader
import de.lulurobb.nckalender.ui.components.NcTextField
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.TopBarTitleAlign
import de.lulurobb.nckalender.ui.components.barSource
import de.lulurobb.nckalender.ui.components.ncContentWidth
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/** The actions of the attendee field and its dialog (TN-01); every one defaults to nothing (gallery). */
class AttendeeActions(
    val onOpen: () -> Unit = {},
    val onClose: () -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onAdd: (AttendeeCandidate) -> Unit = {},
    val onAddTyped: () -> Unit = {},
    val onRemove: (String) -> Unit = {},
) {
    companion object {
        /** The actions of [model]. */
        fun of(model: AttendeeModel) = AttendeeActions(
            onOpen = model::openPicker,
            onClose = model::closePicker,
            onQuery = model::setQuery,
            onAdd = model::add,
            onAddTyped = model::addTypedAddress,
            onRemove = model::remove,
        )
    }
}

/** The letters of an attendee's avatar: the first letters of the first two words of the name, else of the address. */
fun attendeeInitials(name: String?, address: String): String {
    val source = name?.takeIf { it.isNotBlank() } ?: address.substringBefore('@')
    val letters = source.split(' ', '.', '-', '_').filter { it.isNotBlank() }.take(2).map { it.first().uppercaseChar() }
    return if (letters.isEmpty()) "?" else letters.joinToString("")
}

/**
 * The field "Teilnehmer" of the form (TN-01, DESIGN 5.9 point 7 and 6.8): input chips with the 24 dp avatar and the name (the
 * cross removes), the chip "+ Teilnehmer" opens the search dialog; the warning about external attendees below (12, `warning`).
 * When an attendee is added while the warning shows, the form scrolls so the warning is visible below the chips.
 */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun AttendeeField(state: AttendeeFormState, actions: AttendeeActions) {
    NcFieldLabel(stringResource(R.string.att_field))
    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.attendees.forEach { attendee ->
            NcInputChip(
                attendee.label,
                { actions.onRemove(attendee.key) },
                stringResource(R.string.att_remove_cd, attendee.label),
                leading = { NcAvatar(attendeeInitials(attendee.name, attendee.address), size = CHIP_AVATAR) },
            )
        }
        NcAddChip(stringResource(R.string.att_add), actions.onOpen)
    }
    val warning = remember { BringIntoViewRequester() }
    // Only on a new attendee, not when a form opens with external attendees already in it. The count lives outside the
    // warning, so the attendee that makes the warning appear also scrolls to it (after one frame, when it is laid out).
    var shownCount by remember { mutableIntStateOf(state.attendees.size) }
    var warningSize by remember { mutableStateOf(IntSize.Zero) }
    val roomBelow = with(LocalDensity.current) { WARNING_ROOM_BELOW.toPx() }
    LaunchedEffect(state.attendees.size) {
        val added = state.attendees.size > shownCount
        shownCount = state.attendees.size
        if (added && state.externalWarning) {
            withFrameNanos { }
            // The warning plus some room below it, so it does not end under the gesture area at the bottom edge.
            warning.bringIntoView(Rect(0f, 0f, warningSize.width.toFloat(), warningSize.height + roomBelow))
        }
    }
    if (state.externalWarning) {
        NcFieldNote(
            stringResource(R.string.att_external_warning),
            modifier = Modifier.bringIntoViewRequester(warning).onSizeChanged { warningSize = it },
            color = NcTheme.colors.warning,
        )
    }
}

/** How much of the form stays visible below the warning when the form scrolls to it (gesture area plus air). */
private val WARNING_ROOM_BELOW = 72.dp

/** The avatar of an attendee chip (DESIGN 5.9 point 7). */
private val CHIP_AVATAR = 24.dp

/**
 * The full-screen dialog "Teilnehmer hinzufügen" (TN-01, DESIGN 6.8): bar with the cross and "Fertig", the search field "Name oder
 * E-Mail-Adresse", the chosen attendees as chips, the line "E-Mail-Adresse hinzufügen: ..." when the text is a mail address, then the
 * sections "Nextcloud-Nutzer" and "Kontakte" (rows 72: avatar, name, address). Offline the hint replaces the results. Back closes it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AttendeePickerScreen(state: AttendeeFormState, actions: AttendeeActions, modifier: Modifier = Modifier) {
    val colors = NcTheme.colors
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BackHandler(onBack = actions.onClose)
    Box(modifier.fillMaxSize().background(colors.bg)) {
        Column(Modifier.fillMaxSize().barSource().imePadding().verticalScroll(rememberScrollState()).ncContentWidth()) {
            Spacer(Modifier.height(topInset + NcTheme.dimens.topBar))
            // The pill search field of 5.13, like "Teilen mit" (6.4).
            val placeholder = stringResource(R.string.att_search_placeholder)
            NcSearchField(
                query = state.query,
                onQueryChange = actions.onQuery,
                onClear = { actions.onQuery("") },
                placeholder = placeholder,
                description = placeholder,
                clearDescription = stringResource(R.string.search_clear_cd),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { actions.onAddTyped() }),
            )
            if (state.attendees.isNotEmpty()) {
                FlowRow(Modifier.padding(start = 16.dp, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.attendees.forEach { attendee ->
                        NcInputChip(
                            attendee.label,
                            { actions.onRemove(attendee.key) },
                            stringResource(R.string.att_remove_cd, attendee.label),
                            leading = { NcAvatar(attendeeInitials(attendee.name, attendee.address), size = CHIP_AVATAR) },
                        )
                    }
                }
            }
            val mail = state.mailCandidate
            if (mail != null) {
                NcPersonRow(
                    title = stringResource(R.string.att_add_mail, mail),
                    subtitle = null,
                    leading = { NcIcon(NcIcons.Mail, contentDescription = null, tint = colors.accentInk) },
                    onClick = actions.onAddTyped,
                    titleMaxLines = 2,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            when {
                state.offline -> NcNotice(stringResource(R.string.att_offline), Modifier.padding(top = 16.dp))
                state.failed -> NcNotice(stringResource(R.string.att_search_failed), Modifier.padding(top = 16.dp), warning = true)
                state.query.trim().length in 1 until AttendeeModel.MIN_QUERY -> NcFieldNote(stringResource(R.string.att_min_chars))
                state.searching && state.users.isEmpty() && state.contacts.isEmpty() -> NcFieldNote(stringResource(R.string.att_searching))
                state.query.trim().length >= AttendeeModel.MIN_QUERY && state.users.isEmpty() && state.contacts.isEmpty() && mail == null ->
                    NcFieldNote(stringResource(R.string.att_no_hits))
            }
            if (!state.offline) {
                CandidateSection(stringResource(R.string.att_section_users), state.users, actions.onAdd)
                CandidateSection(stringResource(R.string.att_section_contacts), state.contacts, actions.onAdd)
            }
            Spacer(Modifier.height(bottomInset + 32.dp))
        }
        NcTopBar(
            title = stringResource(R.string.att_picker_title),
            modifier = Modifier.align(Alignment.TopCenter),
            titleAlign = TopBarTitleAlign.Start,
            navigation = NavAction(NcIcons.Close, stringResource(R.string.cd_close), actions.onClose),
            actions = { NcBarButton(text = stringResource(R.string.att_picker_done), onClick = actions.onClose) },
        )
    }
}

/**
 * One section of hits ("Nextcloud-Nutzer", "Kontakte"): the label, then plain rows of 72 like the hits of "Teilen mit" (6.4),
 * without a group card, so both searches look the same.
 */
@Composable
private fun CandidateSection(title: String, candidates: List<AttendeeCandidate>, onAdd: (AttendeeCandidate) -> Unit) {
    if (candidates.isEmpty()) return
    NcFieldLabel(title, top = 16.dp)
    candidates.forEach { candidate ->
        NcPersonRow(
            title = candidate.name?.takeIf { it.isNotBlank() } ?: candidate.address,
            subtitle = candidate.address.takeIf { !candidate.name.isNullOrBlank() },
            leading = { NcAvatar(attendeeInitials(candidate.name, candidate.address)) },
            onClick = { onAdd(candidate) },
        )
    }
}

/** A row of 72 (64 in the detail) with an avatar or icon, the name 16 and the address 14 `label-2`, and an optional [trailing] part. */
@Composable
fun PersonRow(
    title: String,
    subtitle: String?,
    leading: @Composable () -> Unit,
    onClick: (() -> Unit)? = null,
    minHeight: androidx.compose.ui.unit.Dp = 72.dp,
    trailing: (@Composable () -> Unit)? = null,
) {
    NcPersonRow(title, subtitle, leading, onClick = onClick, minHeight = minHeight, titleMaxLines = 2, trailing = trailing)
}

/** The status of an attendee in the detail (TN-02, DESIGN 6.9): icon 20 and text 14 in the colour of the answer. */
@Composable
fun AttendeeStatusLabel(status: AttendeeStatus) {
    val colors = NcTheme.colors
    val (icon, color, text) = when (status) {
        AttendeeStatus.ACCEPTED -> Triple(NcIcons.Check, colors.positive, R.string.att_status_accepted)
        AttendeeStatus.DECLINED -> Triple(NcIcons.Close, colors.danger, R.string.att_status_declined)
        AttendeeStatus.TENTATIVE -> Triple(NcIcons.Help, colors.warning, R.string.att_status_tentative)
        AttendeeStatus.NEEDS_ACTION -> Triple(NcIcons.Clock, colors.label3, R.string.att_status_open)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        NcIcon(icon, contentDescription = null, tint = color, size = 20.dp)
        Text(stringResource(text), style = NcTheme.type.bodySmall, color = color)
    }
}

/** The group "Teilnehmer" of the detail (TN-02, DESIGN 5.8 point 6): the organizer first with "Organisator", rows 64. */
@Composable
fun AttendeeGroup(attendees: List<Attendee>) {
    if (attendees.isEmpty()) return
    NcSectionHeader(stringResource(R.string.att_detail_title))
    NcGroup {
        attendees.forEachIndexed { index, attendee ->
            if (index > 0) NcRowDivider(startInset = 72.dp)
            val name = attendee.label.let { if (attendee.isUser) stringResource(R.string.att_you, it) else it }
            PersonRow(
                title = if (attendee.isOrganizer) stringResource(R.string.att_organizer_name, name) else name,
                subtitle = attendee.address.takeIf { !attendee.name.isNullOrBlank() },
                leading = { NcAvatar(attendeeInitials(attendee.name, attendee.address)) },
                minHeight = 64.dp,
                trailing = if (attendee.isOrganizer) null else ({ AttendeeStatusLabel(attendee.status) }),
            )
        }
    }
}
