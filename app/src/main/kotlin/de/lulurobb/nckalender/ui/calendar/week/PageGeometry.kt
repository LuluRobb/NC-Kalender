package de.lulurobb.nckalender.ui.calendar.week

import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import kotlin.math.max

/**
 * The geometry of one week page (9.7), assembled from the page size, the layout and the shared [TimeAxisState].
 * It is the single place that turns those into a [GridGeometry]; every drawing layer and the later gesture adapter
 * ask it, so they agree on every pixel. The calculations themselves are `:viewlogic` ([GridGeometry]).
 *
 * The functions that read the scroll offset or the hour height read Compose state, so call them in a draw,
 * layout or pointer lambda, not during composition (that would recompose on every scroll step).
 */
class PageGeometry internal constructor(
    val grid: WeekGridLayout,
    val metrics: GridMetrics,
    val widthPx: Float,
    val heightPx: Float,
    /** Pixels per dp. */
    val density: Float,
    val axis: TimeAxisState,
) {
    /** Geometry without time axis state: day columns, header and all-day bars (they do not scroll or zoom). */
    val strip: GridGeometry = GridGeometry(grid, metrics, widthPx, viewportHeight = 0f, hourHeight = 0f, scrollY = 0f)

    /** Top of the time axis viewport, below the day header and the all-day strip. */
    val gridTop: Float get() = strip.gridTop

    /** Height of the time axis viewport. */
    val viewportPx: Float = max(0f, heightPx - strip.gridTop)

    /** Hour height in pixels (reads state). */
    fun hourHeightPx(): Float = axis.hourHeightDp * density

    /** The scroll offset of the time axis in pixels, clamped to this page's content (reads state). */
    fun scrollPx(): Float = axis.resolveScroll(hourHeightPx(), viewportPx, metrics.bottomPadding)

    /** Geometry at scroll offset 0: positions in the scrolling content (reads the hour height only). */
    fun contentGeometry(): GridGeometry = GridGeometry(grid, metrics, widthPx, viewportPx, hourHeightPx(), 0f)

    /** The geometry as the user sees it now, with the scroll offset (reads state). A gesture adapter calls this. */
    fun current(): GridGeometry = GridGeometry(grid, metrics, widthPx, viewportPx, hourHeightPx(), scrollPx())
}
