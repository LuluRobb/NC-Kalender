package de.lulurobb.nckalender.viewlogic.grid

import de.lulurobb.nckalender.model.OccurrenceRef
import java.time.LocalDate
import kotlin.math.floor

/** A rectangle in pixels, [left] and [top] inclusive, [right] and [bottom] exclusive. */
data class Rect2(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
}

enum class HandleEdge { TOP, BOTTOM }

enum class HandleSide { LEFT, RIGHT }

/**
 * Sizes of the week page in pixels (DESIGN 5.3 and 7): hour column [gutterWidth] 50 dp, day header
 * [headerHeight] 56 dp, bar [barHeight] 18 dp with gap [barGap] 4 dp, minimum block height 20 dp, handle hit
 * area 44 dp (9.7).
 */
data class GridMetrics(
    val gutterWidth: Float,
    val headerHeight: Float,
    val barHeight: Float,
    val barGap: Float,
    val minBlockHeight: Float,
    val handleHitSize: Float,
    /** Empty space below the 24 hours, 160 dp in the design (DESIGN 5.2 item 5); 0 gives the bare 24 hours. */
    val bottomPadding: Float = 0f,
    /** Space above the first and below the last bar row of the all-day strip, 4 dp in the design (`.bars{margin:4px 0}`). */
    val barMargin: Float = 0f,
) {
    companion object {
        /** The design values scaled by [density] (pixels per dp). */
        fun fromDensity(density: Float): GridMetrics = GridMetrics(
            gutterWidth = 50f * density,
            headerHeight = 56f * density,
            barHeight = 18f * density,
            barGap = 4f * density,
            minBlockHeight = 20f * density,
            handleHitSize = 44f * density,
            bottomPadding = TimeAxis.BOTTOM_PADDING_DP * density,
            barMargin = 4f * density,
        )
    }
}

/**
 * What is selected or being drawn at the moment (GE-02, GE-03, GE-09). The gesture machine passes it to
 * [GridGeometry.hitTest] because the handles exist only for it and its rectangle changes while it is dragged
 * (full column width then, so [lane] 0 of [laneCount] 1).
 */
sealed interface GridSelection {
    data class Event(
        val ref: OccurrenceRef,
        val column: Int,
        val startMinute: Int,
        val endMinute: Int,
        val lane: Int = 0,
        val laneCount: Int = 1,
    ) : GridSelection

    /** A new event not yet saved (GE-02). */
    data class Draft(
        val column: Int,
        val startMinute: Int,
        val endMinute: Int,
        val lane: Int = 0,
        val laneCount: Int = 1,
    ) : GridSelection

    data class Bar(val ref: OccurrenceRef, val firstColumn: Int, val lastColumn: Int, val row: Int) : GridSelection
}

/** What lies under a touch point (9.7). */
sealed interface GridHit {
    data class DayHeader(val day: LocalDate) : GridHit
    data class AllDayBar(val ref: OccurrenceRef, val writable: Boolean) : GridHit
    data class AllDayFree(val day: LocalDate) : GridHit
    data class BarHandle(val ref: OccurrenceRef, val side: HandleSide) : GridHit
    data class Event(val ref: OccurrenceRef, val writable: Boolean) : GridHit
    data class Handle(val ref: OccurrenceRef, val edge: HandleEdge) : GridHit
    data object Draft : GridHit
    data class DraftHandle(val edge: HandleEdge) : GridHit

    /** [minute] counts from 0:00 of [day], 0..1439, not rounded. */
    data class FreeTime(val day: LocalDate, val minute: Int) : GridHit

    /** Hour column or outside of the page. */
    data object Outside : GridHit
}

/**
 * Geometry of a week page in pixels (9.7). Origin top left of the page: day header, all-day strip and the
 * viewport of the time axis follow below each other. The time axis scrolls by [scrollY]; header and strip stand
 * still. Pure data and arithmetic, so hit testing and later the gesture machines run on the JVM.
 */
data class GridGeometry(
    val layout: WeekGridLayout,
    val metrics: GridMetrics,
    val width: Float,
    val viewportHeight: Float,
    val hourHeight: Float,
    val scrollY: Float,
) {
    val days: List<LocalDate> get() = layout.days
    val columnCount: Int get() = layout.days.size
    val columnWidth: Float get() = (width - metrics.gutterWidth) / columnCount

    /**
     * Height of the all-day strip, 0 without bars: [GridMetrics.barMargin] above, the rows of bar plus gap (the last
     * gap stays), [GridMetrics.barMargin] below, as in the click-dummy.
     */
    val allDayHeight: Float
        get() = if (layout.barRows == 0) 0f else 2f * metrics.barMargin + layout.barRows * (metrics.barHeight + metrics.barGap)

    /** Top of the time axis viewport. */
    val gridTop: Float get() = metrics.headerHeight + allDayHeight
    val contentHeight: Float get() = 24f * hourHeight + metrics.bottomPadding
    val maxScrollY: Float get() = TimeAxis.maxScroll(hourHeight, viewportHeight, metrics.bottomPadding)

    fun columnLeft(column: Int): Float = metrics.gutterWidth + column * columnWidth

    /** Day column under [x], clamped to the visible days (like the click-dummy `xToCol`). */
    fun columnAt(x: Float): Int = floor((x - metrics.gutterWidth) / columnWidth).toInt().coerceIn(0, columnCount - 1)

    fun dayAt(x: Float): LocalDate = days[columnAt(x)]

    /** Screen y of a minute of the day. */
    fun yOfMinute(minute: Float): Float = gridTop - scrollY + minute * hourHeight / 60f

    /** Minute of the day (fractional, not clamped; the bottom padding lies beyond 1440) at screen y. */
    fun minuteAt(y: Float): Float = (y - gridTop + scrollY) * 60f / hourHeight

    /** Rectangle of a block of the time axis; at least [GridMetrics.minBlockHeight] high. */
    fun blockRect(column: Int, startMinute: Int, endMinute: Int, lane: Int = 0, laneCount: Int = 1): Rect2 {
        val laneWidth = columnWidth / laneCount
        val left = columnLeft(column) + lane * laneWidth
        val top = yOfMinute(startMinute.toFloat())
        val height = maxOf(metrics.minBlockHeight, (endMinute - startMinute) * hourHeight / 60f)
        return Rect2(left, top, left + laneWidth, top + height)
    }

    fun eventRect(event: GridEvent): Rect2 =
        blockRect(event.column, event.placement.startMinute, event.placement.endMinute, event.placement.lane, event.placement.laneCount)

    /** Rectangle of a bar of the all-day strip. */
    fun barRect(firstColumn: Int, lastColumn: Int, row: Int): Rect2 {
        val top = metrics.headerHeight + metrics.barMargin + row * (metrics.barHeight + metrics.barGap)
        return Rect2(columnLeft(firstColumn), top, columnLeft(lastColumn + 1), top + metrics.barHeight)
    }

    fun barRect(bar: GridBar): Rect2 = barRect(bar.placement.firstColumn, bar.placement.lastColumn, bar.placement.row)

    /**
     * What is at [pos] (9.7). Order: handles of the [selection], then draft, selected block, events and bars,
     * then free time or free all-day strip, then the day header. The strip never reports a draft or an event
     * hit outside its bars (long press and double tap there do nothing, GE-15).
     */
    fun hitTest(pos: Offset2, selection: GridSelection? = null): GridHit {
        val inViewport = pos.y >= gridTop && pos.y < gridTop + viewportHeight
        if (selection != null) handleHit(selection, pos, inViewport)?.let { return it }
        if (pos.x < metrics.gutterWidth || pos.x >= width || pos.y < 0f) return GridHit.Outside
        if (pos.y < metrics.headerHeight) return GridHit.DayHeader(dayAt(pos.x))
        if (pos.y < gridTop) return barHit(pos, selection) ?: GridHit.AllDayFree(dayAt(pos.x))
        if (!inViewport) return GridHit.Outside
        return eventHit(pos, selection) ?: GridHit.FreeTime(dayAt(pos.x), floor(minuteAt(pos.y)).toInt().coerceIn(0, 1439))
    }

    private fun barHit(pos: Offset2, selection: GridSelection?): GridHit? {
        val selectedBar = selection as? GridSelection.Bar
        if (selectedBar != null && barRect(selectedBar.firstColumn, selectedBar.lastColumn, selectedBar.row).contains(pos.x, pos.y)) {
            return GridHit.AllDayBar(selectedBar.ref, writable = true)
        }
        for (bar in layout.bars) {
            if (selectedBar != null && bar.ref == selectedBar.ref) continue
            if (barRect(bar).contains(pos.x, pos.y)) return GridHit.AllDayBar(bar.ref, !bar.occurrence.readOnly)
        }
        return null
    }

    private fun eventHit(pos: Offset2, selection: GridSelection?): GridHit? {
        if (selection is GridSelection.Draft &&
            blockRect(selection.column, selection.startMinute, selection.endMinute, selection.lane, selection.laneCount)
                .contains(pos.x, pos.y)
        ) {
            return GridHit.Draft
        }
        val selected = selection as? GridSelection.Event
        if (selected != null &&
            blockRect(selected.column, selected.startMinute, selected.endMinute, selected.lane, selected.laneCount)
                .contains(pos.x, pos.y)
        ) {
            return GridHit.Event(selected.ref, writable = true)
        }
        for (event in layout.events) {
            if (selected != null && event.ref == selected.ref) continue
            if (eventRect(event).contains(pos.x, pos.y)) return GridHit.Event(event.ref, !event.occurrence.readOnly)
        }
        return null
    }

    private fun handleHit(selection: GridSelection, pos: Offset2, inViewport: Boolean): GridHit? {
        when (selection) {
            is GridSelection.Event -> {
                val edge = blockHandleEdge(
                    blockRect(selection.column, selection.startMinute, selection.endMinute, selection.lane, selection.laneCount),
                    pos,
                    inViewport,
                )
                return edge?.let { GridHit.Handle(selection.ref, it) }
            }
            is GridSelection.Draft -> {
                val edge = blockHandleEdge(
                    blockRect(selection.column, selection.startMinute, selection.endMinute, selection.lane, selection.laneCount),
                    pos,
                    inViewport,
                )
                return edge?.let { GridHit.DraftHandle(it) }
            }
            is GridSelection.Bar -> {
                // The day header does nothing (GE-01): a bar handle never reaches into it.
                val side = if (pos.y < metrics.headerHeight) null else barHandleSide(barRect(selection.firstColumn, selection.lastColumn, selection.row), pos)
                return side?.let { GridHit.BarHandle(selection.ref, it) }
            }
        }
    }

    /**
     * Handles sit on the middle of the top and bottom edge (DESIGN 7). The hit area is [GridMetrics.handleHitSize]
     * square around the handle; on a block lower than that it reaches only outward so the block stays grabbable.
     */
    private fun blockHandleEdge(rect: Rect2, pos: Offset2, inViewport: Boolean): HandleEdge? {
        if (!inViewport) return null
        val size = metrics.handleHitSize
        val outwardOnly = rect.height < size
        val xs = rect.centerX - size / 2f
        val xe = rect.centerX + size / 2f
        if (pos.x < xs || pos.x >= xe) return null
        val top = if (outwardOnly) Rect2(xs, rect.top - size, xe, rect.top) else Rect2(xs, rect.top - size / 2f, xe, rect.top + size / 2f)
        val bottom = if (outwardOnly) Rect2(xs, rect.bottom, xe, rect.bottom + size) else Rect2(xs, rect.bottom - size / 2f, xe, rect.bottom + size / 2f)
        return when {
            top.contains(pos.x, pos.y) -> HandleEdge.TOP
            bottom.contains(pos.x, pos.y) -> HandleEdge.BOTTOM
            else -> null
        }
    }

    /**
     * Handles of a selected bar sit left and right in the middle (DESIGN 7). Centred on the edge when the bar is
     * wide enough for two areas, else outward; where outward leaves the page the area reaches inward instead.
     */
    private fun barHandleSide(rect: Rect2, pos: Offset2): HandleSide? {
        val size = metrics.handleHitSize
        if (pos.y < rect.centerY - size / 2f || pos.y >= rect.centerY + size / 2f) return null
        val wide = rect.width >= 2f * size
        val left = if (wide) {
            Pair(rect.left - size / 2f, rect.left + size / 2f)
        } else {
            val outward = Pair(maxOf(0f, rect.left - size), rect.left)
            if (outward.second - outward.first >= size / 2f) outward else Pair(rect.left, rect.left + minOf(size, rect.width / 2f))
        }
        val right = if (wide) {
            Pair(rect.right - size / 2f, rect.right + size / 2f)
        } else {
            val outward = Pair(rect.right, minOf(width, rect.right + size))
            if (outward.second - outward.first >= size / 2f) outward else Pair(rect.right - minOf(size, rect.width / 2f), rect.right)
        }
        return when {
            pos.x >= left.first && pos.x < left.second -> HandleSide.LEFT
            pos.x >= right.first && pos.x < right.second -> HandleSide.RIGHT
            else -> null
        }
    }
}
