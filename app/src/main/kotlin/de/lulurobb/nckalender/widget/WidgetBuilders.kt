package de.lulurobb.nckalender.widget

import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.agenda.AgendaBuilder
import de.lulurobb.nckalender.viewlogic.agenda.AgendaItem
import de.lulurobb.nckalender.viewlogic.agenda.AgendaTime
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import de.lulurobb.nckalender.viewlogic.period.Periods
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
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
 * the week start (ES-03) on or before the first of the month of [today].
 */
object MonthWidgetBuilder {
    const val MAX_DOTS = 2
    const val WEEKS = 6

    /** First day of the grid shown in the month of [today]. */
    fun gridStart(today: LocalDate, weekStart: WeekStart): LocalDate =
        Periods.weekStartOf(YearMonth.from(today).atDay(1), weekStart)

    fun build(today: LocalDate, weekStart: WeekStart, occurrences: List<Occurrence>, zone: ZoneId, locale: Locale): MonthWidgetModel {
        val month = YearMonth.from(today)
        val start = gridStart(today, weekStart)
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
        return MonthWidgetModel(title = month.format(titleFormat), titleDate = today, weekdays = weekdays, weeks = weeks)
    }
}

/**
 * The week widget content (WI-02): the seven days of the week of [today] with their events in the order of the day list
 * (AN-19, [AgendaBuilder]), each as colour, short time and title. A day without events has only its header.
 */
object WeekWidgetBuilder {

    /** First day of the week shown for [today]. */
    fun firstDay(today: LocalDate, weekStart: WeekStart): LocalDate = Periods.weekStartOf(today, weekStart)

    fun build(
        today: LocalDate,
        now: Instant,
        weekStart: WeekStart,
        occurrences: List<Occurrence>,
        zone: ZoneId,
        locale: Locale,
        texts: WidgetTexts,
    ): WeekWidgetModel {
        val labelFormat = DateTimeFormatter.ofPattern(if (locale.language == "en") "EEE MMM d" else "EEE d. MMM", locale)
        val days = (0 until 7).map { offset ->
            val day = firstDay(today, weekStart).plusDays(offset.toLong())
            val rows = AgendaBuilder.build(day, occurrences, now, zone).items.filterIsInstance<AgendaItem.Row>().map { it.row }
            WeekDay(
                date = day,
                label = day.format(labelFormat),
                isToday = day == today,
                entries = rows.map { WeekEntry(it.ref, it.title, timeText(it.time, texts), it.color, it.isPast) },
            )
        }
        return WeekWidgetModel(days)
    }

    /** The short time of a line: the start for a day event, the all-day word, "bis hh:mm" on the last day of a longer event. */
    fun timeText(time: AgendaTime, texts: WidgetTexts): String = when (time) {
        AgendaTime.AllDay -> texts.allDay
        is AgendaTime.Range -> clock(time.start)
        is AgendaTime.StartOnly -> clock(time.start)
        is AgendaTime.EndOnly -> String.format(texts.untilFormat, clock(time.end, time.endsAtMidnight))
    }

    private fun clock(time: LocalTime, midnightIsEnd: Boolean = false): String = AppLocale.clock(time, midnightIsEnd)
}
