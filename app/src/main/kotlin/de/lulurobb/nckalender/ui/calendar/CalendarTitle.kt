package de.lulurobb.nckalender.ui.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.viewlogic.period.PeriodTitle

/** The two parts of the top bar title (AN-17): "Dezember 2026" and the quiet "KW 50" (AN-09, ES-03). */
data class CalendarTitleText(val main: String, val secondary: String?)

/**
 * Formats [title]: one month "Dezember 2026", across two months "Dez. / Jan. 2027" (year of the last month).
 * Pure, so the tests pass the German texts directly; [calendarTitleText] reads them from the resources.
 */
fun formatCalendarTitle(
    title: PeriodTitle,
    longMonths: List<String>,
    shortMonths: List<String>,
    monthFormat: String,
    twoMonthsFormat: String,
    weekFormat: String,
): CalendarTitleText {
    val main = if (title.spansTwoMonths) {
        twoMonthsFormat.formatDe(shortMonths[title.first.monthValue - 1], shortMonths[title.last.monthValue - 1], title.last.year)
    } else {
        monthFormat.formatDe(longMonths[title.first.monthValue - 1], title.first.year)
    }
    return CalendarTitleText(main, title.weekNumber?.let { weekFormat.formatDe(it) })
}

/** The title texts of the top bar for [title] from the string resources. */
@Composable
fun calendarTitleText(title: PeriodTitle): CalendarTitleText {
    val longMonths = stringArrayResource(R.array.calendar_months_long).toList()
    val shortMonths = stringArrayResource(R.array.calendar_months_short).toList()
    val monthFormat = stringResource(R.string.calendar_title_month)
    val twoMonthsFormat = stringResource(R.string.calendar_title_two_months)
    val weekFormat = stringResource(R.string.week_number_short)
    return remember(title, longMonths, shortMonths, monthFormat, twoMonthsFormat, weekFormat) {
        formatCalendarTitle(title, longMonths, shortMonths, monthFormat, twoMonthsFormat, weekFormat)
    }
}
