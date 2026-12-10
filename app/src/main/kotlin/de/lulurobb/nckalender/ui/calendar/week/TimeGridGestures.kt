package de.lulurobb.nckalender.ui.calendar.week

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import androidx.compose.runtime.withFrameMillis
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.ui.calendar.CalendarModel
import de.lulurobb.nckalender.ui.calendar.longPressWait
import de.lulurobb.nckalender.viewlogic.gesture.GestureConfig
import de.lulurobb.nckalender.viewlogic.gesture.GestureEffect
import de.lulurobb.nckalender.viewlogic.gesture.GestureInput
import de.lulurobb.nckalender.viewlogic.gesture.HapticKind
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * The adapter between the pure gesture machine and the app (9.7, AP-19b): it feeds inputs to the [CalendarModel]
 * (which owns the machine and applies the effects about data) and applies the effects about the screen: haptics,
 * the swipe offset of the pager, zoom and scroll of the [TimeAxisState], auto-scroll, opening the detail view and the
 * form. Kept free of pointer events, so the translation of effects is tested on the JVM; the pointer events are
 * translated by [timeGridGestures].
 *
 * @param densityPx display density (pixels per dp), for the thresholds of the machine
 * @param bottomInsetPx part of the time axis covered by the navigation bar (the auto-scroll zone ends above it)
 */
@Stable
class WeekGestureController(
    private val model: CalendarModel,
    private val axis: TimeAxisState,
    private val densityPx: () -> Float,
    private val bottomInsetPx: () -> Float = { 0f },
    private val haptic: (HapticKind) -> Unit,
    private val onOpenDetail: (OccurrenceRef) -> Unit,
    private val onOpenNewForm: (LocalDateTime, LocalDateTime, Boolean) -> Unit,
) {
    /** The sideways shift of the pager while a swipe runs, damped to 40 % of the finger (GE-10, 9.6). */
    var swipeOffset: Float by mutableFloatStateOf(0f)
        private set

    /** Auto-scroll speed in px per second, 0 = off (GE-13). */
    var autoScrollSpeed: Float by mutableFloatStateOf(0f)
        private set

    /** Time in ms after which a held finger counts as long press (GE-02, GE-03); the adapter arms its timer with it. */
    val longPressMs: Long = GestureConfig.fromDensity(1f).longPressMs

    /**
     * Gives one input to the machine and applies the effects for the screen. Returns true when the pointer event is
     * claimed and must be consumed (swipe, long press, drag, pinch).
     */
    fun dispatch(input: GestureInput, geometry: GridGeometry): Boolean {
        val result = model.onGestureInput(input, geometry, densityPx(), bottomInsetPx())
        for (effect in result.effects) apply(effect)
        return result.consume
    }

    /** True while the time axis still flings: the touch that stops the fling is no tap on the grid (it is not given to the machine). */
    val isFlinging: Boolean get() = axis.isScrolling

    /** Applies an effect of a call without a pointer event, for example `AutoScroll(0)` after ending a selection by back (9.7). */
    fun applyExternal(effect: GestureEffect) = apply(effect)

    /** Stops the auto-scroll, when the touch ends or the adapter leaves the composition. */
    fun stopAutoScroll() {
        autoScrollSpeed = 0f
    }

    private fun apply(effect: GestureEffect) {
        when (effect) {
            is GestureEffect.Haptic -> haptic(effect.kind)
            is GestureEffect.SwipeProgress -> swipeOffset = effect.dx * SWIPE_DAMPING
            is GestureEffect.Zoom -> {
                val dp = effect.hourHeightPx / densityPx()
                // Only the axis state moves while pinching; the model gets the height when the fingers lift (pinchFinished).
                axis.setHourHeight(dp)
                axis.scrollTo(effect.scrollY)
            }
            is GestureEffect.AutoScroll -> autoScrollSpeed = effect.pxPerSecond
            is GestureEffect.OpenDetail -> onOpenDetail(effect.ref)
            is GestureEffect.OpenNewForm -> onOpenNewForm(effect.start, effect.end, effect.allDay)
            // Data effects were applied by the model; the month effects do not occur in the week.
            else -> Unit
        }
    }

    /** One frame of auto-scroll: scrolls by speed x [dtMs] and tells the machine, with the geometry of the new scroll (GE-13). */
    fun autoScrollFrame(dtMs: Long, nowMs: Long, geometry: () -> GridGeometry) {
        val speed = autoScrollSpeed
        if (speed == 0f || dtMs <= 0L) return
        // A frame after a pause (the app was in the background) must not jump: at most 50 ms count.
        val step = dtMs.coerceAtMost(MAX_FRAME_MS)
        val before = geometry()
        val next = (before.scrollY + speed * step / 1000f).coerceIn(0f, before.maxScrollY)
        axis.scrollTo(next)
        dispatch(GestureInput.Frame(nowMs), geometry())
    }

    /** The fingers of a pinch lifted: the hour height is stored in the settings (AN-08). */
    fun pinchFinished() {
        model.setHourHeight(axis.hourHeightDp, persist = true)
    }

    companion object {
        /** The pager follows the finger by this share of its way (9.6). */
        const val SWIPE_DAMPING = 0.4f

        /** The longest step of one auto-scroll frame in ms. */
        const val MAX_FRAME_MS = 50L
    }
}

/**
 * Translates pointer events of the whole page into gesture inputs (9.7) and consumes the ones the machine claims.
 *
 * Routing: the handler reads in [PointerEventPass.Initial], before the children see the events, so it can claim them.
 * It sends `Down`, `Move` and `Up` of the first finger and arms a timer for the long press (`LongPressTimeout`, 400 ms,
 * `withTimeoutOrNull` around the wait for the next event). Events are consumed only when the machine says so (swipe,
 * long press and drag, pinch); everything else, mainly a vertical move, stays unconsumed, so the `scrollable` of the
 * time axis below (Main pass, it ignores consumed changes) scrolls with its fling. A second finger sends
 * `ExtraPointerDown` and then `PinchMove` until one finger lifts (`PinchEnd`); the rest of that touch is ignored. A cancelled
 * gesture sends `Cancel`. Auto-scroll runs as a frame loop while the machine asks for it (`Frame` after each scroll).
 * The times of the gesture inputs, and the long press timer, are on the clock of the pointer events ([longPressWait]).
 *
 * [geometry] must return a fresh geometry with the current scroll offset and hour height on every call.
 */
@Composable
fun Modifier.timeGridGestures(
    controller: WeekGestureController,
    enabled: () -> Boolean = { true },
    geometry: () -> GridGeometry,
): Modifier {
    val currentGeometry by rememberUpdatedState(geometry)
    val currentEnabled by rememberUpdatedState(enabled)
    return pointerInput(controller) {
        try {
            coroutineScope {
                launch {
                    snapshotFlow { controller.autoScrollSpeed != 0f }.collectLatest { active ->
                        if (!active) return@collectLatest
                        var last = SystemClock.uptimeMillis()
                        while (true) {
                            withFrameMillis { }
                            val now = SystemClock.uptimeMillis()
                            controller.autoScrollFrame(now - last, now) { currentGeometry() }
                            last = now
                        }
                    }
                }
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    // Not the page of this adapter (another view or a page in transition), or a touch that stops a fling: the touch
                    // is no gesture of the grid. Nothing is given to the machine and nothing is consumed (A1, A7).
                    if (!currentEnabled() || controller.isFlinging) {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.none { it.pressed }) break
                        }
                        return@awaitEachGesture
                    }
                    val primary = first.id
                    val downTime = first.uptimeMillis
                    var finished = false
                    var timerArmed = true
                    var lastEventTime = downTime
                    var pinchPair: Pair<PointerId, PointerId>? = null
                    var afterPinch = false
                    try {
                        controller.dispatch(GestureInput.Down(first.position.toOffset2(), downTime), currentGeometry())
                        while (true) {
                            val event = if (timerArmed) {
                                withTimeoutOrNull(longPressWait(downTime, controller.longPressMs, lastEventTime)) { awaitPointerEvent(PointerEventPass.Initial) }
                            } else {
                                awaitPointerEvent(PointerEventPass.Initial)
                            }
                            if (event == null) {
                                timerArmed = false
                                controller.dispatch(GestureInput.LongPressTimeout(downTime + controller.longPressMs), currentGeometry())
                                continue
                            }
                            val changes = event.changes
                            lastEventTime = maxOf(lastEventTime, changes.maxOfOrNull { it.uptimeMillis } ?: lastEventTime)
                            val allUp = changes.none { it.pressed }

                            val pair = pinchPair
                            if (pair != null) {
                                val a = changes.firstOrNull { it.id == pair.first }
                                val b = changes.firstOrNull { it.id == pair.second }
                                if (a == null || b == null || !a.pressed || !b.pressed) {
                                    controller.dispatch(GestureInput.PinchEnd, currentGeometry())
                                    controller.pinchFinished()
                                    pinchPair = null
                                    afterPinch = true
                                } else {
                                    controller.dispatch(GestureInput.PinchMove(a.position.toOffset2(), b.position.toOffset2()), currentGeometry())
                                }
                                changes.forEach { it.consume() }
                                if (allUp) {
                                    finished = true
                                    break
                                }
                                continue
                            }
                            if (afterPinch) {
                                if (allUp) {
                                    finished = true
                                    break
                                }
                                continue
                            }

                            val main = changes.firstOrNull { it.id == primary }
                            val extra = changes.firstOrNull { it.id != primary && it.changedToDownIgnoreConsumed() }
                            if (main != null && main.pressed && extra != null) {
                                val claimed = controller.dispatch(
                                    GestureInput.ExtraPointerDown(main.position.toOffset2(), extra.position.toOffset2(), extra.uptimeMillis),
                                    currentGeometry(),
                                )
                                if (claimed) {
                                    pinchPair = primary to extra.id
                                    changes.forEach { it.consume() }
                                }
                                continue
                            }
                            if (main == null) {
                                if (allUp) break
                                continue
                            }
                            when {
                                main.changedToUpIgnoreConsumed() -> {
                                    if (controller.dispatch(GestureInput.Up(main.position.toOffset2(), main.uptimeMillis), currentGeometry())) main.consume()
                                    finished = true
                                    break
                                }
                                main.positionChangedIgnoreConsumed() -> {
                                    if (controller.dispatch(GestureInput.Move(main.position.toOffset2(), main.uptimeMillis), currentGeometry())) main.consume()
                                }
                            }
                        }
                    } finally {
                        if (!finished) controller.dispatch(GestureInput.Cancel, currentGeometry())
                        // A pinch that was cancelled still stores the hour height it reached (A6); the auto-scroll never outlives a touch.
                        if (pinchPair != null) controller.pinchFinished()
                        controller.stopAutoScroll()
                    }
                }
            }
        } finally {
            controller.stopAutoScroll()
        }
    }
}

private fun androidx.compose.ui.geometry.Offset.toOffset2() = Offset2(x, y)
