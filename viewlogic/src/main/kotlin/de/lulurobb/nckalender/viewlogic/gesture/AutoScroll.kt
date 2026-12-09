package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.viewlogic.grid.GridGeometry

/** Automatic scrolling while dragging near the edge of the time axis (GE-13, DESIGN 7). */
object AutoScroll {

    /**
     * Signed scroll speed in pixels per second for a finger at screen height [y]: 0 outside the edge zones,
     * growing linearly to one hour per second ([GestureConfig.autoScrollHoursPerSecond]) at the very edge.
     * Negative scrolls up. Zero too when the axis is already at that end.
     */
    fun speed(y: Float, geometry: GridGeometry, config: GestureConfig): Float {
        val edge = config.autoScrollEdgePx
        if (edge <= 0f) return 0f
        val top = geometry.gridTop
        val bottom = top + geometry.viewportHeight - config.autoScrollBottomInsetPx
        val unit = when {
            y < top + edge -> -(1f - ((y - top) / edge).coerceIn(0f, 1f))
            y > bottom - edge -> 1f - ((bottom - y) / edge).coerceIn(0f, 1f)
            else -> 0f
        }
        val atLimit = (unit < 0f && geometry.scrollY <= 0f) || (unit > 0f && geometry.scrollY >= geometry.maxScrollY)
        return if (atLimit) 0f else unit * geometry.hourHeight * config.autoScrollHoursPerSecond
    }
}
