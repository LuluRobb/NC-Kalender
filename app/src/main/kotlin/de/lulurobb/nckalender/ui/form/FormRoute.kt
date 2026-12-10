package de.lulurobb.nckalender.ui.form

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.detail.EventHost
import java.time.LocalDate
import java.time.ZoneId

/**
 * Collects the [FormModel] and draws the [FormScreen] (9.1: Route between Model and Screen). It reports the dirty flag to
 * the app (back then asks "Änderungen verwerfen?", AN-18), closes the screen when the change was saved, opens the
 * recurrence screen and the reminder sheet through [host], and the map only on a tap (TE-03). [today] decides
 * whether a date pill shows the year, [zone] is the device zone for fixed reminder times.
 */
@Composable
fun FormRoute(
    model: FormModel,
    host: EventHost,
    modifier: Modifier = Modifier,
    today: () -> LocalDate = { LocalDate.now() },
    zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    val state by model.state.collectAsState()
    val texts = rememberEventTexts(zone)
    val currentHost by rememberUpdatedState(host)
    val context = LocalContext.current
    val sheetTitle = stringResource(R.string.rem_sheet_title)
    val currentZone by rememberUpdatedState(zone)

    LaunchedEffect(state.dirty) { currentHost.setFormDirty(state.dirty) }
    LaunchedEffect(model) {
        model.effects.collect { effect ->
            when (effect) {
                FormEffect.Saved -> currentHost.formDone()
            }
        }
    }

    val actions = remember(model) {
        FormActions(
            onClose = { currentHost.closeForm() },
            onSave = model::save,
            onTitle = model::setTitle,
            onCalendar = model::setCalendar,
            onAllDay = model::setAllDay,
            onStartDate = model::setStartDate,
            onStartTime = model::setStartTime,
            onEndDate = model::setEndDate,
            onEndTime = model::setEndTime,
            onOpenRecurrence = { currentHost.openRecurrence() },
            onAddReminder = {
                currentHost.showSheet(
                    reminderSheet(model.reminderOptions(), sheetTitle, { currentZone() }) { spec ->
                        currentHost.closeSheet()
                        model.addReminder(spec)
                    },
                )
            },
            onRemoveReminder = model::removeReminder,
            onLocation = model::setLocation,
            onOpenMap = {
                model.mapQuery()?.let { query ->
                    if (!MapLinks.open(context, query)) Toast.makeText(context, R.string.detail_map_missing, Toast.LENGTH_SHORT).show()
                }
            },
            onDescription = model::setDescription,
            onColor = model::setColor,
            onVisibility = model::setVisibility,
            onLocationSuggestion = model::chooseLocationSuggestion,
            onLocationFocusLost = model::dismissLocationSuggestions,
        )
    }
    val attendees by model.attendees.state.collectAsState()
    val attendeeActions = remember(model) { AttendeeActions.of(model.attendees) }
    val locationFocusRequest by model.locationFocusRequests.collectAsState()
    Box(modifier) {
        FormScreen(
            state = state,
            texts = texts,
            today = today(),
            actions = actions,
            locationFocusRequest = locationFocusRequest,
            attendeeField = if (state.attendeesOffered) ({ AttendeeField(attendees, attendeeActions) }) else null,
        )
        // TN-01: the dialog "Teilnehmer hinzufügen" lies over the form (DESIGN 6.8).
        if (attendees.pickerOpen) AttendeePickerScreen(attendees, attendeeActions)
    }
}

/**
 * Collects the [RecurrenceModel] of the form and draws the [RecurrenceScreen]. "Fertig" and the back arrow only go back: the
 * form owns the state and reads it when saving.
 */
@Composable
fun RecurrenceRoute(
    model: RecurrenceModel,
    host: EventHost,
    modifier: Modifier = Modifier,
    zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    val state by model.state.collectAsState()
    val texts = rememberEventTexts(zone)
    val currentHost by rememberUpdatedState(host)
    val view = RecurrenceView(
        state = state,
        start = model.start,
        monthlyOptions = model.monthlyOptions(state),
        selectedMonthly = model.selectedMonthly(state),
        endKind = model.endKind(state),
    )
    val actions = remember(model) {
        RecurrenceActions(
            onBack = { currentHost.back() },
            onFrequency = model::setFrequency,
            onIntervalStep = model::stepInterval,
            onWeekday = model::toggleWeekday,
            onMonthly = model::setMonthly,
            onEndKind = model::setEndKind,
            onUntil = model::setUntil,
            onCountStep = model::stepCount,
        )
    }
    RecurrenceScreen(view = view, texts = texts, actions = actions, modifier = modifier)
}
