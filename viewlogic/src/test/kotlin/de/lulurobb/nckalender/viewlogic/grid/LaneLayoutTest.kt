package de.lulurobb.nckalender.viewlogic.grid

import de.lulurobb.nckalender.viewlogic.ref
import kotlin.test.Test
import kotlin.test.assertEquals

class LaneLayoutTest {

    private fun input(id: Long, from: Int, to: Int) = LaneInput(ref(id), from, to)

    private fun lanes(result: List<LanePlacement>): Map<Long, Pair<Int, Int>> =
        result.associate { it.ref.objectId.value to (it.lane to it.laneCount) }

    private fun min(h: Int, m: Int = 0) = h * 60 + m

    @Test
    fun `AN-10 three overlapping events stand in three lanes`() {
        val result = LaneLayout.assign(
            listOf(input(1, min(9), min(10)), input(2, min(9, 15), min(10, 15)), input(3, min(9, 30), min(10, 30))),
            minVisualMinutes = 0,
        )
        assertEquals(mapOf(1L to (0 to 3), 2L to (1 to 3), 3L to (2 to 3)), lanes(result))
        assertEquals(1f / 3f, result.first().widthFraction)
        assertEquals(2f / 3f, result.last().leftFraction)
    }

    @Test
    fun `AN-10 a chain shares one group and reuses the free lane`() {
        // A and B overlap, B and C overlap, A and C only touch: two lanes for all three
        val result = LaneLayout.assign(
            listOf(input(1, min(9), min(10)), input(2, min(9, 30), min(10, 30)), input(3, min(10), min(11))),
            minVisualMinutes = 0,
        )
        assertEquals(mapOf(1L to (0 to 2), 2L to (1 to 2), 3L to (0 to 2)), lanes(result))
    }

    @Test
    fun `AN-10 events that only touch do not overlap and keep the full width`() {
        val result = LaneLayout.assign(listOf(input(1, min(9), min(10)), input(2, min(10), min(11))), minVisualMinutes = 0)
        assertEquals(mapOf(1L to (0 to 1), 2L to (0 to 1)), lanes(result))
    }

    @Test
    fun `AN-10 later events after a group start a new group with their own lane count`() {
        val result = LaneLayout.assign(
            listOf(input(1, min(9), min(10)), input(2, min(9), min(10)), input(3, min(12), min(13))),
            minVisualMinutes = 0,
        )
        assertEquals(mapOf(1L to (0 to 2), 2L to (1 to 2), 3L to (0 to 1)), lanes(result))
    }

    @Test
    fun `AN-10 minimum height makes short events overlap the way they are drawn`() {
        val items = listOf(input(1, min(9), min(9, 5)), input(2, min(9, 10), min(10)))
        assertEquals(mapOf(1L to (0 to 1), 2L to (0 to 1)), lanes(LaneLayout.assign(items, minVisualMinutes = 0)))
        val padded = LaneLayout.assign(items, minVisualMinutes = 30)
        assertEquals(mapOf(1L to (0 to 2), 2L to (1 to 2)), lanes(padded))
        assertEquals(min(9, 30), padded.first { it.ref.objectId.value == 1L }.visualEndMinute)
        assertEquals(min(9, 5), padded.first { it.ref.objectId.value == 1L }.endMinute)
    }

    @Test
    fun `AN-10 minimum height can also let a short event end exactly at the next start without overlap`() {
        val items = listOf(input(1, min(9), min(9, 5)), input(2, min(9, 30), min(10)))
        assertEquals(mapOf(1L to (0 to 1), 2L to (0 to 1)), lanes(LaneLayout.assign(items, minVisualMinutes = 30)))
    }

    @Test
    fun `AN-10 at the same start the longer event comes first, then the id`() {
        val longer = LaneLayout.assign(listOf(input(1, min(9), min(10)), input(2, min(9), min(11))), 0)
        assertEquals(listOf(2L, 1L), longer.map { it.ref.objectId.value })
        assertEquals(mapOf(2L to (0 to 2), 1L to (1 to 2)), lanes(longer))

        val tie = LaneLayout.assign(listOf(input(5, min(9), min(10)), input(3, min(9), min(10))), 0)
        assertEquals(listOf(3L, 5L), tie.map { it.ref.objectId.value })
    }

    @Test
    fun `an event inside a longer one gets the second lane and the long one keeps its lane`() {
        val result = LaneLayout.assign(
            listOf(input(1, min(8), min(18)), input(2, min(9), min(10)), input(3, min(12), min(13))),
            minVisualMinutes = 0,
        )
        // 2 and 3 do not overlap each other, so both use lane 1
        assertEquals(mapOf(1L to (0 to 2), 2L to (1 to 2), 3L to (1 to 2)), lanes(result))
    }

    @Test
    fun `no events give no placements`() {
        assertEquals(emptyList(), LaneLayout.assign(emptyList(), 30))
    }

    @Test
    fun `min visual minutes follow the hour height`() {
        assertEquals(20, LaneLayout.minVisualMinutes(20f, 60f))
        assertEquals(86, LaneLayout.minVisualMinutes(20f, 14f))
        assertEquals(8, LaneLayout.minVisualMinutes(20f, 160f))
        assertEquals(0, LaneLayout.minVisualMinutes(20f, 0f))
    }


    @Test
    fun `two events of zero length at the same start do not share a lane`() {
        val result = LaneLayout.assign(listOf(input(1, min(9), min(9)), input(2, min(9), min(9))), minVisualMinutes = 0)
        assertEquals(mapOf(1L to (0 to 2), 2L to (1 to 2)), lanes(result))
        assertEquals(min(9) + 1, result.first().visualEndMinute)
    }
}
