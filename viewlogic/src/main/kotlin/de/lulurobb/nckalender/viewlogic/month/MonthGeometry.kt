package de.lulurobb.nckalender.viewlogic.month

import de.lulurobb.nckalender.viewlogic.grid.Offset2
import de.lulurobb.nckalender.viewlogic.period.MonthGrid
import java.time.LocalDate
import kotlin.math.floor

/**
 * Geometry of the month page in pixels, origin top left (DESIGN 5.5): the weekday row of [headerHeight] 28 dp,
 * then the rows of equal height; the KW column of [weekNumberWidth] 28 dp on the left only with ES-03 (else 0).
 * Used by the month gesture machine to find the day under a finger (GE-05 to GE-07).
 */
data class MonthGeometry(
    val grid: MonthGrid,
    val width: Float,
    val height: Float,
    val headerHeight: Float,
    val weekNumberWidth: Float,
) {
    val cellWidth: Float get() = (width - weekNumberWidth) / 7f
    val rowHeight: Float get() = (height - headerHeight) / grid.rows

    /** The day cell under [pos]; null on the weekday row, in the KW column and outside the page. */
    fun dayAt(pos: Offset2): LocalDate? {
        if (pos.x < weekNumberWidth || pos.x >= width || pos.y < headerHeight || pos.y >= height) return null
        return dayAtClamped(pos)
    }

    /** The nearest day cell, also for points outside the grid (a drag leaving the grid keeps the edge day). */
    fun dayAtClamped(pos: Offset2): LocalDate {
        val row = floor((pos.y - headerHeight) / rowHeight).toInt().coerceIn(0, grid.rows - 1)
        val column = floor((pos.x - weekNumberWidth) / cellWidth).toInt().coerceIn(0, 6)
        return grid.weeks[row].days[column]
    }
}
