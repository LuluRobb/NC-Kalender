package de.lulurobb.nckalender.widget

import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.agenda.AgendaBuilder
import de.lulurobb.nckalender.viewlogic.agenda.AgendaItem
import de.lulurobb.nckalender.viewlogic.color.ColorMath
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import de.lulurobb.nckalender.viewlogic.period.Periods
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import de.lulurobb.nckalender.ui.common.AppLocale
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * The month widget content (WI-01): month title, weekday header and a fixed grid of six weeks. Per day up to [MAX_DOTS]
 * coloured dots (events spanning the day, all-day and multi-day first, then by start) and the number of further events
 * as "+N". The occurrences are those of the visible calendars (hidden ones are not read, KA-02). Pure; the grid starts at
 * the week start (ES-03) on or before the first of the shown month ([today] paged by `offset`, 0 = current).
 */
object MonthWidgetBuilder {
    const val MAX_DOTS = 3
    const val WEEKS = 6

    /** First day of the grid shown for [month]. */
    fun gridStart(month: YearMonth, weekStart: WeekStart): LocalDate =
        Periods.weekStartOf(month.atDay(1), weekStart)

    /** The month shown for [today] paged by [offset] months. */
    fun shownMonth(today: LocalDate, offset: Int): YearMonth = YearMonth.from(today).plusMonths(offset.toLong())

    fun build(
        today: LocalDate,
        weekStart: WeekStart,
        occurrences: List<Occurrence>,
        zone: ZoneId,
        locale: Locale,
        offset: Int = 0,
    ): MonthWidgetModel {
        val month = shownMonth(today, offset)
        val start = gridStart(month, weekStart)
        val spans = occurrences.map { it to EventSpan.of(it.time, zone) }
        val weeks = (0 until WEEKS).map { row ->
            (0 until 7).map { col ->
                val day = start.plusDays(row * 7L + col)
                val ofDay = spans.filter { (_, span) -> span.touches(day) }
                    .sortedWith(
                        compareByDescending<Pair<Occurrence, EventSpan>> { it.second.isBar }
                            .thenBy { EventSpan.startInstant(it.first.time, zone) }
                            .thenBy { it.first.ref.objectId.value }
                            .thenBy { it.first.ref.recurrenceKey },
                    )
                MonthCell(
                    date = day,
                    inMonth = YearMonth.from(day) == month,
                    isToday = day == today,
                    dotColors = ofDay.take(MAX_DOTS).map { it.first.color },
                    more = (ofDay.size - MAX_DOTS).coerceAtLeast(0),
                )
            }
        }
        val titleFormat = DateTimeFormatter.ofPattern("LLLL yyyy", locale)
        val weekdays = weeks.first().map { it.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).trimEnd('.') }
        val titleDate = if (offset == 0) today else month.atDay(1)
        return MonthWidgetModel(title = month.format(titleFormat), titleDate = titleDate, weekdays = weekdays, weeks = weeks, offset = offset)
    }
}

/**
 * The week widget content (WI-02, DESIGN 6.13): the seven days of the week of [today] as columns. Each shows the weekday, the
 * day number and up to [MAX_BARS] events as solid bars (order of the day list, AN-19, [AgendaBuilder]) with the title and the
 * ink colour of the bar; further events are counted in `more` ("+N").
 */
object WeekWidgetBuilder {
    const val MAX_BARS = 3

    /** First day of the week shown for [today]. */
    fun firstDay(today: LocalDate, weekStart: WeekStart): LocalDate = Periods.weekStartOf(today, weekStart)

    fun build(
        today: LocalDate,
        now: Instant,
        weekStart: WeekStart,
        occurrences: List<Occurrence>,
        zone: ZoneId,
        locale: Locale,
    ): WeekWidgetModel {
        val days = (0 until 7).map { offset ->
            val day = firstDay(today, weekStart).plusDays(offset.toLong())
            val rows = AgendaBuilder.build(day, occurrences, now, zone).items.filterIsInstance<AgendaItem.Row>().map { it.row }
            WeekDay(
                date = day,
                weekday = day.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).trimEnd('.'),
                dayNumber = day.dayOfMonth.toString(),
                isToday = day == today,
                entries = rows.take(MAX_BARS).map { WeekEntry(it.ref, it.title, it.color, ColorMath.inkFor(it.color)) },
                more = (rows.size - MAX_BARS).coerceAtLeast(0),
            )
        }
        return WeekWidgetModel(days)
    }
}

/**
 * The paging of the month widget (WI-01): arrows change the month by one, per widget. The paging is only valid on the day it
 * was set ([baseEpochDay]), so after midnight the widget shows the current month again.
 */
object MonthPaging {
    /** The offset in months to show: [stored] if it was set today, else 0. */
    fun offset(stored: Int, baseEpochDay: Long, today: LocalDate): Int = if (baseEpochDay == today.toEpochDay()) stored else 0

    /** The new offset after [delta] (-1 previous, +1 next, 0 back to the current month). */
    fun next(current: Int, delta: Int): Int = if (delta == 0) 0 else (current + delta).coerceIn(-MAX_MONTHS, MAX_MONTHS)

    private const val MAX_MONTHS = 600
}
