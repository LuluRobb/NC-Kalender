package de.lulurobb.nckalender.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.TimeSource
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A point in time as the settings pages say it: "Heute, 10:00 Uhr", "Gestern, 09:15 Uhr" or the date (SY-10, UP-01).
 * Built from an instant by [dayTimeOf] in the zone of the device; the text comes from [dayTimeText], so state holders
 * stay free of UI text.
 */
sealed interface DayTime {
    data class Today(val time: LocalTime) : DayTime
    data class Yesterday(val time: LocalTime) : DayTime
    data class Earlier(val date: LocalDate, val time: LocalTime) : DayTime
}

/** The [DayTime] of [instant] seen from the clock and zone of [time]. */
fun dayTimeOf(instant: Instant, time: TimeSource): DayTime {
    val local = time.local(instant)
    val today = time.today()
    return when (local.toLocalDate()) {
        today -> DayTime.Today(local.toLocalTime())
        today.minusDays(1) -> DayTime.Yesterday(local.toLocalTime())
        else -> DayTime.Earlier(local.toLocalDate(), local.toLocalTime())
    }
}

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN)
private val dateFormat = DateTimeFormatter.ofPattern("EEE, d. MMM", Locale.GERMAN)
private val longDateFormat = DateTimeFormatter.ofPattern("d. MMM yyyy", Locale.GERMAN)

internal fun formatClock(time: LocalTime): String = timeFormat.format(time)

internal fun formatShortDate(date: LocalDate): String = dateFormat.format(date)

internal fun formatLongDate(date: LocalDate): String = longDateFormat.format(date)

/**
 * The clock the settings pages use to say "Heute" and "Gestern". The pages keep the instant in their state and compute
 * the [DayTime] when they draw, so the word is right after midnight and after the clock or zone changed (SY-10).
 */
internal val LocalSettingsTime = staticCompositionLocalOf { TimeSource() }

/** [dayTimeText] of [instant] seen from [LocalSettingsTime], computed while drawing. */
@Composable
fun dayTimeText(instant: Instant): String = dayTimeText(dayTimeOf(instant, LocalSettingsTime.current))

/** "Heute, 10:00 Uhr", "Gestern, 10:00 Uhr" or "Mi., 9. Dez., 10:00 Uhr". */
@Composable
fun dayTimeText(value: DayTime): String = when (value) {
    is DayTime.Today -> stringResource(R.string.sync_value_today, formatClock(value.time))
    is DayTime.Yesterday -> stringResource(R.string.sync_value_yesterday, formatClock(value.time))
    is DayTime.Earlier -> stringResource(R.string.sync_value_earlier, formatShortDate(value.date), formatClock(value.time))
}
