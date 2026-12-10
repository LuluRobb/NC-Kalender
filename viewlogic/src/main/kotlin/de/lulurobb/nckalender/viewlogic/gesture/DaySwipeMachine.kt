package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.viewlogic.grid.Offset2
import kotlin.math.abs
import kotlin.math.hypot

/** Page decision of a horizontal swipe (GE-10). */
internal object PageSwipe {
    /** 1 = next period (finger moved left), -1 = previous, 0 = stay. A fast flick needs half the distance. */
    fun delta(dx: Float, durationMs: Long, config: GestureConfig): Int {
        val a = abs(dx)
        val fast = durationMs in 0 until config.fastSwipeMs // a negative time difference is no flick
        val go = a > config.swipeThresholdPx || (a > config.swipeThresholdPx / 2f && fast)
        return if (!go) 0 else if (dx < 0f) 1 else -1
    }
}

/**
 * The day view has no event gestures (AN-19, DESIGN 5.4): the only thing the machine decides is whether a
 * touch is a horizontal swipe to the neighbouring day (GE-10). Taps and vertical scrolling stay with the list.
 */
class DaySwipeMachine(var config: GestureConfig) {

    private sealed interface Touch {
        data object Idle : Touch
        data class Pressed(val down: Offset2, val downTime: Long) : Touch
        data class Swiping(val down: Offset2, val downTime: Long, val dx: Float) : Touch
        data object Other : Touch
    }

    private var touch: Touch = Touch.Idle

    val phase: TouchPhase
        get() = when (touch) {
            Touch.Idle -> TouchPhase.IDLE
            is Touch.Pressed -> TouchPhase.PRESSED
            is Touch.Swiping -> TouchPhase.SWIPING
            Touch.Other -> TouchPhase.SCROLLING
        }

    fun onInput(input: GestureInput): GestureResult {
        val t = touch
        return when (input) {
            is GestureInput.Down -> {
                touch = Touch.Pressed(input.pos, input.timeMs)
                GestureResult.NONE
            }
            is GestureInput.Move -> when (t) {
                is Touch.Pressed -> {
                    val dx = input.pos.x - t.down.x
                    val dy = input.pos.y - t.down.y
                    if (hypot(dx, dy) <= config.touchSlopPx) {
                        GestureResult.NONE
                    } else if (abs(dx) > abs(dy)) {
                        touch = Touch.Swiping(t.down, t.downTime, dx)
                        GestureResult(listOf(GestureEffect.SwipeProgress(dx)), true)
                    } else {
                        touch = Touch.Other
                        GestureResult.NONE
                    }
                }
                is Touch.Swiping -> {
                    val dx = input.pos.x - t.down.x
                    touch = t.copy(dx = dx)
                    GestureResult(listOf(GestureEffect.SwipeProgress(dx)), true)
                }
                else -> GestureResult.NONE
            }
            is GestureInput.Up -> {
                touch = Touch.Idle
                if (t is Touch.Swiping) finish(input.pos.x - t.down.x, input.timeMs - t.downTime) else GestureResult.NONE
            }
            GestureInput.Cancel -> {
                touch = Touch.Idle
                if (t is Touch.Swiping) GestureResult(listOf(GestureEffect.SwipeProgress(0f)), true) else GestureResult.NONE
            }
            else -> GestureResult.NONE
        }
    }

    private fun finish(dx: Float, durationMs: Long): GestureResult {
        val delta = PageSwipe.delta(dx, durationMs, config)
        val effects = ArrayList<GestureEffect>()
        effects += GestureEffect.SwipeProgress(0f)
        if (delta != 0) effects += GestureEffect.Page(delta)
        return GestureResult(effects, true)
    }
}
