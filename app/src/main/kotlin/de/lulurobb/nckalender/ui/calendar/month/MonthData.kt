package de.lulurobb.nckalender.ui.calendar.month

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.grid.BarInput
import de.lulurobb.nckalender.viewlogic.month.MonthWeekLayout
import de.lulurobb.nckalender.viewlogic.month.MonthWeekResult
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import de.lulurobb.nckalender.viewlogic.period.MonthGrid
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * The data of one month page (AN-04), computed by the model off the main thread: the grid, the bar inputs of every
 * week row and, for each day, the number of events. How many bars fit into a cell depends on the height of the page,
 * so the packing itself ([rowLayouts]) runs in the page, on the small per-row lists.
 *
 * @property weekBars per row of [grid] the events that touch it, every event as a bar (AN-04: all appear alike)
 * @property occurrences the events by reference, to find the bar of a placement
 * @property eventCounts the number of events per day of the grid; a multi-day event counts on each of its days
 */
class MonthData(
    val grid: MonthGrid,
    val weekBars: List<List<BarInput>>,
    val occurrences: Map<OccurrenceRef, Occurrence>,
    val eventCounts: Map<LocalDate, Int>,
) {
    /** The days with at least one event: tapping the selected one opens the day view (GE-06). */
    val daysWithEvents: Set<LocalDate> get() = eventCounts.keys

    /**
     * The bars and "+N" of every row for cells of [cellHeightDp] (the packing of `:viewlogic`, DESIGN 6.5). A cell lower than
     * [COMPACT_ROW_DP] (landscape) has no room for a bar: it gets none, only "+N" with the number of all events of the day (m8).
     */
    fun rowLayouts(cellHeightDp: Float): List<MonthWeekResult> {
        if (cellHeightDp < COMPACT_ROW_DP) {
            return grid.weeks.map { week -> MonthWeekResult(emptyList(), week.days.map { eventCounts[it] ?: 0 }, visibleRows = 0, totalRows = 0) }
        }
        val maxRows = MonthWeekLayout.maxRowsFor(cellHeightDp)
        return grid.weeks.mapIndexed { index, week -> MonthWeekLayout.layout(weekBars[index], week.days, maxRows) }
    }

    companion object {
        /** The height of a cell below which the month shows no bars (DESIGN 6.5, landscape, m8). */
        const val COMPACT_ROW_DP = 46f

        /** Builds the data of [month] from the [occurrences] of its grid; floating and zoned times are read in [zone]. */
        fun build(month: YearMonth, weekStart: WeekStart, occurrences: List<Occurrence>, zone: ZoneId): MonthData {
            val grid = MonthGrid.of(month, weekStart)
            val first = grid.firstDay
            val last = grid.lastDay
            val inputs = ArrayList<BarInput>(occurrences.size)
            val counts = HashMap<LocalDate, Int>()
            for (occ in occurrences) {
                val span = EventSpan.of(occ.time, zone)
                if (span.lastDay.isBefore(first) || span.firstDay.isAfter(last)) continue
                val startMinute = (occ.time as? EventTime.Timed)?.let { EventSpan.minutesOn(it, span.firstDay, zone).start } ?: 0
                inputs += BarInput(occ.ref, span.firstDay, span.lastDay, isBar = span.isBar, startMinute = startMinute)
                // Only the days of the grid count: a very long event must not loop over years.
                var day = maxOf(span.firstDay, first)
                val end = minOf(span.lastDay, last)
                while (!day.isAfter(end)) {
                    counts.merge(day, 1, Int::plus)
                    day = day.plusDays(1)
                }
            }
            val rows = grid.weeks.map { week ->
                inputs.filter { !it.lastDay.isBefore(week.firstDay) && !it.firstDay.isAfter(week.lastDay) }
            }
            return MonthData(grid, rows, occurrences.associateBy { it.ref }, counts)
        }
    }
}
