package de.lulurobb.nckalender.viewlogic.grid

import de.lulurobb.nckalender.model.OccurrenceRef
import kotlin.math.ceil

/** An event of one day column for the lane layout. Minutes count from 0:00, [endMinute] up to 1440. */
data class LaneInput(val ref: OccurrenceRef, val startMinute: Int, val endMinute: Int)

/**
 * Result for one event: lane [lane] of [laneCount] lanes of its group. The block is
 * `1 / laneCount` of the column wide and starts at `lane / laneCount`.
 */
data class LanePlacement(
    val ref: OccurrenceRef,
    val startMinute: Int,
    val endMinute: Int,
    /** End of the interval used for overlap checks: at least [startMinute] plus the minimum visual minutes. */
    val visualEndMinute: Int,
    val lane: Int,
    val laneCount: Int,
) {
    val leftFraction: Float get() = lane.toFloat() / laneCount
    val widthFraction: Float get() = 1f / laneCount
}

/** Overlapping events stand side by side, never stacked (AN-10, DESIGN 6.3). */
object LaneLayout {

    /**
     * Minimum length in minutes of a block that is at least [minBlockHeight] high at [hourHeight] (both in the
     * same unit), rounded up. Use it for `minVisualMinutes` so that short events overlap the way they are drawn.
     */
    fun minVisualMinutes(minBlockHeight: Float, hourHeight: Float): Int =
        if (hourHeight <= 0f) 0 else ceil(minBlockHeight * 60f / hourHeight).toInt()

    /**
     * Assigns lanes (AN-10). The visible interval of an event is `[start, max(end, start + minVisualMinutes)]`, at least one minute long (so two events of zero length at the same start do not share a lane).
     * Events are sorted by start, longer first (by visible interval), then by id. Groups are formed from
     * transitively overlapping intervals (touching intervals do not overlap); in each group every event takes
     * the first free lane, and all events of the group get the group's lane count.
     * The result is in processing order.
     */
    fun assign(items: List<LaneInput>, minVisualMinutes: Int): List<LanePlacement> {
        val sorted = items
            .map { Visual(it, maxOf(it.endMinute, it.startMinute + minVisualMinutes, it.startMinute + 1)) }
            .sortedWith(
                compareBy<Visual> { it.input.startMinute }
                    .thenByDescending { it.visualEnd - it.input.startMinute }
                    .thenBy { it.input.ref.objectId.value }
                    .thenBy { it.input.ref.recurrenceKey },
            )
        val result = ArrayList<LanePlacement>(sorted.size)
        var group = ArrayList<Visual>()
        var laneEnds = ArrayList<Int>()
        var groupEnd = Int.MIN_VALUE
        val lanes = ArrayList<Int>()

        fun closeGroup() {
            val count = laneEnds.size
            group.forEachIndexed { i, v ->
                result += LanePlacement(v.input.ref, v.input.startMinute, v.input.endMinute, v.visualEnd, lanes[i], count)
            }
            group = ArrayList()
            laneEnds = ArrayList()
            lanes.clear()
        }

        for (v in sorted) {
            if (group.isNotEmpty() && v.input.startMinute >= groupEnd) closeGroup()
            var lane = laneEnds.indexOfFirst { it <= v.input.startMinute }
            if (lane < 0) {
                lane = laneEnds.size
                laneEnds.add(v.visualEnd)
            } else {
                laneEnds[lane] = v.visualEnd
            }
            group.add(v)
            lanes.add(lane)
            groupEnd = if (group.size == 1) v.visualEnd else maxOf(groupEnd, v.visualEnd)
        }
        if (group.isNotEmpty()) closeGroup()
        return result
    }

    private class Visual(val input: LaneInput, val visualEnd: Int)
}
