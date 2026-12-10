package de.lulurobb.nckalender.ui.form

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcAddChip
import de.lulurobb.nckalender.ui.components.NcBarButton
import de.lulurobb.nckalender.ui.components.NcCalendarChip
import de.lulurobb.nckalender.ui.components.NcChipRow
import de.lulurobb.nckalender.ui.components.NcFieldLabel
import de.lulurobb.nckalender.ui.components.NcFieldNote
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcInputChip
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.components.NcPill
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSwitchRow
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
import java.time.LocalDate
import java.time.LocalTime

/** The actions of the form screen; every one defaults to nothing (the gallery shows the form without a model). */
class FormActions(
    val onClose: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onTitle: (String) -> Unit = {},
    val onCalendar: (CalendarId) -> Unit = {},
    val onAllDay: (Boolean) -> Unit = {},
    val onStartDate: (LocalDate) -> Unit = {},
    val onStartTime: (LocalTime) -> Unit = {},
    val onEndDate: (LocalDate) -> Unit = {},
    val onEndTime: (LocalTime) -> Unit = {},
    val onOpenRecurrence: () -> Unit = {},
    val onAddReminder: () -> Unit = {},
    val onRemoveReminder: (Int) -> Unit = {},
    val onLocation: (String) -> Unit = {},
    /** TE-03: the map button of the location field opens the map screen. */
    val onPickLocation: () -> Unit = {},
    val onDescription: (String) -> Unit = {},
    val onColor: (String?) -> Unit = {},
    val onVisibility: (EventVisibility) -> Unit = {},
    val onLocationSuggestion: (String) -> Unit = {},
    val onLocationFocusLost: () -> Unit = {},
)

private enum class PickerTarget { START_DATE, START_TIME, END_DATE, END_TIME }

/**
 * The event form (TE-01 to TE-03, TE-07, TE-16, DESIGN 6.7 and 6.9): an edit screen with the close cross, the title 22/500 and
 * the filled "Speichern". Fields in this order: title, calendar chips (a scrolling row, only writable calendars, locked with
 * "Nur dieser Termin"), the group with "Ganztägig" and the start and end pills (the error below), the recurrence field,
 * the reminder chips with "+ Erinnerung" (the ER-11 hint for shared calendars), the location with the map button
 * inside the field, and the description (at least 120 high). Stateless: [today] only decides whether a pill shows the year.
 */
@Composable
fun FormScreen(
    state: FormState,
    texts: EventTexts,
    today: LocalDate,
    actions: FormActions,
    modifier: Modifier = Modifier,
    /** TN-01: the attendee field (DESIGN 6.9 point 7), drawn after the location; null = none. */
    attendeeField: (@Composable () -> Unit)? = null,
    /** A new value above 0 puts the focus into the location field ([FormModel.focusLocation]). */
    locationFocusRequest: Int = 0,
) {
    val colors = NcTheme.colors
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var picker by rememberSaveable { mutableStateOf<PickerTarget?>(null) }

    Box(modifier.fillMaxSize().background(colors.bg)) {
        Column(Modifier.fillMaxSize().barSource().imePadding().verticalScroll(rememberScrollState()).ncContentWidth()) {
            Spacer(Modifier.height(topInset + NcTheme.dimens.topBar))
            if (state.notFound) {
                NcNotice(stringResource(R.string.event_not_found), Modifier.padding(top = 8.dp))
            } else if (state.loaded) {
                FormFields(state, texts, today, actions, onPick = { picker = it }, attendeeField = attendeeField, locationFocusRequest = locationFocusRequest)
            }
            Spacer(Modifier.height(bottomInset + 32.dp))
        }
        NcTopBar(
            title = stringResource(if (state.isNew) R.string.form_title_new else R.string.form_title_edit),
            modifier = Modifier.align(Alignment.TopCenter),
            titleAlign = TopBarTitleAlign.Start,
            navigation = NavAction(NcIcons.Close, stringResource(R.string.cd_close), actions.onClose),
            actions = {
                NcBarButton(
                    text = stringResource(R.string.form_save),
                    onClick = actions.onSave,
                    enabled = state.loaded && !state.notFound && !state.saving,
                )
            },
        )
    }

    when (picker) {
        PickerTarget.START_DATE -> NcDatePickerDialog(state.startDate, { picker = null }, actions.onStartDate)
        PickerTarget.END_DATE -> NcDatePickerDialog(state.endDate, { picker = null }, actions.onEndDate)
        PickerTarget.START_TIME -> NcTimePickerDialog(state.startTime, { picker = null }, actions.onStartTime)
        PickerTarget.END_TIME -> NcTimePickerDialog(state.endTime, { picker = null }, actions.onEndTime)
        null -> Unit
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormFields(
    state: FormState,
    texts: EventTexts,
    today: LocalDate,
    actions: FormActions,
    onPick: (PickerTarget) -> Unit,
    attendeeField: (@Composable () -> Unit)? = null,
    locationFocusRequest: Int = 0,
) {
    val colors = NcTheme.colors
    val titleLabel = stringResource(R.string.form_field_title)

    // 1. Title (no label above it; the description names it for screen readers).
    NcTextField(
        value = state.title,
        onValueChange = actions.onTitle,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = titleLabel },
        placeholder = titleLabel,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
    )

    // 2. Calendar chips.
    NcFieldLabel(stringResource(R.string.form_calendar))
    if (state.calendars.isEmpty()) {
        NcFieldNote(stringResource(R.string.form_calendar_none))
    } else {
        NcChipRow {
            state.calendars.forEach { calendar ->
                NcCalendarChip(
                    text = calendar.name,
                    calendarColor = Color(calendar.color),
                    selected = calendar.id == state.calendarId,
                    onClick = { actions.onCalendar(calendar.id) },
                    enabled = !state.calendarLocked,
                )
            }
        }
        if (state.calendarLocked) NcFieldNote(stringResource(R.string.form_calendar_locked))
    }

    // 3. All-day, start and end.
    NcGroup(Modifier.padding(top = 16.dp)) {
        NcSwitchRow(stringResource(R.string.form_all_day), state.allDay, actions.onAllDay)
        NcRowDivider(startInset = 16.dp)
        PillRow(
            label = stringResource(R.string.form_start),
            date = texts.dates.pillDate(state.startDate, today),
            time = if (state.allDay) null else texts.dates.clock(state.startTime),
            dateEnabled = !state.datesLocked,
            onDate = { onPick(PickerTarget.START_DATE) },
            onTime = { onPick(PickerTarget.START_TIME) },
        )
        NcRowDivider(startInset = 16.dp)
        PillRow(
            label = stringResource(R.string.form_end),
            date = texts.dates.pillDate(state.endDate, today),
            time = if (state.allDay) null else texts.dates.clock(state.endTime),
            dateEnabled = !state.datesLocked,
            onDate = { onPick(PickerTarget.END_DATE) },
            onTime = { onPick(PickerTarget.END_TIME) },
        )
        if (state.error != null) {
            Text(
                stringResource(if (state.error == FormError.END_NOT_AFTER_START) R.string.form_error_end_not_after_start else R.string.form_error_end_before_start),
                style = NcTheme.type.label.copy(fontWeight = FontWeight.Normal),
                color = colors.danger,
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }

    if (state.datesLocked) NcFieldNote(stringResource(R.string.form_dates_locked))

    // 4. Recurrence.
    NcFieldLabel(stringResource(R.string.form_recurrence))
    if (state.recurrenceLocked) {
        NcNotice(stringResource(R.string.form_recurrence_locked))
    } else {
        SummaryRow(texts.recurrence.summary(state.recurrence, state.startDate), actions.onOpenRecurrence)
        if (state.recurrence.isCustom) NcFieldNote(stringResource(R.string.form_recurrence_custom_note))
        if (state.removesSeries) NcNotice(stringResource(R.string.form_recurrence_removes), warning = true)
    }

    // 5. Reminders.
    NcFieldLabel(stringResource(R.string.form_reminders))
    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val removeLabel = stringResource(R.string.form_reminder_remove)
        state.reminderChips.forEach { chip ->
            NcInputChip(texts.reminders.text(chip.spec), { actions.onRemoveReminder(chip.index) }, removeLabel)
        }
        NcAddChip(stringResource(R.string.form_reminder_add), actions.onAddReminder)
    }
    if (state.sharedCalendarHint) NcFieldNote(stringResource(R.string.form_reminder_shared_note))

    // 6. Location with the map button inside the field (TE-03: always enabled, it opens the map screen "Ort wählen").
    // Only leaving the field closes the suggestions: the first focus report after the field appears (not focused) must not close a list that is just being shown.
    val locationRequester = remember { FocusRequester() }
    var locationFocused by remember { mutableStateOf(false) }
    LaunchedEffect(locationFocusRequest) {
        if (locationFocusRequest > 0) {
            withFrameNanos { }
            runCatching { locationRequester.requestFocus() }
        }
    }
    NcTextField(
        value = state.location,
        onValueChange = actions.onLocation,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp)
            .focusRequester(locationRequester)
            .onFocusChanged {
                if (locationFocused && !it.hasFocus) actions.onLocationFocusLost()
                locationFocused = it.hasFocus
            },
        label = stringResource(R.string.form_location),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        trailing = {
            NcIconButton(
                icon = NcIcons.Place,
                contentDescription = stringResource(R.string.form_map_pick),
                onClick = actions.onPickLocation,
                filled = true,
            )
        },
    )

    LocationSuggestionList(state.location, state.locationSuggestions, actions.onLocationSuggestion)

    // 7. Attendees (TN-01).
    attendeeField?.invoke()

    // 7. Colour (TE-05) and visibility (TE-06).
    ColorField(state.color, state.colorIndex, actions.onColor)
    if (state.visibilityOffered) VisibilityField(state.visibility, actions.onVisibility)

    // 8. Description.
    NcTextField(
        value = state.description,
        onValueChange = actions.onDescription,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
        label = stringResource(R.string.form_description),
        singleLine = false,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}

/** "Beginn" or "Ende" with the date pill and, for timed events, the time pill (36 high, 8 apart). */
@Composable
private fun PillRow(
    label: String,
    date: String,
    time: String?,
    dateEnabled: Boolean,
    onDate: () -> Unit,
    onTime: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = NcTheme.dimens.listRow).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = NcTheme.type.body, color = NcTheme.colors.label, modifier = Modifier.weight(1f))
        val dateLabel = stringResource(R.string.form_pill_date, label, date)
        NcPill(date, onDate, Modifier.semantics { contentDescription = dateLabel }, enabled = dateEnabled)
        if (time != null) {
            val timeLabel = stringResource(R.string.form_pill_time, label, time)
            NcPill(time, onTime, Modifier.semantics { contentDescription = timeLabel })
        }
    }
}

/** The recurrence field: the summary and an arrow, 52 high, `group` surface (DESIGN 6.9). */
@Composable
private fun SummaryRow(summary: String, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(NcShapes.field)
            .background(NcTheme.colors.group)
            .ncFocusRing(NcShapes.field)
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = NcTheme.dimens.field)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(summary, style = NcTheme.type.body, color = NcTheme.colors.label, modifier = Modifier.weight(1f))
        NcIcon(NcIcons.ChevronRight, contentDescription = null)
    }
}
