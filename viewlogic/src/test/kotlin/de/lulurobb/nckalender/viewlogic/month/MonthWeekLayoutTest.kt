package de.lulurobb.nckalender.viewlogic.month

import de.lulurobb.nckalender.viewlogic.date
import de.lulurobb.nckalender.viewlogic.grid.BarInput
import de.lulurobb.nckalender.viewlogic.ref
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class MonthWeekLayoutTest {

    /** Monday 7 to Sunday 13 December 2026. */
    private val week: List<LocalDate> = (7..13).map { date(2026, 12, it) }

    private fun bar(id: Long, from: Int, to: Int) = BarInput(ref(id), date(2026, 12, from), date(2026, 12, to))

    private fun timedOn(id: Long, day: Int, minute: Int) =
        BarInput(ref(id), date(2026, 12, day), date(2026, 12, day), isBar = false, startMinute = minute)

    private fun rows(result: MonthWeekResult): Map<Long, Int> = result.bars.associate { it.ref.objectId.value to it.row }

    @Test
    fun `AN-04 everything fits and there is no plus label`() {
        val result = MonthWeekLayout.layout(listOf(bar(1, 7, 9), timedOn(2, 8, 600), timedOn(3, 8, 540)), week, maxRows = 4)
        assertEquals(List(7) { 0 }, result.overflow)
        assertEquals(3, result.visibleRows)
        assertEquals(3, result.totalRows)
        assertEquals(3, result.bars.size)
    }

    @Test
    fun `AN-04 a day with more bars than rows shows max minus one bars and plus N`() {
        // Wednesday has the long bar and three events with times, four rows needed, three allowed
        val inputs = listOf(bar(1, 7, 13), timedOn(2, 9, 540), timedOn(3, 9, 600), timedOn(4, 9, 660))
        val result = MonthWeekLayout.layout(inputs, week, maxRows = 3)
        assertEquals(4, result.totalRows)
        assertEquals(2, result.visibleRows)
        assertEquals(mapOf(1L to 0, 2L to 1), rows(result))
        assertEquals(listOf(0, 0, 2, 0, 0, 0, 0), result.overflow)
    }

    @Test
    fun `AN-04 exactly as many rows as allowed shows everything`() {
        val inputs = listOf(bar(1, 7, 13), timedOn(2, 9, 540), timedOn(3, 9, 600))
        val result = MonthWeekLayout.layout(inputs, week, maxRows = 3)
        assertEquals(3, result.visibleRows)
        assertEquals(List(7) { 0 }, result.overflow)
    }

    @Test
    fun `AN-04 a hidden multi-day bar counts on every day it covers`() {
        // four bars of different length cover Tuesday to Thursday on top of each other, only the shortest hides
        val inputs = listOf(bar(1, 8, 10), bar(2, 8, 10), bar(3, 8, 10), bar(4, 9, 9))
        val result = MonthWeekLayout.layout(inputs, week, maxRows = 3)
        assertEquals(mapOf(1L to 0, 2L to 1), rows(result))
        // 3 and 4 are hidden: 3 covers Tue-Thu, 4 only Wed
        assertEquals(listOf(0, 1, 2, 1, 0, 0, 0), result.overflow)
    }

    @Test
    fun `AN-04 longer bars first, bars before events with times, then earlier start`() {
        val inputs = listOf(timedOn(1, 9, 480), bar(2, 9, 9), bar(3, 8, 10))
        val result = MonthWeekLayout.layout(inputs, week, maxRows = 5)
        assertEquals(mapOf(3L to 0, 2L to 1, 1L to 2), rows(result))
    }

    @Test
    fun `with one row only the plus label is left`() {
        val result = MonthWeekLayout.layout(listOf(bar(1, 8, 8), bar(2, 8, 8)), week, maxRows = 1)
        assertEquals(0, result.visibleRows)
        assertEquals(emptyList(), result.bars)
        assertEquals(listOf(0, 2, 0, 0, 0, 0, 0), result.overflow)
    }

    @Test
    fun `an empty week has nothing`() {
        val result = MonthWeekLayout.layout(emptyList(), week, maxRows = 3)
        assertEquals(0, result.totalRows)
        assertEquals(List(7) { 0 }, result.overflow)
    }

    @Test
    fun `bars that continue from the neighbouring week are flagged`() {
        val result = MonthWeekLayout.layout(listOf(BarInput(ref(1), date(2026, 12, 3), date(2026, 12, 8))), week, maxRows = 3)
        val placed = result.bars.single()
        assertEquals(0, placed.firstColumn)
        assertEquals(1, placed.lastColumn)
        assertEquals(true, placed.continuesBefore)
    }

    @Test
    fun `rows that fit follow the cell height`() {
        assertEquals(3, MonthWeekLayout.maxRowsFor(90f))
        assertEquals(1, MonthWeekLayout.maxRowsFor(30f))
        assertEquals(1, MonthWeekLayout.maxRowsFor(10f))
        assertEquals(5, MonthWeekLayout.maxRowsFor(120f))
    }
}
