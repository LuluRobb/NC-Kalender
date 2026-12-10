package de.lulurobb.nckalender.ui.calendar.week

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import de.lulurobb.nckalender.viewlogic.grid.TimeAxis

/**
 * The vertical position and the hour height of the time axis, shared by all pages of the paging container (9.6)
 * and hoisted out of the pages, so a new page opens at the same time of day and a gesture adapter can scroll and
 * zoom it (AN-07, AN-08). Compose state, read in the layout and draw phase only, so scrolling never recomposes.
 *
 * - Scroll: [scrollTo] stores an explicit offset in pixels. As long as none was stored, the axis shows the
 *   initial position of [focusMinute] (the current time stands 40 % from the top, AN-07). The readers clamp the
 *   offset to the content of their own page ([resolveScroll]), the state does not know the viewport.
 * - Hour height: [hourHeightDp] in dp, 14..160 (AN-08). The model owns the persisted value; the route copies it here.
 */
@Stable
class TimeAxisState(
    hourHeightDp: Float = TimeAxis.DEFAULT_HOUR_HEIGHT_DP,
    focusMinute: Int = DEFAULT_FOCUS_MINUTE,
    explicitScroll: Float? = null,
) {

    /** Hour height in dp. */
    var hourHeightDp: Float by mutableFloatStateOf(TimeAxis.clampHourHeight(hourHeightDp))
        private set

    /** The minute of the day the initial position centres on (AN-07). */
    var focusMinute: Int by mutableIntStateOf(focusMinute)
        private set

    internal var explicitScroll: Float? by mutableStateOf(explicitScroll)

    /** The scroll state of the visible time grid, registered by it: tells the gesture adapter that a fling is running. */
    internal var scrollable: ScrollableState? = null

    /** True while the time grid scrolls or flings. A touch that starts then only stops the fling (A1). */
    val isScrolling: Boolean get() = scrollable?.isScrollInProgress == true

    /** Sets the hour height (clamped to 14..160 dp). The scroll offset stays as it is; a zoom gesture adjusts it. */
    fun setHourHeight(dp: Float) {
        hourHeightDp = TimeAxis.clampHourHeight(dp)
    }

    /** Stores the scroll offset in pixels. It is not clamped here; see [resolveScroll]. */
    fun scrollTo(pixels: Float) {
        explicitScroll = pixels
    }

    /** Forgets the stored offset: the axis opens at [minute] like at the start (AN-07), used by "Heute" (GE-11). */
    fun focusOn(minute: Int) {
        focusMinute = minute.coerceIn(0, TimeAxis.MINUTES_PER_DAY)
        explicitScroll = null
    }

    /** True once a scroll offset was stored (by a gesture or by [scrollTo]). */
    val hasExplicitScroll: Boolean get() = explicitScroll != null

    /**
     * The scroll offset to draw for a page with the given measures (all in pixels): the stored one or the initial
     * position, clamped to the page's content.
     */
    fun resolveScroll(hourHeightPx: Float, viewportPx: Float, bottomPaddingPx: Float): Float {
        val max = TimeAxis.maxScroll(hourHeightPx, viewportPx, bottomPaddingPx)
        val wanted = explicitScroll ?: TimeAxis.initialScroll(focusMinute, hourHeightPx, viewportPx, bottomPaddingPx)
        return wanted.coerceIn(0f, max)
    }

    companion object {
        /** Keeps the position over a rotation or process death (AN-11): hour height, focus minute and the stored offset. */
        val Saver: Saver<TimeAxisState, Any> = listSaver<TimeAxisState, Float>(
            save = { listOf(it.hourHeightDp, it.focusMinute.toFloat(), it.explicitScroll ?: Float.NaN) },
            restore = { TimeAxisState(it[0], it[1].toInt(), it[2].takeUnless { value -> value.isNaN() }) },
        )

        /** Used when the state is created without a time: the working day starts at 8:00. */
        const val DEFAULT_FOCUS_MINUTE: Int = 8 * 60
    }
}

/** A [TimeAxisState] that survives rotation and process death with its scroll position (AN-11). */
@Composable
fun rememberTimeAxisState(hourHeightDp: Float, focusMinute: Int): TimeAxisState =
    rememberSaveable(saver = TimeAxisState.Saver) { TimeAxisState(hourHeightDp, focusMinute) }
