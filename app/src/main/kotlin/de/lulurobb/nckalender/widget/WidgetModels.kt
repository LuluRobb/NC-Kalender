package de.lulurobb.nckalender.widget

import de.lulurobb.nckalender.model.OccurrenceRef
import java.time.LocalDate

/*
 * What the home screen widgets show (WI-01, WI-02), as plain data. The builders in WidgetBuilders.kt make these from the
 * occurrences of the local database; the Glance views in NcWidgets.kt only draw them, so the content is testable on the JVM.
 */

/**
 * One day cell of the month widget (WI-01, DESIGN 6.13): [dotColors] are at most [MonthWidgetBuilder.MAX_DOTS] event colours,
 * [more] is the number of events beyond them (any more than zero shows one further dot in `--label-3`, no "+").
 */
data class MonthCell(
    val date: LocalDate,
    val inMonth: Boolean,
    val isToday: Boolean,
    val dotColors: List<Int>,
    val more: Int,
)

/**
 * The month widget (WI-01): title, weekday header and always six weeks of seven days. [titleDate] is a day of the shown month
 * (tap on the title opens the app month view, WI-04). [offset] is the paging in months from the current month (0 = current);
 * the arrows of the header change it.
 */
data class MonthWidgetModel(
    val title: String,
    val titleDate: LocalDate,
    val weekdays: List<String>,
    val weeks: List<List<MonthCell>>,
    val offset: Int = 0,
)

/** One event bar of the week widget (WI-02): solid [color] with the text colour [ink], [ref] opens the detail (WI-04). */
data class WeekEntry(
    val ref: OccurrenceRef,
    val title: String,
    val color: Int,
    val ink: Int,
)

/**
 * One column of the week widget (DESIGN 6.13): [weekday] (11 sp) and [dayNumber] (14 sp, circled today) open the day view (WI-04);
 * up to [WeekWidgetBuilder.MAX_BARS] [entries] as bars and [more] for the events beyond them (shown as "+N").
 */
data class WeekDay(
    val date: LocalDate,
    val weekday: String,
    val dayNumber: String,
    val isToday: Boolean,
    val entries: List<WeekEntry>,
    val more: Int,
)

/** The week widget (WI-02): the seven days of the current week as seven columns. */
data class WeekWidgetModel(val days: List<WeekDay>)

/** What a widget has to show: the hint for "no account yet" or its [model] (WI-01, WI-02, 7.11). */
sealed interface WidgetState<out T> {
    /** No account: "In NC Kalender anmelden", a tap opens the app. */
    data object SignedOut : WidgetState<Nothing>

    /** The start-up is not done or failed (no state of the account is known): the neutral "NC Kalender öffnen", a tap opens the app. */
    data object OpenApp : WidgetState<Nothing>

    data class Ready<T>(val model: T) : WidgetState<T>
}
