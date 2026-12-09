package de.lulurobb.nckalender.ui.calendar

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import de.lulurobb.nckalender.ui.calendar.week.WeekGestureController
import de.lulurobb.nckalender.viewlogic.gesture.GestureConfig
import de.lulurobb.nckalender.viewlogic.gesture.GestureEffect
import de.lulurobb.nckalender.viewlogic.gesture.GestureInput
import de.lulurobb.nckalender.viewlogic.gesture.HapticKind
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalDateTime

/** The haptic feedback of a [HapticKind] (GE-14). */
internal fun HapticKind.toFeedback(): HapticFeedbackType = when (this) {
    HapticKind.LONG_PRESS -> HapticFeedbackType.LongPress
    HapticKind.TICK -> HapticFeedbackType.SegmentFrequentTick
    HapticKind.DAY_CHANGE -> HapticFeedbackType.SegmentTick
}

/**
 * The sideways shift of the pager while a swipe runs, damped to 40 % of the finger (GE-10, 9.6): the part of the adapters of
 * the month and the day view that is shown on the screen. Both controllers take the swipe effects here.
 */
@Stable
class SwipeOffset {
    var value: Float by mutableFloatStateOf(0f)
        private set

    /** The page follows the finger by [dx] pixels (the machine sends the raw distance); 0 ends the swipe. */
    fun follow(dx: Float) {
        value = dx * WeekGestureController.SWIPE_DAMPING
    }
}

/**
 * The adapter between the month gesture machine and the app (AP-20, 9.7): it feeds inputs to the [CalendarModel], which
 * owns the machine and applies the effects about data (selecting a day, opening the day view, the dragged range, paging),
 * and carries out the rest: haptics, the swipe offset of the pager and opening the form for a new event. Free of pointer
 * events, so it is tested on the JVM; [touchGestures] translates the pointer events.
 *
 * @param densityPx display density, for the thresholds of the machine
 */
@Stable
class MonthGestureController(
    private val model: CalendarModel,
    private val densityPx: () -> Float,
    private val haptic: (HapticKind) -> Unit,
    private val onOpenNewForm: (LocalDateTime, LocalDateTime, Boolean) -> Unit,
) {
    private val offset = SwipeOffset()

    /** The sideways shift of the pager while a swipe runs. */
    val swipeOffset: Float get() = offset.value

    /** Time after which a held finger counts as long press (GE-07). */
    val longPressMs: Long = GestureConfig.fromDensity(1f).longPressMs

    /** Gives one input to the machine; true when the pointer event is claimed and must be consumed (swipe, long press and drag, tap). */
    fun dispatch(input: GestureInput, geometry: MonthGeometry): Boolean {
        val result = model.onMonthInput(input, geometry, densityPx())
        for (effect in result.effects) applyExternal(effect)
        return result.consume
    }

    /** Applies an effect of a call without a pointer event: a cancelled touch resets the swipe offset, a view change as well (m6). */
    fun applyExternal(effect: GestureEffect) {
        when (effect) {
            is GestureEffect.Haptic -> haptic(effect.kind)
            is GestureEffect.SwipeProgress -> offset.follow(effect.dx)
            is GestureEffect.OpenNewForm -> onOpenNewForm(effect.start, effect.end, effect.allDay)
            else -> Unit
        }
    }

    /**
     * A tap on [day] by a screen reader (the cell has no pointer events of its own): the same decision as a finger, select,
     * open the day view or open the form, taken by the machine with a touch in the middle of the cell.
     */
    fun activate(day: LocalDate, geometry: MonthGeometry) {
        val center = cellCenter(day, geometry) ?: return
        dispatch(GestureInput.Down(center, 0L), geometry)
        dispatch(GestureInput.Up(center, 1L), geometry)
    }

    private fun cellCenter(day: LocalDate, geometry: MonthGeometry): Offset2? {
        for ((row, week) in geometry.grid.weeks.withIndex()) {
            val column = week.days.indexOf(day)
            if (column < 0) continue
            return Offset2(
                geometry.weekNumberWidth + (column + 0.5f) * geometry.cellWidth,
                geometry.headerHeight + (row + 0.5f) * geometry.rowHeight,
            )
        }
        return null
    }
}

/**
 * The adapter of the day view (AP-20, AN-19): the only gesture is the swipe to the neighbouring day (GE-10); taps and
 * vertical scrolling stay with the list. The model applies the paging, this class the haptics-free swipe offset.
 */
@Stable
class DayGestureController(
    private val model: CalendarModel,
    private val densityPx: () -> Float,
) {
    private val offset = SwipeOffset()

    /** The sideways shift of the pager while a swipe runs. */
    val swipeOffset: Float get() = offset.value

    /** Gives one input to the machine; true when the pointer event is claimed (the swipe). */
    fun dispatch(input: GestureInput): Boolean {
        val result = model.onDayInput(input, densityPx())
        for (effect in result.effects) applyExternal(effect)
        return result.consume
    }

    /** Applies an effect of a call without a pointer event: the swipe offset goes back to zero (m6). */
    fun applyExternal(effect: GestureEffect) {
        if (effect is GestureEffect.SwipeProgress) offset.follow(effect.dx)
    }
}

/**
 * Translates the pointer events of one finger into gesture inputs (9.7) and consumes the ones the machine claims; for the
 * month and the day view, which have no pinch, no auto-scroll and no second finger. Like the week adapter it reads in the
 * [PointerEventPass.Initial] pass, before the children, so a swipe or a long press can claim the touch while a vertical
 * move stays unconsumed for the list below. A [longPressMs] above 0 arms the timer of the long press (the machine gets
 * `LongPressTimeout` after that time without an event); 0 means no timer (the day view). A cancelled touch sends `Cancel`.
 * Times are the `uptimeMillis` of the pointer events; the long press timer counts on that clock as well ([longPressWait]), never
 * on a second one. [dispatch] returns whether the event is claimed.
 */
internal fun Modifier.touchGestures(
    key: Any,
    longPressMs: Long,
    enabled: () -> Boolean = { true },
    dispatch: (GestureInput) -> Boolean,
): Modifier =
    pointerInput(key, longPressMs) {
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // The view of another adapter is shown: this touch is not ours, nothing is given to the machine or consumed.
            if (!enabled()) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.none { it.pressed }) break
                }
                return@awaitEachGesture
            }
            val primary = first.id
            val downTime = first.uptimeMillis
            var finished = false
            var timerArmed = longPressMs > 0L
            var lastEventTime = downTime
            try {
                dispatch(GestureInput.Down(first.position.toOffset2(), downTime))
                while (true) {
                    val event = if (timerArmed) {
                        withTimeoutOrNull(longPressWait(downTime, longPressMs, lastEventTime)) { awaitPointerEvent(PointerEventPass.Initial) }
                    } else {
                        awaitPointerEvent(PointerEventPass.Initial)
                    }
                    if (event == null) {
                        timerArmed = false
                        dispatch(GestureInput.LongPressTimeout(downTime + longPressMs))
                        continue
                    }
                    lastEventTime = maxOf(lastEventTime, event.changes.maxOfOrNull { it.uptimeMillis } ?: lastEventTime)
                    val main = event.changes.firstOrNull { it.id == primary }
                    if (main == null) {
                        if (event.changes.none { it.pressed }) break
                        continue
                    }
                    when {
                        main.changedToUpIgnoreConsumed() -> {
                            if (dispatch(GestureInput.Up(main.position.toOffset2(), main.uptimeMillis))) main.consume()
                            finished = true
                            break
                        }
                        main.positionChangedIgnoreConsumed() -> {
                            if (dispatch(GestureInput.Move(main.position.toOffset2(), main.uptimeMillis))) main.consume()
                        }
                    }
                }
            } finally {
                if (!finished) dispatch(GestureInput.Cancel)
            }
        }
    }

/**
 * How long the adapter still waits for the next pointer event before the long press timer fires: the rest of [longPressMs]
 * after [downTime], measured up to [lastEventTime], the time of the newest event. Everything is on the clock of the pointer
 * events, not on `SystemClock`: on a device both are the same, but injected events (UI tests) carry their own clock, and a
 * mix of both fired the timer at once, so every tap became a long press. At least 1 ms.
 */
internal fun longPressWait(downTime: Long, longPressMs: Long, lastEventTime: Long): Long =
    (downTime + longPressMs - lastEventTime).coerceAtLeast(1L)

private fun Offset.toOffset2() = Offset2(x, y)
