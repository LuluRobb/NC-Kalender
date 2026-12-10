package de.lulurobb.nckalender.viewlogic.grid

import de.lulurobb.nckalender.viewlogic.date
import de.lulurobb.nckalender.viewlogic.ref
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AllDayPackingTest {

    /** Monday 7 to Sunday 13 December 2026. */
    private val week: List<LocalDate> = (7..13).map { date(2026, 12, it) }

    private fun bar(id: Long, from: Int, to: Int) = BarInput(ref(id), date(2026, 12, from), date(2026, 12, to))

    private fun rows(layout: AllDayLayout): Map<Long, Int> = layout.placements.associate { it.ref.objectId.value to it.row }

    @Test
    fun `AN-12 a multi-day bar is one bar over all its days`() {
        val layout = AllDayPacking.pack(listOf(bar(1, 8, 10)), week)
        val placed = layout.placements.single()
        assertEquals(1, placed.firstColumn)
        assertEquals(3, placed.lastColumn)
        assertEquals(3, placed.columnCount)
        assertEquals(1, layout.rowCount)
    }

    @Test
    fun `AN-12 overlapping bars take the first row that is free over all their days`() {
        // X Mon-Wed, Y Tue-Thu, W Wed, Z Thu-Fri
        val layout = AllDayPacking.pack(listOf(bar(1, 7, 9), bar(2, 8, 10), bar(3, 9, 9), bar(4, 10, 11)), week)
        assertEquals(mapOf(1L to 0, 2L to 1, 3L to 2, 4L to 0), rows(layout))
        assertEquals(3, layout.rowCount)
    }

    @Test
    fun `AN-12 the longer bar goes first when two start on the same day`() {
        val layout = AllDayPacking.pack(listOf(bar(1, 7, 7), bar(2, 7, 9)), week)
        assertEquals(mapOf(2L to 0, 1L to 1), rows(layout))
        assertEquals(listOf(2L, 1L), layout.placements.map { it.ref.objectId.value })
    }

    @Test
    fun `AN-12 there is no row limit`() {
        val layout = AllDayPacking.pack((1L..6L).map { bar(it, 9, 9) }, week)
        assertEquals(6, layout.rowCount)
        assertEquals((0..5).toList(), layout.placements.map { it.row })
    }

    @Test
    fun `AN-12 bars that continue outside the visible days are clipped and flagged`() {
        val layout = AllDayPacking.pack(
            listOf(
                BarInput(ref(1), date(2026, 12, 5), date(2026, 12, 8)),
                BarInput(ref(2), date(2026, 12, 12), date(2026, 12, 16)),
                BarInput(ref(3), date(2026, 12, 1), date(2026, 12, 20)),
            ),
            week,
        )
        val one = layout.placements.first { it.ref.objectId.value == 1L }
        assertEquals(0, one.firstColumn)
        assertEquals(1, one.lastColumn)
        assertTrue(one.continuesBefore)
        assertFalse(one.continuesAfter)
        val two = layout.placements.first { it.ref.objectId.value == 2L }
        assertEquals(5, two.firstColumn)
        assertEquals(6, two.lastColumn)
        assertTrue(two.continuesAfter)
        val three = layout.placements.first { it.ref.objectId.value == 3L }
        assertEquals(0, three.firstColumn)
        assertEquals(6, three.lastColumn)
        assertTrue(three.continuesBefore && three.continuesAfter)
    }

    @Test
    fun `bars outside the visible days are dropped and an empty strip has no rows`() {
        val layout = AllDayPacking.pack(listOf(bar(1, 14, 15), BarInput(ref(2), date(2026, 12, 1), date(2026, 12, 6))), week)
        assertEquals(AllDayLayout.EMPTY, layout)
        assertEquals(0, AllDayPacking.pack(emptyList(), week).rowCount)
    }

    @Test
    fun `a work week of five days packs the same way`() {
        val work = week.take(5)
        val layout = AllDayPacking.pack(listOf(bar(1, 7, 13), bar(2, 11, 12)), work)
        // bar 1 is clipped to Monday to Friday, bar 2 starts on Friday and is clipped to that day
        assertEquals(4, layout.placements.first { it.ref.objectId.value == 1L }.lastColumn)
        assertEquals(mapOf(1L to 0, 2L to 1), rows(layout))
    }
}
