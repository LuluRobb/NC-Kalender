package de.lulurobb.nckalender.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.InvitationAnswer
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcColorDot
import de.lulurobb.nckalender.ui.components.NcDropdownMenu
import de.lulurobb.nckalender.ui.components.NcMenuItem
import de.lulurobb.nckalender.ui.components.NcFooterBar
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSegmentedSwitch
import de.lulurobb.nckalender.ui.components.NcSectionHeader
import de.lulurobb.nckalender.ui.components.NcTextButton
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.barSource
import de.lulurobb.nckalender.ui.components.ncContentWidth
import de.lulurobb.nckalender.ui.form.AttendeeGroup
import de.lulurobb.nckalender.ui.form.RecurrenceState
import de.lulurobb.nckalender.ui.form.RecurrenceTexts
import de.lulurobb.nckalender.ui.form.ReminderTexts
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme
import java.time.LocalDate

/** The texts the detail screen needs, resolved once per configuration. */
class DetailScreenTexts(
    val detail: DetailTexts,
    val reminders: ReminderTexts,
    val recurrence: RecurrenceTexts,
)

/**
 * The event detail (TE-08, DESIGN 5.7 and 5.8): back arrow, the edit pencil (only [DetailView.canEdit]) and the "Mehr" menu with "Duplizieren" and "Teilen" (TE-09, TE-10) in the bar, the colour strip of the calendar, the title 28/700, notices (read-only, conflict, not
 * uploaded), the group with time, recurrence, calendar and location with its map button, the reminders, the description,
 * and the footer "Termin löschen" (only [DetailView.canDelete]). The content scrolls under the translucent bar. Stateless:
 * the route passes the state and the actions.
 */
@Composable
fun DetailScreen(
    state: DetailState,
    texts: DetailScreenTexts,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onOpenMap: (String) -> Unit,
    onResolveConflict: () -> Unit,
    onOpenSyncDetails: () -> Unit,
    modifier: Modifier = Modifier,
    onDuplicate: () -> Unit = {},
    onShare: () -> Unit = {},
    moreMenuOpen: Boolean = false,
    /** TN-03: the user tapped an answer of the invitation. */
    onAnswer: (InvitationAnswer) -> Unit = {},
) {
    val colors = NcTheme.colors
    val view = state.view
    var menuOpen by rememberSaveable { mutableStateOf(moreMenuOpen) }
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val footer = view?.canDelete == true
    Box(modifier.fillMaxSize().background(colors.bg)) {
        Column(Modifier.fillMaxSize().barSource().verticalScroll(rememberScrollState()).ncContentWidth()) {
            Spacer(Modifier.height(topInset + NcTheme.dimens.topBar))
            if (view != null) {
                DetailContent(view, texts, onOpenMap, onResolveConflict, onOpenSyncDetails, onAnswer, answerEnabled = !state.busy)
            } else if (!state.loading) {
                NcNotice(stringResource(R.string.event_not_found), Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height((if (footer) FOOTER_HEIGHT else 0.dp) + bottomInset + 24.dp))
        }
        NcTopBar(
            title = null,
            modifier = Modifier.align(Alignment.TopCenter),
            navigation = NavAction(NcIcons.Back, stringResource(R.string.cd_back), onBack),
            actions = {
                if (view?.canEdit == true) {
                    NcIconButton(NcIcons.Edit, stringResource(R.string.cd_edit), onEdit, tint = colors.accentInk, enabled = !state.busy)
                }
                if (view != null) {
                    Box {
                        NcIconButton(NcIcons.More, stringResource(R.string.detail_more), { menuOpen = true }, enabled = !state.busy)
                        NcDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            NcMenuItem(stringResource(R.string.detail_more_duplicate), { menuOpen = false; onDuplicate() }, icon = NcIcons.Copy)
                            NcMenuItem(stringResource(R.string.detail_more_share), { menuOpen = false; onShare() }, icon = NcIcons.Share)
                        }
                    }
                }
            },
        )
        if (footer) {
            NcFooterBar(Modifier.align(Alignment.BottomCenter)) {
                NcButton(
                    text = stringResource(R.string.detail_delete),
                    onClick = onDelete,
                    style = NcButtonStyle.OutlinedDestructive,
                    wide = true,
                    enabled = !state.busy,
                    icon = NcIcons.Delete,
                )
            }
        }
    }
}

/** The footer: 12 + 48 + 12 and the separator. */
private val FOOTER_HEIGHT = 73.dp

@Composable
private fun DetailContent(
    view: DetailView,
    texts: DetailScreenTexts,
    onOpenMap: (String) -> Unit,
    onResolveConflict: () -> Unit,
    onOpenSyncDetails: () -> Unit,
    onAnswer: (InvitationAnswer) -> Unit,
    answerEnabled: Boolean,
) {
    val colors = NcTheme.colors
    val stripColor = (view.eventColor ?: view.calendar.color)?.let { Color(it) } ?: colors.label3
    Box(Modifier.fillMaxWidth().height(4.dp).background(stripColor))
    Text(
        text = view.title.ifBlank { stringResource(R.string.event_untitled) },
        style = NcTheme.type.titleLarge,
        color = colors.label,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
    )
    if (view.readOnly == ReadOnlyReason.INVITATION && view.canAnswer) {
        InvitationGroup(view, onAnswer, answerEnabled)
    } else when (view.readOnly) {
        ReadOnlyReason.CALENDAR -> NcNotice(stringResource(R.string.detail_notice_read_only))
        ReadOnlyReason.INVITATION -> NcNotice(
            view.organizerName?.let { stringResource(R.string.detail_notice_invitation_from, it) }
                ?: stringResource(R.string.detail_notice_invitation),
        )
        null -> Unit
    }
    if (view.hasConflict) {
        NcNotice(
            text = stringResource(R.string.detail_notice_conflict),
            warning = true,
            action = { NcTextButton(stringResource(R.string.detail_notice_conflict_action), onResolveConflict) },
        )
    }
    if (view.uploadRejected) {
        NcNotice(
            text = stringResource(R.string.detail_notice_rejected),
            warning = true,
            action = { NcTextButton(stringResource(R.string.detail_notice_rejected_action), onOpenSyncDetails) },
        )
    }
    InfoGroup(view, texts, onOpenMap)
    AttendeeGroup(view.attendees)
    NcSectionHeader(stringResource(R.string.detail_section_reminders))
    NcGroup {
        if (view.reminders.isEmpty()) {
            DetailRow(icon = NcIcons.Bell) {
                Text(stringResource(R.string.detail_reminders_none), style = NcTheme.type.body, color = colors.label)
            }
        } else {
            // One row per reminder, like the rows of the info group.
            view.reminders.forEachIndexed { index, reminder ->
                if (index > 0) NcRowDivider()
                DetailRow(icon = NcIcons.Bell) {
                    Text(texts.reminders.text(reminder), style = NcTheme.type.body, color = colors.label)
                }
            }
        }
    }
    val description = view.description
    if (description != null) {
        NcSectionHeader(stringResource(R.string.detail_section_description))
        NcGroup {
            DetailRow(icon = null) {
                SelectionContainer { Text(description, style = NcTheme.type.body, color = colors.label) }
            }
        }
    }
}

/**
 * The invitation group (TN-03, DESIGN 5.8 point 4 and 6.9): "Einladung von <Organisator>" 14 `label-2` and the segmented button
 * "Zusagen | Vielleicht | Absagen" over the full width, the own answer selected; a series notes that the answer is for all of it.
 */
@Composable
private fun InvitationGroup(view: DetailView, onAnswer: (InvitationAnswer) -> Unit, enabled: Boolean) {
    val options = listOf(InvitationAnswer.ACCEPT, InvitationAnswer.MAYBE, InvitationAnswer.DECLINE)
    val labels = listOf(stringResource(R.string.att_answer_accept), stringResource(R.string.att_answer_maybe), stringResource(R.string.att_answer_decline))
    NcGroup(Modifier.padding(top = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                view.organizerName?.let { stringResource(R.string.att_invitation_from, it) } ?: stringResource(R.string.att_invitation),
                style = NcTheme.type.bodySmall,
                color = NcTheme.colors.label2,
            )
            NcSegmentedSwitch(
                options = labels,
                selectedIndex = options.indexOfFirst { it.status == view.ownAnswer }.takeIf { it >= 0 },
                onSelect = { index -> if (enabled) onAnswer(options[index]) },
            )
            if (view.isRecurring) Text(stringResource(R.string.att_answer_series_note), style = NcTheme.type.bodySmall, color = NcTheme.colors.label2)
        }
    }
}

/** The group with time, recurrence, calendar and location (DESIGN 5.8 item 5). */
@Composable
private fun InfoGroup(view: DetailView, texts: DetailScreenTexts, onOpenMap: (String) -> Unit) {
    val colors = NcTheme.colors
    val lines = texts.detail.timeLines(view.time)
    NcGroup(Modifier.padding(top = 8.dp)) {
        DetailRow(icon = NcIcons.Clock) {
            Text(lines.primary, style = NcTheme.type.body, color = colors.label)
            lines.secondary?.let { Text(it, style = NcTheme.type.bodySmall, color = colors.label2) }
        }
        val recurrence = view.recurrence
        if (recurrence !is RecurrenceInfo.None) {
            NcRowDivider()
            DetailRow(icon = NcIcons.Repeat) {
                when (recurrence) {
                    is RecurrenceInfo.Representable ->
                        Text(texts.recurrence.summary(RecurrenceState.of(recurrence.spec), recurrenceStart(view)), style = NcTheme.type.body, color = colors.label)
                    is RecurrenceInfo.Custom -> {
                        Text(stringResource(R.string.form_recurrence_custom), style = NcTheme.type.body, color = colors.label)
                        Text(stringResource(R.string.detail_recurrence_custom_note), style = NcTheme.type.bodySmall, color = colors.label2)
                    }
                    RecurrenceInfo.None -> Unit
                }
            }
        }
        NcRowDivider()
        val calendar = view.calendar
        DetailRow(leading = { NcColorDot(calendar.color?.let { Color(it) } ?: colors.label3, Modifier.padding(6.dp), size = 12.dp) }) {
            if (calendar.name == null) {
                Text(stringResource(R.string.detail_calendar_unknown), style = NcTheme.type.body, color = colors.label)
            } else {
                Text(calendar.name, style = NcTheme.type.body, color = colors.label)
                Text(texts.detail.calendarNote(calendar), style = NcTheme.type.bodySmall, color = colors.label2)
            }
        }
        val location = view.location
        if (location != null) {
            NcRowDivider()
            DetailRow(
                icon = NcIcons.Place,
                trailing = {
                    NcIconButton(NcIcons.Place, stringResource(R.string.detail_map_open), { onOpenMap(location) }, filled = true)
                },
            ) {
                SelectionContainer { Text(location, style = NcTheme.type.body, color = colors.label) }
            }
        }
        if (view.visibility != EventVisibility.PUBLIC) {
            NcRowDivider()
            DetailRow(icon = NcIcons.Eye) {
                Text(
                    stringResource(if (view.visibility == EventVisibility.BUSY) R.string.detail_visibility_busy else R.string.detail_visibility_private),
                    style = NcTheme.type.body,
                    color = colors.label,
                )
            }
        }
    }
}

/** The day a weekly or monthly summary refers to: the first day of the event shown. */
private fun recurrenceStart(view: DetailView): LocalDate = when (val time = view.time) {
    is TimeView.AllDay -> time.first
    is TimeView.Timed -> time.start.toLocalDate()
}

/** A row of the detail groups: at least 56 high, 16 at the sides, a 24 dp icon (or any [leading]) and the text lines. */
@Composable
private fun DetailRow(
    icon: Int? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = NcTheme.dimens.listRow)
            .padding(start = 16.dp, end = if (trailing != null) 8.dp else 16.dp, top = if (trailing != null) 4.dp else 12.dp, bottom = if (trailing != null) 4.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            leading != null -> Box(Modifier.defaultMinSize(minWidth = 24.dp), contentAlignment = Alignment.Center) { leading() }
            icon != null -> NcIcon(icon, contentDescription = null, tint = NcTheme.colors.label2)
        }
        Column(Modifier.weight(1f)) { content() }
        if (trailing != null) trailing()
    }
}
