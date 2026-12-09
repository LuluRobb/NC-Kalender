package de.lulurobb.nckalender.widget

import de.lulurobb.nckalender.model.OccurrenceRef
import java.time.LocalDate

/*
 * What the home screen widgets show (WI-01, WI-02), as plain data. The builders in WidgetBuilders.kt make these from the
 * occurrences of the local database; the Glance views in NcWidgets.kt only draw them, so the content is testable on the JVM.
 */

/** One day cell of the month widget (WI-01). [dotColors] are at most [MonthWidgetBuilder.MAX_DOTS] event colours, [more] the events beyond them. */
data class MonthCell(
    val date: LocalDate,
    val inMonth: Boolean,
    val isToday: Boolean,
    val dotColors: List<Int>,
    val more: Int,
)

/** The month widget (WI-01): title, weekday header and always six weeks of seven days. [titleDate] is a day of the shown month (tap on the title, WI-04). */
data class MonthWidgetModel(
    val title: String,
    val titleDate: LocalDate,
    val weekdays: List<String>,
    val weeks: List<List<MonthCell>>,
)

/** One event line of the week widget (WI-02): [time] is the short time text of the line, [ref] opens the detail (WI-04). */
data class WeekEntry(
    val ref: OccurrenceRef,
    val title: String,
    val time: String,
    val color: Int,
    val isPast: Boolean,
)

/** One day of the week widget: the header [label] opens the day view (WI-04), [entries] are in agenda order (AN-19). */
data class WeekDay(
    val date: LocalDate,
    val label: String,
    val isToday: Boolean,
    val entries: List<WeekEntry>,
)

/** The week widget (WI-02): the seven days of the current week. */
data class WeekWidgetModel(val days: List<WeekDay>)

/** The words of the widget content that come from the resources (DA-03). [untilFormat] has one `%1$s` for the end time. */
data class WidgetTexts(val allDay: String, val untilFormat: String)

/** What a widget has to show: the hint for "no account yet" or its [model] (WI-01, WI-02, 7.11). */
sealed interface WidgetState<out T> {
    /** No account: "In NC Kalender anmelden", a tap opens the app. */
    data object SignedOut : WidgetState<Nothing>

    /** The start-up is not done or failed (no state of the account is known): the neutral "NC Kalender öffnen", a tap opens the app. */
    data object OpenApp : WidgetState<Nothing>

    data class Ready<T>(val model: T) : WidgetState<T>
}
