package de.lulurobb.nckalender.viewlogic.month

import de.lulurobb.nckalender.viewlogic.grid.BarInput
import de.lulurobb.nckalender.viewlogic.grid.BarPlacement
import de.lulurobb.nckalender.viewlogic.grid.RowPacking
import java.time.LocalDate
import kotlin.math.floor

/**
 * Bars of one month row.
 *
 * @property bars the visible bars, rows below [visibleRows] only.
 * @property overflow "+N" per column (index 0..6): the number of bars of the day that did not fit, 0 for none.
 * @property visibleRows number of bar rows drawn. The "+N" label sits in the row with this index.
 * @property totalRows rows needed to show everything.
 */
data class MonthWeekResult(
    val bars: List<BarPlacement>,
    val overflow: List<Int>,
    val visibleRows: Int,
    val totalRows: Int,
)

/** Bars and "+N" in the cells of a month row (AN-04, DESIGN 5.5). */
object MonthWeekLayout {

    /** Month bar: 16 high with a gap of 2, starting 30 below the top of the cell (DESIGN 5.5). */
    const val BAR_HEIGHT = 16f
    const val BAR_GAP = 2f
    const val BARS_TOP = 30f

    /**
     * Number of rows that fit into a cell of [cellHeight] (same unit as the constants, dp), at least 1. Like
     * the click-dummy the "+N" label counts as one row.
     */
    fun maxRowsFor(cellHeight: Float): Int =
        maxOf(1, floor((cellHeight - BARS_TOP) / (BAR_HEIGHT + BAR_GAP)).toInt())

    /**
     * Lays out the events of one [week] (seven days, any week start). Events with times are passed as bars too
     * (AN-04, all appear alike): pass [BarInput.isBar] false for them. Order: longer first, bars before events
     * with times, then earlier start; the packing is the one of the all-day strip. When the days need more than
     * [maxRows] rows, only `maxRows - 1` rows are shown and each day gets "+N" for the bars hidden on it.
     */
    fun layout(bars: List<BarInput>, week: List<LocalDate>, maxRows: Int): MonthWeekResult {
        require(maxRows >= 1) { "maxRows must be at least 1" }
        val sorted = RowPacking.segments(bars, week).sortedWith(
            compareByDescending<RowPacking.Segment> { it.length }
                .thenByDescending { it.input.isBar }
                .thenBy { it.input.firstDay }
                .thenBy { it.input.startMinute }
                .then(RowPacking.refOrder),
        )
        val packed = RowPacking.pack(sorted)
        val visible = if (packed.rowCount <= maxRows) packed.rowCount else maxRows - 1
        val overflow = IntArray(week.size)
        val shown = ArrayList<BarPlacement>()
        for (p in packed.placements) {
            if (p.row < visible) {
                shown += p
            } else {
                for (c in p.firstColumn..p.lastColumn) overflow[c]++
            }
        }
        return MonthWeekResult(shown, overflow.toList(), visible, packed.rowCount)
    }
}
