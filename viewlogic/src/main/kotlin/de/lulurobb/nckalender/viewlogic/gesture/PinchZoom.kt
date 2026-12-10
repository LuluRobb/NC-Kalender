package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.viewlogic.grid.Offset2
import de.lulurobb.nckalender.viewlogic.grid.TimeAxis
import kotlin.math.hypot
import kotlin.math.max

/** Result of a pinch step: the new hour height and scroll offset in pixels. */
data class PinchResult(val hourHeightPx: Float, val scrollY: Float)

/** Pinch zoom of the time axis (AN-08, 9.7). Pure arithmetic. */
object PinchZoom {

    fun distance(a: Offset2, b: Offset2): Float =
        hypot(a.x - b.x, a.y - b.y)

    /**
     * The hour height after fingers moved from [startDistance] to [distance] apart: `clamp(start * factor)`
     * between the lower limit (at least [minPx], and at least the viewport divided by 24 so the axis never
     * ends early) and [maxPx].
     */
    fun hourHeight(startHourHeight: Float, startDistance: Float, distance: Float, viewportHeight: Float, minPx: Float, maxPx: Float): Float {
        val factor = if (startDistance <= 0f) 1f else distance / startDistance
        val lower = max(minPx, viewportHeight / 24f).coerceAtMost(maxPx)
        return (startHourHeight * factor).coerceIn(lower, maxPx)
    }

    /**
     * The scroll offset that keeps the time under the focus point where it is: with `focus` measured from the
     * top of the time axis viewport, `newScroll = (scroll + focus) * new / old - focus`, kept inside the content.
     */
    fun scrollFor(
        oldHourHeight: Float,
        newHourHeight: Float,
        oldScroll: Float,
        oldFocus: Float,
        newFocus: Float,
        viewportHeight: Float,
        bottomPadding: Float = 0f,
    ): Float {
        val hours = (oldScroll + oldFocus) / oldHourHeight
        return (hours * newHourHeight - newFocus).coerceIn(0f, TimeAxis.maxScroll(newHourHeight, viewportHeight, bottomPadding))
    }
}
