package de.lulurobb.nckalender.viewlogic.gesture

/**
 * Thresholds of the gesture machines (9.7, DESIGN 7). Lengths are in pixels, the Compose adapter converts
 * from dp (touch slop 8 dp, double tap slop 24 dp, auto-scroll edge 56 dp, hour height 14 to 160 dp).
 * The machine reads it on every input, so the adapter may replace the whole config when a setting changes
 * (default duration ES-04, density).
 *
 * @property longPressMs time until a held finger counts as long press (GE-02, GE-03).
 * @property doubleTapMs maximum time between the ends of two taps (GE-15).
 * @property fastSwipeMs a swipe shorter than this needs only half of [swipeThresholdPx] (flick, GE-10).
 * @property autoScrollEdgePx height of the zone at the top and bottom of the time axis in which dragging scrolls (GE-13).
 * @property autoScrollBottomInsetPx part of the bottom of the viewport that is covered by the navigation bar.
 * @property autoScrollHoursPerSecond scroll speed at the very edge, in hours per second (like the click-dummy).
 * @property minHourHeightPx lower pinch limit; the machine raises it so that 24 hours never get smaller than the viewport.
 */
data class GestureConfig(
    val touchSlopPx: Float,
    val doubleTapSlopPx: Float,
    val autoScrollEdgePx: Float,
    val swipeThresholdPx: Float,
    val defaultDurationMinutes: Int,
    val minHourHeightPx: Float,
    val maxHourHeightPx: Float,
    val longPressMs: Long = 400,
    val doubleTapMs: Long = 300,
    val fastSwipeMs: Long = 300,
    val snapMinutes: Int = 15,
    val minDurationMinutes: Int = 15,
    val autoScrollBottomInsetPx: Float = 0f,
    val autoScrollHoursPerSecond: Float = 1f,
) {
    companion object {
        /** The design values scaled by [density] (pixels per dp). */
        fun fromDensity(density: Float, defaultDurationMinutes: Int = 60): GestureConfig = GestureConfig(
            touchSlopPx = 8f * density,
            doubleTapSlopPx = 24f * density,
            autoScrollEdgePx = 56f * density,
            swipeThresholdPx = 70f * density,
            defaultDurationMinutes = defaultDurationMinutes,
            minHourHeightPx = 14f * density,
            maxHourHeightPx = 160f * density,
        )
    }
}
