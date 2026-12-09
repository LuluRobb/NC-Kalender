package de.lulurobb.nckalender.ui.calendar.week

import de.lulurobb.nckalender.viewlogic.grid.Rect2
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.sqrt

/**
 * How the text of an event block is laid out for a block of a given size (DESIGN 5.3 and the container queries of
 * the click-dummy): title 12/600 in at most two lines (four from 90 dp of height), one line below 34 dp, the time
 * line only for blocks higher than 50 and wider than 63 dp, title 11 for narrow blocks. Sizes in dp.
 */
data class EventBlockLook(
    val titleLines: Int,
    val titleSizeSp: Float,
    /** Letter spacing of -0.01 em for narrow blocks. */
    val tight: Boolean,
    val showTime: Boolean,
    val padStartDp: Float,
    val padTopDp: Float,
    val padEndDp: Float,
    val padBottomDp: Float,
) {
    companion object {
        const val SHORT_HEIGHT_DP = 34f
        const val NO_TIME_HEIGHT_DP = 50f
        const val FOUR_LINES_HEIGHT_DP = 90f
        const val NARROW_WIDTH_DP = 63f
        const val NARROW_LANE_DP = 44f

        /** [widthDp] and [heightDp] are the size of the drawn block, [laneWidthDp] the width of its lane. */
        fun of(widthDp: Float, heightDp: Float, laneWidthDp: Float): EventBlockLook {
            val tightPadding = laneWidthDp < NARROW_LANE_DP
            val narrow = widthDp <= NARROW_WIDTH_DP
            return EventBlockLook(
                titleLines = when {
                    heightDp <= SHORT_HEIGHT_DP -> 1
                    heightDp >= FOUR_LINES_HEIGHT_DP -> 4
                    else -> 2
                },
                titleSizeSp = if (narrow) 11f else 12f,
                tight = narrow,
                showTime = heightDp > NO_TIME_HEIGHT_DP && !narrow,
                padStartDp = if (tightPadding) 2f else 5f,
                padTopDp = 2f,
                padEndDp = if (tightPadding) 1f else 4f,
                padBottomDp = 2f,
            )
        }
    }
}

/** Geometry of event blocks and bars that is not part of `:viewlogic`: the drawn box inside a lane (DESIGN 5.3). */
internal object BlockBox {

    /** Insets of a block inside its lane: 1 dp left, 2 dp right (3 dp between lanes with the 1 dp ring), 1 dp less in height. */
    fun eventBox(lane: Rect2, densityPx: Float, minHeightPx: Float): Rect2 {
        val left = lane.left + densityPx
        val right = max(left, lane.right - 2f * densityPx)
        val height = max(minHeightPx, lane.height - densityPx)
        return Rect2(left, lane.top, right, lane.top + height)
    }

    /** Insets of an all-day bar inside its span of columns: 1 dp at each side. */
    fun barBox(span: Rect2, densityPx: Float): Rect2 =
        Rect2(span.left + densityPx, span.top, max(span.left + densityPx, span.right - densityPx), span.bottom)

    /**
     * The hatching of read-only events: lines at 135 degrees, 1 px wide every 7 px, the first at 6 px (the
     * `repeating-linear-gradient` of the click-dummy). The result is the sums `x + y` of the lines that cross a
     * box of [width] x [height] (all in the same unit); a line runs from `(c, 0)` to `(c - height, height)`.
     */
    fun hatchSums(width: Float, height: Float, unit: Float = 1f): List<Float> {
        val limit = width + height
        val sums = ArrayList<Float>()
        var index = 0
        while (true) {
            val c = (HATCH_FIRST + HATCH_PERIOD * index) * unit * SQRT2
            if (c > limit) break
            sums += c
            index++
        }
        return sums
    }

    private const val HATCH_FIRST = 6.5f
    private const val HATCH_PERIOD = 7f
    private val SQRT2 = sqrt(2f)
}

/** Time of day text "09:00" for the blocks and the now label. */
internal object WeekTimeText {
    private val formatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun clock(instant: Instant, zone: ZoneId): String = formatter.format(instant.atZone(zone))

    fun range(start: Instant, end: Instant, zone: ZoneId): String = clock(start, zone) + " - " + clock(end, zone)
}
