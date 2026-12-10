package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MutableClock
import de.lulurobb.nckalender.state.TEST_NOW
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.viewlogic.gesture.GestureInput
import de.lulurobb.nckalender.viewlogic.gesture.HapticKind
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The adapters of the month and the day view: how effects of the machines become screen actions (AP-20). */
@OptIn(ExperimentalCoroutinesApi::class)
class PageGestureControllerTest {

    private val december = YearMonth.of(2026, 12)

    private class Rig(val model: CalendarModel) {
        val haptics = mutableListOf<HapticKind>()
        val forms = mutableListOf<Triple<LocalDateTime, LocalDateTime, Boolean>>()
        val month = MonthGestureController(model, { 1f }, { haptics += it }, { s, e, a -> forms += Triple(s, e, a) })
        val day = DayGestureController(model, { 1f })

        fun geometry() = MonthGeometry(model.state.value.page!!.month!!.grid, 700f, 528f, 28f, 0f)
        fun send(input: GestureInput) = month.dispatch(input, geometry())
    }

    private fun withRig(mode: CalendarMode, block: suspend TestScope.(Rig) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val time = TimeSource(MutableClock(TEST_NOW)) { ZoneOffset.UTC }
        val platform = FakeAppPlatform(time)
        val model = CalendarModel(platform, backgroundScope, time, initialMode = mode, computeDispatcher = UnconfinedTestDispatcher(testScheduler))
        block(Rig(model))
    }

    private val wed = Offset2(250f, 178f)

    @Test
    fun `the month swipe offset follows the finger at 40 percent and returns to zero`() = withRig(CalendarMode.Month(december, null)) { rig ->
        rig.send(GestureInput.Down(Offset2(500f, 300f), 0))
        assertTrue(rig.send(GestureInput.Move(Offset2(400f, 300f), 100)))
        assertEquals(-40f, rig.month.swipeOffset)
        rig.send(GestureInput.Move(Offset2(350f, 300f), 150))
        assertEquals(-60f, rig.month.swipeOffset)
        rig.send(GestureInput.Up(Offset2(350f, 300f), 200))
        assertEquals(0f, rig.month.swipeOffset)
    }

    @Test
    fun `a long press and each new day give haptics and the release opens the form`() = withRig(CalendarMode.Month(december, null)) { rig ->
        rig.send(GestureInput.Down(wed, 0))
        rig.send(GestureInput.LongPressTimeout(400))
        assertEquals(listOf(HapticKind.LONG_PRESS), rig.haptics)
        assertTrue(rig.send(GestureInput.Move(Offset2(350f, 178f), 500)))
        assertEquals(HapticKind.DAY_CHANGE, rig.haptics.last())
        assertTrue(rig.send(GestureInput.Up(Offset2(350f, 178f), 600)))
        assertEquals(listOf(Triple(LocalDateTime.of(2026, 12, 9, 0, 0), LocalDateTime.of(2026, 12, 10, 0, 0), true)), rig.forms)
    }

    @Test
    fun `a tap is claimed and a vertical move is not`() = withRig(CalendarMode.Month(december, null)) { rig ->
        rig.send(GestureInput.Down(wed, 0))
        assertFalse(rig.send(GestureInput.Move(Offset2(wed.x, wed.y + 30f), 40)))
        rig.send(GestureInput.Up(Offset2(wed.x, wed.y + 30f), 80))
        rig.send(GestureInput.Down(wed, 1000))
        assertTrue(rig.send(GestureInput.Up(wed, 1050)))
    }

    @Test
    fun `a screen reader activation acts like a tap on the cell`() = withRig(CalendarMode.Month(december, null)) { rig ->
        rig.month.activate(LocalDate.of(2026, 12, 9), rig.geometry())
        assertEquals(LocalDate.of(2026, 12, 9), (rig.model.state.value.mode as CalendarMode.Month).selected)
        // The selected day is empty here: the second activation asks for the form with the plus button time.
        rig.month.activate(LocalDate.of(2026, 12, 9), rig.geometry())
        assertEquals(listOf(Triple(LocalDateTime.of(2026, 12, 9, 11, 0), LocalDateTime.of(2026, 12, 9, 12, 0), false)), rig.forms)
    }

    @Test
    fun `an activation of a day outside the grid does nothing`() = withRig(CalendarMode.Month(december, null)) { rig ->
        rig.month.activate(LocalDate.of(2030, 1, 1), rig.geometry())
        assertEquals(CalendarMode.Month(december, null), rig.model.state.value.mode)
    }

    @Test
    fun `the day swipe offset follows the finger and a swipe changes the day`() = withRig(CalendarMode.Day(LocalDate.of(2026, 12, 9))) { rig ->
        rig.day.dispatch(GestureInput.Down(Offset2(500f, 300f), 0))
        assertTrue(rig.day.dispatch(GestureInput.Move(Offset2(300f, 300f), 100)))
        assertEquals(-80f, rig.day.swipeOffset)
        assertTrue(rig.day.dispatch(GestureInput.Up(Offset2(300f, 300f), 150)))
        assertEquals(0f, rig.day.swipeOffset)
        assertEquals(CalendarMode.Day(LocalDate.of(2026, 12, 10)), rig.model.state.value.mode)
    }

    @Test
    fun `in the day view a tap and a vertical move are left to the list`() = withRig(CalendarMode.Day(LocalDate.of(2026, 12, 9))) { rig ->
        rig.day.dispatch(GestureInput.Down(Offset2(300f, 300f), 0))
        assertFalse(rig.day.dispatch(GestureInput.Move(Offset2(300f, 360f), 50)))
        assertFalse(rig.day.dispatch(GestureInput.Up(Offset2(300f, 360f), 100)))
        rig.day.dispatch(GestureInput.Down(Offset2(300f, 300f), 1000))
        assertFalse(rig.day.dispatch(GestureInput.Up(Offset2(300f, 300f), 1050)))
        assertEquals(0f, rig.day.swipeOffset)
    }
}
