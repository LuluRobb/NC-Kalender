package de.lulurobb.nckalender.ui.calendar.week

import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.ui.calendar.GestureEnv
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.FREE
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.WED
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.block
import de.lulurobb.nckalender.viewlogic.gesture.GestureEffect
import de.lulurobb.nckalender.viewlogic.gesture.GestureInput
import de.lulurobb.nckalender.viewlogic.gesture.HapticKind
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The adapter core: how effects of the machine become screen actions (haptics, swipe offset, zoom, scroll, navigation). */
@OptIn(ExperimentalCoroutinesApi::class)
class WeekGestureControllerTest {

    private class Rig(val env: GestureEnv, val axis: TimeAxisState) {
        val haptics = mutableListOf<HapticKind>()
        val details = mutableListOf<OccurrenceRef>()
        val forms = mutableListOf<Triple<LocalDateTime, LocalDateTime, Boolean>>()
        val controller = WeekGestureController(
            model = env.model,
            axis = axis,
            densityPx = { 1f },
            haptic = { haptics += it },
            onOpenDetail = { details += it },
            onOpenNewForm = { start, end, allDay -> forms += Triple(start, end, allDay) },
        )

        fun send(input: GestureInput): Boolean = controller.dispatch(input, env.geometry())
    }

    private fun withRig(block: suspend TestScope.(Rig) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val env = GestureEnv(this, listOf(block(1, 9)), backgroundScope)
        block(Rig(env, TimeAxisState(60f, 600)))
    }

    @Test
    fun `a long press gives the long press haptic and each snap step a tick`() = withRig { rig ->
        rig.send(GestureInput.Down(WED, 0))
        rig.send(GestureInput.LongPressTimeout(400))
        assertEquals(listOf(HapticKind.LONG_PRESS), rig.haptics)
        assertTrue(rig.send(GestureInput.Move(Offset2(WED.x, WED.y + 15f), 500)))
        assertEquals(HapticKind.TICK, rig.haptics.last())
        rig.send(GestureInput.Move(Offset2(WED.x + 70f, WED.y + 15f), 600))
        assertEquals(HapticKind.DAY_CHANGE, rig.haptics.last())
    }

    @Test
    fun `the swipe offset follows the finger at 40 percent and returns to zero`() = withRig { rig ->
        rig.send(GestureInput.Down(FREE, 0))
        assertTrue(rig.send(GestureInput.Move(Offset2(FREE.x - 100f, FREE.y), 100)))
        assertEquals(-40f, rig.controller.swipeOffset)
        rig.send(GestureInput.Move(Offset2(FREE.x - 150f, FREE.y), 150))
        assertEquals(-60f, rig.controller.swipeOffset)
        rig.send(GestureInput.Up(Offset2(FREE.x - 150f, FREE.y), 200))
        assertEquals(0f, rig.controller.swipeOffset)
    }

    @Test
    fun `a vertical move is not claimed so the scroll container keeps it`() = withRig { rig ->
        rig.send(GestureInput.Down(FREE, 0))
        assertFalse(rig.send(GestureInput.Move(Offset2(FREE.x, FREE.y + 40f), 50)))
        assertFalse(rig.send(GestureInput.Move(Offset2(FREE.x, FREE.y + 80f), 100)))
        assertFalse(rig.send(GestureInput.Up(Offset2(FREE.x, FREE.y + 80f), 150)))
    }

    @Test
    fun `a tap on an event opens its detail`() = withRig { rig ->
        rig.send(GestureInput.Down(WED, 0))
        assertTrue(rig.send(GestureInput.Up(WED, 60)))
        assertEquals(listOf(block(1, 9).ref), rig.details)
    }

    @Test
    fun `two taps on free time open the form for a new event`() = withRig { rig ->
        rig.send(GestureInput.Down(FREE, 0))
        rig.send(GestureInput.Up(FREE, 50))
        rig.send(GestureInput.Down(FREE, 150))
        assertTrue(rig.send(GestureInput.Up(FREE, 200)))
        val (start, end, allDay) = rig.forms.single()
        assertEquals(LocalDateTime.of(2026, 12, 8, 12, 0), start)
        assertEquals(LocalDateTime.of(2026, 12, 8, 13, 0), end)
        assertFalse(allDay)
    }

    @Test
    fun `a pinch sets hour height and scroll together and the end stores the height`() = withRig { rig ->
        val a = Offset2(150f, 300f)
        val b = Offset2(150f, 400f)
        rig.send(GestureInput.Down(a, 0))
        assertTrue(rig.send(GestureInput.ExtraPointerDown(a, b, 10)))
        assertTrue(rig.send(GestureInput.PinchMove(Offset2(150f, 250f), Offset2(150f, 450f))))
        assertEquals(120f, rig.axis.hourHeightDp)
        assertTrue(rig.axis.hasExplicitScroll)
        // While pinching only the axis moves: the model and the settings are not touched per frame.
        assertEquals(60f, rig.env.model.state.value.hourHeightDp)
        assertEquals(60, rig.env.platform.settings.value.hourHeightDp)
        rig.send(GestureInput.PinchEnd)
        rig.controller.pinchFinished()
        assertEquals(120f, rig.env.model.state.value.hourHeightDp)
        assertEquals(120, rig.env.platform.settings.value.hourHeightDp)
    }

    @Test
    fun `auto-scroll moves the axis by speed times time and tells the machine`() = withRig { rig ->
        rig.axis.scrollTo(400f)
        rig.send(GestureInput.Down(WED, 0))
        rig.send(GestureInput.LongPressTimeout(400))
        // Drag to the bottom edge of the time axis (viewport ends at y = 656).
        rig.send(GestureInput.Move(Offset2(WED.x, 650f), 500))
        assertTrue(rig.controller.autoScrollSpeed > 0f)
        val before = rig.axis.resolveScroll(60f, 600f, 160f)
        rig.controller.autoScrollFrame(100, 600) { rig.env.geometry() }
        // The test geometry has its own fixed scroll, so only the axis state is checked here.
        assertTrue(rig.axis.resolveScroll(60f, 600f, 160f) > before)
        rig.send(GestureInput.Move(Offset2(WED.x, 400f), 700))
        assertEquals(0f, rig.controller.autoScrollSpeed)
    }

    @Test
    fun `a cancel while swiping settles the page back`() = withRig { rig ->
        rig.send(GestureInput.Down(FREE, 0))
        rig.send(GestureInput.Move(Offset2(FREE.x - 100f, FREE.y), 100))
        rig.send(GestureInput.Cancel)
        assertEquals(0f, rig.controller.swipeOffset)
    }

    @Test
    fun `a tap on the draft opens the form with its range and the draft is gone (E3)`() = withRig { rig ->
        // A long press on free time (Tuesday 8 December, 12:00) makes a draft of one hour; the finger lifts, the draft stays.
        rig.send(GestureInput.Down(FREE, 0))
        rig.send(GestureInput.LongPressTimeout(400))
        rig.send(GestureInput.Up(FREE, 450))
        assertTrue(rig.env.model.selection.value != null)
        // A tap in the middle of the draft (12:00 to 13:00 is y = 376 to 436) asks the app for the form.
        val middle = Offset2(FREE.x, 406f)
        rig.send(GestureInput.Down(middle, 1000))
        assertTrue(rig.send(GestureInput.Up(middle, 1040)))
        assertEquals(
            listOf(Triple(LocalDateTime.of(2026, 12, 8, 12, 0), LocalDateTime.of(2026, 12, 8, 13, 0), false)),
            rig.forms,
        )
        assertEquals(null, rig.env.model.selection.value)
    }

    @Test
    fun `a frame after a long pause scrolls by at most 50 ms of the speed (A3)`() = withRig { rig ->
        rig.send(GestureInput.Down(WED, 0))
        rig.send(GestureInput.LongPressTimeout(400))
        val g = rig.env.geometry()
        rig.send(GestureInput.Move(Offset2(WED.x, g.gridTop + g.viewportHeight - 5f), 500))
        val speed = rig.controller.autoScrollSpeed
        assertTrue(speed > 0f)
        val before = rig.axis.explicitScroll
        // Three seconds after the last frame (the app was in the background): the step is 50 ms, not 3 s.
        rig.controller.autoScrollFrame(3_000, 3_500) { rig.env.geometry() }
        val after = rig.axis.explicitScroll!!
        assertTrue(after - (before ?: g.scrollY) <= speed * 0.05f + 0.01f, "jumped by ${after - (before ?: g.scrollY)}")
    }

    @Test
    fun `effects of a call without a pointer event are applied, the auto-scroll can be stopped (A3)`() = withRig { rig ->
        rig.controller.applyExternal(GestureEffect.AutoScroll(120f))
        assertEquals(120f, rig.controller.autoScrollSpeed)
        rig.controller.applyExternal(GestureEffect.AutoScroll(0f))
        assertEquals(0f, rig.controller.autoScrollSpeed)
        rig.controller.applyExternal(GestureEffect.AutoScroll(80f))
        rig.controller.stopAutoScroll()
        assertEquals(0f, rig.controller.autoScrollSpeed)
    }

    @Test
    fun `a running fling of the time axis is known to the adapter (A1)`() = withRig { rig ->
        assertFalse(rig.controller.isFlinging)
        val flinging = object : androidx.compose.foundation.gestures.ScrollableState {
            override val isScrollInProgress: Boolean = true
            override val canScrollForward: Boolean = true
            override val canScrollBackward: Boolean = true
            override fun dispatchRawDelta(delta: Float): Float = delta
            override suspend fun scroll(
                scrollPriority: androidx.compose.foundation.MutatePriority,
                block: suspend androidx.compose.foundation.gestures.ScrollScope.() -> Unit,
            ) = Unit
        }
        rig.axis.scrollable = flinging
        assertTrue(rig.controller.isFlinging)
        rig.axis.scrollable = null
        assertFalse(rig.controller.isFlinging)
    }
}
