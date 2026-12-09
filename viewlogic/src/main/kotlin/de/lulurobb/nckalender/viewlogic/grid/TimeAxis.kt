package de.lulurobb.nckalender.viewlogic.grid

import kotlin.math.abs

/** Vertical measures of the time axis (AN-07, AN-08, AN-13). Heights are in one unit chosen by the caller (dp or px). */
object TimeAxis {

    const val MINUTES_PER_DAY = 1440

    /** Hour height limits and default in dp (AN-08). */
    const val MIN_HOUR_HEIGHT_DP = 14f
    const val MAX_HOUR_HEIGHT_DP = 160f
    const val DEFAULT_HOUR_HEIGHT_DP = 60f

    /** The current time stands this fraction from the top when the axis opens (AN-07, 9.6). */
    const val NOW_POSITION = 0.40f

    fun clampHourHeight(hourHeightDp: Float): Float = hourHeightDp.coerceIn(MIN_HOUR_HEIGHT_DP, MAX_HOUR_HEIGHT_DP)

    /** Largest scroll offset: the 24 hours minus the viewport, never below 0. */
    fun maxScroll(hourHeight: Float, viewportHeight: Float): Float = maxOf(0f, 24f * hourHeight - viewportHeight)

    /** Scroll offset that puts [minute] at [NOW_POSITION] of the viewport, kept inside the content (AN-07). */
    fun initialScroll(minute: Int, hourHeight: Float, viewportHeight: Float): Float =
        (minute / 60f * hourHeight - viewportHeight * NOW_POSITION).coerceIn(0f, maxScroll(hourHeight, viewportHeight))

    /** The hour label next to the now label is hidden when it is closer than [minDistance] to it (AN-13). */
    fun hourLabelHidden(hour: Int, nowMinute: Int, hourHeight: Float, minDistance: Float = 14f): Boolean =
        abs(hour * 60 - nowMinute) * hourHeight / 60f < minDistance
}
