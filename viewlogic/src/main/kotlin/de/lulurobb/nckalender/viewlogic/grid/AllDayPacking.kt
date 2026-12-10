package de.lulurobb.nckalender.viewlogic.grid

import de.lulurobb.nckalender.model.OccurrenceRef
import java.time.LocalDate

/**
 * A bar to place: an all-day or multi-day event ([isBar] true) or, in the month, an event with times.
 * [startMinute] is the start of an event with times and only breaks ties.
 */
data class BarInput(
    val ref: OccurrenceRef,
    val firstDay: LocalDate,
    val lastDay: LocalDate,
    val isBar: Boolean = true,
    val startMinute: Int = 0,
)

/**
 * A placed bar. Columns are indexes into the visible days, clipped to them; [continuesBefore] and
 * [continuesAfter] tell that the event goes on outside the visible days (flat edge instead of rounded).
 */
data class BarPlacement(
    val ref: OccurrenceRef,
    val firstColumn: Int,
    val lastColumn: Int,
    val row: Int,
    val continuesBefore: Boolean,
    val continuesAfter: Boolean,
) {
    val columnCount: Int get() = lastColumn - firstColumn + 1
}

/** Bars with the number of rows they use. */
data class AllDayLayout(val placements: List<BarPlacement>, val rowCount: Int) {
    companion object {
        val EMPTY = AllDayLayout(emptyList(), 0)
    }
}

/** Packs bars into rows (AN-12, AN-04). Shared by the all-day strip and the month rows. */
internal object RowPacking {

    class Segment(val input: BarInput, val firstColumn: Int, val lastColumn: Int, val continuesBefore: Boolean, val continuesAfter: Boolean) {
        val length: Int get() = lastColumn - firstColumn + 1
    }

    fun segments(bars: List<BarInput>, days: List<LocalDate>): List<Segment> {
        if (days.isEmpty()) return emptyList()
        val first = days.first()
        val last = days.last()
        return bars.mapNotNull { b ->
            if (b.lastDay.isBefore(first) || b.firstDay.isAfter(last)) return@mapNotNull null
            val c0 = maxOf(0L, b.firstDay.toEpochDay() - first.toEpochDay()).toInt()
            val c1 = minOf((days.size - 1).toLong(), b.lastDay.toEpochDay() - first.toEpochDay()).toInt()
            Segment(b, c0, c1, b.firstDay.isBefore(first), b.lastDay.isAfter(last))
        }
    }

    /** Each segment goes into the first row that is free over all its columns; no row limit. */
    fun pack(sorted: List<Segment>): AllDayLayout {
        val columns = (sorted.maxOfOrNull { it.lastColumn } ?: -1) + 1
        val rows = ArrayList<BooleanArray>()
        val placements = sorted.map { s ->
            var row = rows.indexOfFirst { r -> (s.firstColumn..s.lastColumn).none { r[it] } }
            if (row < 0) {
                rows.add(BooleanArray(columns))
                row = rows.size - 1
            }
            for (c in s.firstColumn..s.lastColumn) rows[row][c] = true
            BarPlacement(s.input.ref, s.firstColumn, s.lastColumn, row, s.continuesBefore, s.continuesAfter)
        }
        return AllDayLayout(placements, rows.size)
    }

    val refOrder: Comparator<Segment> = compareBy<Segment>({ it.input.ref.objectId.value }, { it.input.ref.recurrenceKey })

}

/** The all-day strip above the time axis (AN-12). */
object AllDayPacking {

    /**
     * Sorted by first visible day, longer (visible length) first, then actual first day and id. Each bar goes
     * into the first row that is free over all its visible days; there is no row limit (DESIGN 6.3).
     * Events outside [visibleDays] are dropped.
     */
    fun pack(bars: List<BarInput>, visibleDays: List<LocalDate>): AllDayLayout {
        val sorted = RowPacking.segments(bars, visibleDays).sortedWith(
            compareBy<RowPacking.Segment> { it.firstColumn }
                .thenByDescending { it.length }
                .thenBy { it.input.firstDay }
                .thenBy { it.input.startMinute }
                .then(RowPacking.refOrder),
        )
        return RowPacking.pack(sorted)
    }
}
