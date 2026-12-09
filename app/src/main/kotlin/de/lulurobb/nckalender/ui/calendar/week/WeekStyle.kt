package de.lulurobb.nckalender.ui.calendar.week

import de.lulurobb.nckalender.viewlogic.grid.Rect2
import de.lulurobb.nckalender.viewlogic.grid.TimeAxis
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.sqrt

/**
 * How the text of an event block is laid out for a block of a given size (DESIGN 5.3 and the final container queries of
 * the click-dummy). The queries compare the content box, that is the block size minus the padding: one title line up to a
 * content height of 34 dp or a content width of 20 dp or less, four lines from a content height of 90 dp, else two; the
 * time line only above a content height of 50 and a content width above 44 dp (DESIGN 5.3: "schmal, unter 44 breit: ohne
 * Uhrzeit"; the dummy's last query hides it already at 63 dp, which on a 411 dp phone removes the time from every block of
 * the work week, so the text of DESIGN 5.3 wins, E1); title 11 with letter spacing -0.01 em at a content width of 63 dp or
 * less. Words are never broken inside ([WordWrap]). Padding is 2 / 4 / 2 / 5 dp (top, end, bottom, start), 2 / 1 / 2 / 2 dp in a lane under
 * 44 dp. Sizes in dp.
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

        /** At this content width or less the time line is dropped (DESIGN 5.3). */
        const val NO_TIME_WIDTH_DP = 44f
        const val VERY_NARROW_WIDTH_DP = 20f
        const val NARROW_LANE_DP = 44f

        /** [widthDp] and [heightDp] are the size of the drawn block, [laneWidthDp] the width of its lane. */
        fun of(widthDp: Float, heightDp: Float, laneWidthDp: Float): EventBlockLook {
            val tightPadding = laneWidthDp < NARROW_LANE_DP
            val padStart = if (tightPadding) 2f else 5f
            val padEnd = if (tightPadding) 1f else 4f
            val padTop = 2f
            val padBottom = 2f
            val contentWidth = widthDp - padStart - padEnd
            val contentHeight = heightDp - padTop - padBottom
            val narrow = contentWidth <= NARROW_WIDTH_DP
            return EventBlockLook(
                titleLines = when {
                    contentWidth <= VERY_NARROW_WIDTH_DP -> 1
                    contentHeight <= SHORT_HEIGHT_DP -> 1
                    contentHeight >= FOUR_LINES_HEIGHT_DP -> 4
                    else -> 2
                },
                titleSizeSp = if (narrow) 11f else 12f,
                tight = narrow,
                showTime = contentHeight > NO_TIME_HEIGHT_DP && contentWidth > NO_TIME_WIDTH_DP,
                padStartDp = padStart,
                padTopDp = padTop,
                padEndDp = padEnd,
                padBottomDp = padBottom,
            )
        }
    }
}

/** Which hour labels of the hour column are drawn (AN-13): the one next to the now label is hidden. */
internal object HourLabels {

    /** The hours 1..23 whose label is shown; [nowMinute] null without a now label (today not in the view). Heights in one unit. */
    fun shown(nowMinute: Int?, hourHeight: Float, minDistance: Float): List<Int> =
        (1..23).filter { nowMinute == null || !TimeAxis.hourLabelHidden(it, nowMinute, hourHeight, minDistance) }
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

    /**
     * The drawn box of a block in the time axis content, whose top is the top of the viewport ([gridTop] below the top of the
     * page): [GridGeometry.blockRect] counts from the top of the page like the hit test, the layer inside the time axis
     * starts [gridTop] lower, like the hour lines ([GridBackground] subtracts it as well).
     */
    fun eventBoxInAxis(lane: Rect2, gridTop: Float, densityPx: Float, minHeightPx: Float): Rect2 {
        val box = eventBox(lane, densityPx, minHeightPx)
        return Rect2(box.left, box.top - gridTop, box.right, box.bottom - gridTop)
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

    /** A minute of the day as "09:15"; 1440 (the end of the day) reads "24:00" like the click-dummy. */
    fun minute(minuteOfDay: Int): String = String.format(Locale.ROOT, "%02d:%02d", minuteOfDay / 60, minuteOfDay % 60)

    fun minuteRange(start: Int, end: Int): String = minute(start) + " - " + minute(end)
}
