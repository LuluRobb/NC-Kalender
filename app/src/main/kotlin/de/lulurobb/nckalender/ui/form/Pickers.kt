package de.lulurobb.nckalender.ui.form

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.components.NcTextButton
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * The Material date picker as a dialog (DESIGN 5.9: the pills open the Material pickers; the colour scheme maps every
 * role to a token). The picker counts in UTC days, so [initial] and the result are converted at UTC midnight. With
 * [minimum] the days before it cannot be chosen (the end of a recurrence).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NcDatePickerDialog(
    initial: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
    minimum: LocalDate? = null,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.toPickerMillis(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                minimum == null || !utcTimeMillis.toPickerDate().isBefore(minimum)
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            NcTextButton(
                text = stringResource(R.string.form_picker_ok),
                onClick = {
                    state.selectedDateMillis?.let { onPick(it.toPickerDate()) }
                    onDismiss()
                },
            )
        },
        dismissButton = { NcTextButton(stringResource(R.string.form_picker_cancel), onDismiss) },
    ) {
        DatePicker(state)
    }
}

/** The Material time picker as a dialog, 24 hour dial (the app is German only). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NcTimePickerDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            NcTextButton(
                text = stringResource(R.string.form_picker_ok),
                onClick = {
                    onPick(LocalTime.of(state.hour, state.minute))
                    onDismiss()
                },
            )
        },
        dismissButton = { NcTextButton(stringResource(R.string.form_picker_cancel), onDismiss) },
        text = { TimePicker(state) },
    )
}

internal fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun Long.toPickerDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
