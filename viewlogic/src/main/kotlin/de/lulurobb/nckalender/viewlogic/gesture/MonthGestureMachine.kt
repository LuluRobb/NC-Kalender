package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.viewlogic.grid.Offset2
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import de.lulurobb.nckalender.viewlogic.period.NewEventDefaults
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.hypot

/**
 * What the month machine needs besides the input: the geometry, the selected day (GE-05) and the days that
 * have events (GE-06). All three change from outside while the machine lives.
 */
data class MonthGestureContext(
    val geometry: MonthGeometry,
    val selected: LocalDate?,
    val daysWithEvents: Set<LocalDate>,
)

/**
 * The state machine of the month view (9.7, GE-05 to GE-07, GE-10). Tapping selects a day; tapping the selected
 * day opens the day view, or the form when the day is empty; a long press on a day starts a range that is dragged
 * over more days and opens the form on release; a horizontal swipe pages. There is no vertical scrolling, no
 * pinch and no selection that outlives a touch, so a vertical move simply ends the touch.
 */
class MonthGestureMachine(var config: GestureConfig) {

    private sealed interface Touch {
        data object Idle : Touch
        data class Pressed(val down: Offset2, val downTime: Long, val day: LocalDate?) : Touch
        data class Swiping(val down: Offset2, val downTime: Long) : Touch
        data object Ignored : Touch
        data class Range(val first: LocalDate, val current: LocalDate) : Touch
    }

    private var touch: Touch = Touch.Idle

    val phase: TouchPhase
        get() = when (touch) {
            Touch.Idle -> TouchPhase.IDLE
            is Touch.Pressed -> TouchPhase.PRESSED
            is Touch.Swiping -> TouchPhase.SWIPING
            Touch.Ignored -> TouchPhase.IGNORED
            is Touch.Range -> TouchPhase.DRAGGING
        }

    /** The days of the range being dragged, or null. */
    val range: Pair<LocalDate, LocalDate>?
        get() = (touch as? Touch.Range)?.let { minOf(it.first, it.current) to maxOf(it.first, it.current) }

    fun onInput(input: GestureInput, context: MonthGestureContext): GestureResult {
        val effects = ArrayList<GestureEffect>()
        var consume = false
        when (input) {
            is GestureInput.Down -> {
                // A Down while a range or swipe is still active (a missed Up or Cancel) ends it cleanly first.
                if (touch !is Touch.Idle) cancel(effects)
                touch = Touch.Pressed(input.pos, input.timeMs, context.geometry.dayAt(input.pos))
            }
            is GestureInput.Move -> {
                implicitLongPress(input.timeMs, effects)
                consume = move(input.pos, context, effects)
            }
            is GestureInput.Frame -> implicitLongPress(input.timeMs, effects)
            is GestureInput.LongPressTimeout ->
                (touch as? Touch.Pressed)?.takeIf { input.timeMs - it.downTime >= config.longPressMs }?.let { longPress(it, effects) }
            is GestureInput.Up -> {
                // The Up position counts like a last move (a flick or a drag that arrives as Down and Up only).
                implicitLongPress(input.timeMs, effects)
                if (touch is Touch.Pressed || touch is Touch.Range) move(input.pos, context, effects)
                consume = up(input, context, effects)
            }
            GestureInput.Cancel -> cancel(effects)
            is GestureInput.EndSelection -> cancel(effects)
            is GestureInput.ExtraPointerDown, is GestureInput.PinchMove, GestureInput.PinchEnd, GestureInput.Resume -> Unit
        }
        return GestureResult(effects, consume)
    }

    private fun implicitLongPress(timeMs: Long, effects: MutableList<GestureEffect>) {
        val t = touch as? Touch.Pressed ?: return
        if (timeMs - t.downTime >= config.longPressMs) longPress(t, effects)
    }

    private fun longPress(p: Touch.Pressed, effects: MutableList<GestureEffect>) {
        val day = p.day
        if (day == null) {
            touch = Touch.Ignored
            return
        }
        touch = Touch.Range(day, day)
        effects += GestureEffect.Haptic(HapticKind.LONG_PRESS)
        effects += GestureEffect.ShowDayRange(day, day)
    }

    /** Returns whether the move is claimed. */
    private fun move(pos: Offset2, context: MonthGestureContext, effects: MutableList<GestureEffect>): Boolean {
        when (val t = touch) {
            is Touch.Pressed -> {
                val dx = pos.x - t.down.x
                val dy = pos.y - t.down.y
                if (hypot(dx, dy) <= config.touchSlopPx) return false
                return if (abs(dx) > abs(dy)) {
                    touch = Touch.Swiping(t.down, t.downTime)
                    effects += GestureEffect.SwipeProgress(dx)
                    true
                } else {
                    touch = Touch.Ignored
                    false
                }
            }
            is Touch.Swiping -> {
                effects += GestureEffect.SwipeProgress(pos.x - t.down.x)
                return true
            }
            is Touch.Range -> {
                val day = context.geometry.dayAtClamped(pos)
                if (day != t.current) {
                    touch = t.copy(current = day)
                    effects += GestureEffect.Haptic(HapticKind.DAY_CHANGE) // GE-14: reaching another day
                    effects += GestureEffect.ShowDayRange(minOf(t.first, day), maxOf(t.first, day))
                }
                return true
            }
            else -> return false
        }
    }

    /** Returns whether the end is claimed. */
    private fun up(input: GestureInput.Up, context: MonthGestureContext, effects: MutableList<GestureEffect>): Boolean {
        val t = touch
        touch = Touch.Idle
        when (t) {
            is Touch.Pressed -> {
                val day = t.day ?: return false
                effects += when {
                    day != context.selected -> GestureEffect.SelectDay(day)
                    day in context.daysWithEvents -> GestureEffect.OpenDay(day)
                    else -> GestureEffect.OpenNewFormForDay(day)
                }
                return true
            }
            is Touch.Swiping -> {
                effects += GestureEffect.SwipeProgress(0f)
                val delta = PageSwipe.delta(input.pos.x - t.down.x, input.timeMs - t.downTime, config)
                if (delta != 0) effects += GestureEffect.Page(delta)
                return true
            }
            is Touch.Range -> {
                effects += GestureEffect.ShowDayRange(null, null)
                val lo = minOf(t.first, t.current)
                val hi = maxOf(t.first, t.current)
                if (lo == hi) {
                    effects += GestureEffect.OpenNewFormForDay(lo)
                } else {
                    val times = NewEventDefaults.allDayRange(lo, hi)
                    effects += GestureEffect.OpenNewForm(times.start, times.end, allDay = true)
                }
                return true
            }
            else -> return false
        }
    }

    private fun cancel(effects: MutableList<GestureEffect>) {
        when (touch) {
            is Touch.Range -> effects += GestureEffect.ShowDayRange(null, null)
            is Touch.Swiping -> effects += GestureEffect.SwipeProgress(0f)
            else -> Unit
        }
        touch = Touch.Idle
    }
}
