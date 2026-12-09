package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.date
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import de.lulurobb.nckalender.viewlogic.period.MonthGrid
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** December 2026, Monday start, five rows of 100 px, a KW column of 28 px, weekday row 28 px, width 400. */
class MonthGestureMachineTest {

    private val grid = MonthGrid.of(YearMonth.of(2026, 12), WeekStart.MONDAY)
    private val geometry = MonthGeometry(grid, 400f, 528f, 28f, 28f)
    private val machine = MonthGestureMachine(GestureConfig.fromDensity(1f))
    private var selected: LocalDate? = null
    private var withEvents: Set<LocalDate> = emptySet()

    private fun context() = MonthGestureContext(geometry, selected, withEvents)

    /** Centre of the cell of [day]. */
    private fun at(day: LocalDate): Offset2 {
        for ((r, week) in grid.weeks.withIndex()) {
            val c = week.days.indexOf(day)
            if (c >= 0) return Offset2(28f + (c + 0.5f) * geometry.cellWidth, 28f + (r + 0.5f) * geometry.rowHeight)
        }
        error("day not in grid")
    }

    private fun send(input: GestureInput) = machine.onInput(input, context())
    private fun down(p: Offset2, t: Long) = send(GestureInput.Down(p, t))
    private fun move(p: Offset2, t: Long) = send(GestureInput.Move(p, t))
    private fun up(p: Offset2, t: Long) = send(GestureInput.Up(p, t))
    private fun tap(p: Offset2, t: Long = 0): GestureResult {
        down(p, t)
        return up(p, t + 50)
    }

    private val wed = date(2026, 12, 9)
    private val thu = date(2026, 12, 10)
    private val fri = date(2026, 12, 11)

    @Test
    fun `geometry finds the day under a point and nothing in the header or the KW column`() {
        assertEquals(date(2026, 11, 30), geometry.dayAt(Offset2(38f, 38f)))
        assertEquals(wed, geometry.dayAt(at(wed)))
        assertEquals(date(2027, 1, 3), geometry.dayAt(Offset2(399f, 527f)))
        assertNull(geometry.dayAt(Offset2(100f, 10f)))
        assertNull(geometry.dayAt(Offset2(10f, 100f)))
        assertNull(geometry.dayAt(Offset2(100f, 600f)))
        assertEquals(date(2026, 11, 30), geometry.dayAtClamped(Offset2(-50f, -50f)))
        assertEquals(date(2027, 1, 3), geometry.dayAtClamped(Offset2(900f, 900f)))
    }

    @Test
    fun `GE-05 a tap on an unselected day only selects it`() {
        val result = tap(at(wed))
        assertEquals(listOf<GestureEffect>(GestureEffect.SelectDay(wed)), result.effects)
        assertTrue(result.consume)
    }

    @Test
    fun `GE-06 a tap on the selected day opens the day view when it has events`() {
        selected = wed
        withEvents = setOf(wed)
        assertEquals(listOf<GestureEffect>(GestureEffect.OpenDay(wed)), tap(at(wed)).effects)
    }

    @Test
    fun `GE-06 a tap on the selected empty day opens the form for that day`() {
        selected = wed
        assertEquals(listOf<GestureEffect>(GestureEffect.OpenNewFormForDay(wed)), tap(at(wed)).effects)
    }

    @Test
    fun `GE-05 a tap on the weekday row or the KW column does nothing`() {
        assertEquals(GestureResult.NONE, tap(Offset2(100f, 10f)))
        assertEquals(GestureResult.NONE, tap(Offset2(10f, 150f), 1000))
    }

    @Test
    fun `GE-07 a long press starts a range, dragging over days extends it and the release opens an all-day form`() {
        down(at(wed), 0)
        val start = send(GestureInput.LongPressTimeout(400))
        assertEquals(
            listOf(GestureEffect.Haptic(HapticKind.LONG_PRESS), GestureEffect.ShowDayRange(wed, wed)),
            start.effects,
        )
        assertEquals(TouchPhase.DRAGGING, machine.phase)
        val move = move(at(fri), 450)
        assertEquals(listOf(GestureEffect.Haptic(HapticKind.DAY_CHANGE), GestureEffect.ShowDayRange(wed, fri)), move.effects)
        assertTrue(move.consume)
        assertEquals(wed to fri, machine.range)
        val up = up(at(fri), 500)
        assertEquals(
            listOf(
                GestureEffect.ShowDayRange(null, null),
                GestureEffect.OpenNewForm(LocalDateTime.of(2026, 12, 9, 0, 0), LocalDateTime.of(2026, 12, 11, 0, 0), allDay = true),
            ),
            up.effects,
        )
        assertEquals(TouchPhase.IDLE, machine.phase)
    }

    @Test
    fun `GE-07 dragging backwards gives the same range`() {
        down(at(fri), 0)
        send(GestureInput.LongPressTimeout(400))
        move(at(wed), 450)
        assertEquals(wed to fri, machine.range)
        val up = up(at(wed), 500)
        assertEquals(LocalDateTime.of(2026, 12, 9, 0, 0), (up.effects.last() as GestureEffect.OpenNewForm).start)
    }

    @Test
    fun `GE-07 a long press on one day opens the form for that day with the plus button times`() {
        down(at(thu), 0)
        send(GestureInput.LongPressTimeout(400))
        val up = up(at(thu), 500)
        assertEquals(listOf(GestureEffect.ShowDayRange(null, null), GestureEffect.OpenNewFormForDay(thu)), up.effects)
    }

    @Test
    fun `GE-07 dragging out of the grid keeps the edge day`() {
        down(at(wed), 0)
        send(GestureInput.LongPressTimeout(400))
        move(Offset2(900f, 900f), 450)
        assertEquals(wed to date(2027, 1, 3), machine.range)
    }

    @Test
    fun `GE-07 a long press on the KW column or the weekday row does nothing`() {
        down(Offset2(10f, 150f), 0)
        assertEquals(GestureResult.NONE, send(GestureInput.LongPressTimeout(400)))
        assertEquals(TouchPhase.IGNORED, machine.phase)
        assertEquals(GestureResult.NONE, up(Offset2(10f, 150f), 500))
    }

    @Test
    fun `GE-07 a cancel or an end request drops the range without a form`() {
        down(at(wed), 0)
        send(GestureInput.LongPressTimeout(400))
        move(at(fri), 450)
        val cancel = send(GestureInput.Cancel)
        assertEquals(listOf<GestureEffect>(GestureEffect.ShowDayRange(null, null)), cancel.effects)
        assertEquals(TouchPhase.IDLE, machine.phase)
        down(at(wed), 1000)
        send(GestureInput.LongPressTimeout(1400))
        assertEquals(listOf<GestureEffect>(GestureEffect.ShowDayRange(null, null)), send(GestureInput.EndSelection(EndReason.BACK)).effects)
    }

    @Test
    fun `GE-07 a late timer is not needed, a held finger that moves counts as long press`() {
        down(at(wed), 0)
        val result = move(Offset2(at(wed).x + 1f, at(wed).y), 500)
        assertEquals(GestureEffect.Haptic(HapticKind.LONG_PRESS), result.effects.first())
        assertEquals(TouchPhase.DRAGGING, machine.phase)
    }

    @Test
    fun `GE-10 a horizontal swipe pages the month`() {
        down(at(wed), 0)
        val start = move(Offset2(at(wed).x - 100f, at(wed).y), 50)
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(-100f)), start.effects)
        assertTrue(start.consume)
        val end = up(Offset2(at(wed).x - 100f, at(wed).y), 100)
        assertEquals(listOf(GestureEffect.SwipeProgress(0f), GestureEffect.Page(1)), end.effects)
        down(at(wed), 1000)
        move(Offset2(at(wed).x + 100f, at(wed).y), 1050)
        assertEquals(GestureEffect.Page(-1), up(Offset2(at(wed).x + 100f, at(wed).y), 1100).effects.last())
    }

    @Test
    fun `GE-10 a vertical move in the month ends the touch without any effect`() {
        down(at(wed), 0)
        assertEquals(GestureResult.NONE, move(Offset2(at(wed).x, at(wed).y + 60f), 50))
        assertEquals(TouchPhase.IGNORED, machine.phase)
        assertEquals(GestureResult.NONE, up(Offset2(at(wed).x, at(wed).y + 60f), 100))
        assertEquals(GestureResult.NONE, send(GestureInput.LongPressTimeout(400)))
    }

    @Test
    fun `GE-10 a cancelled swipe settles the page`() {
        down(at(wed), 0)
        move(Offset2(at(wed).x - 100f, at(wed).y), 50)
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(0f)), send(GestureInput.Cancel).effects)
    }

    @Test
    fun `7 a Down while a range is still active clears the highlight and starts a new touch`() {
        down(at(wed), 0)
        send(GestureInput.LongPressTimeout(400))
        move(at(fri), 450)
        val again = down(at(thu), 1000)
        assertEquals(listOf<GestureEffect>(GestureEffect.ShowDayRange(null, null)), again.effects)
        assertEquals(TouchPhase.PRESSED, machine.phase)
        assertNull(machine.range)
    }

    @Test
    fun `7 a Down while a swipe is still active settles the page`() {
        down(at(wed), 0)
        move(Offset2(at(wed).x - 100f, at(wed).y), 50)
        val again = down(at(thu), 100)
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(0f)), again.effects)
        assertEquals(TouchPhase.PRESSED, machine.phase)
    }

    @Test
    fun `7 the day change haptic comes each time the range reaches another day and not for the same day`() {
        down(at(wed), 0)
        send(GestureInput.LongPressTimeout(400))
        val same = move(Offset2(at(wed).x + 2f, at(wed).y), 420)
        assertEquals(emptyList(), same.effects)
        assertEquals(GestureEffect.Haptic(HapticKind.DAY_CHANGE), move(at(thu), 450).effects.first())
        assertEquals(GestureEffect.Haptic(HapticKind.DAY_CHANGE), move(at(wed), 480).effects.first())
    }

    @Test
    fun `6 a stale long press timeout does not start a range early`() {
        down(at(wed), 1000)
        assertEquals(GestureResult.NONE, send(GestureInput.LongPressTimeout(1100)))
        assertEquals(TouchPhase.PRESSED, machine.phase)
        assertEquals(2, send(GestureInput.LongPressTimeout(1400)).effects.size)
    }

    @Test
    fun `8 the Up position counts like a last move`() {
        down(at(wed), 0)
        send(GestureInput.LongPressTimeout(400))
        val up = up(at(fri), 500)
        assertEquals(LocalDateTime.of(2026, 12, 11, 0, 0), (up.effects.last() as GestureEffect.OpenNewForm).end)
        // a flick that arrives as Down and Up only
        down(at(wed), 1000)
        val flick = up(Offset2(at(wed).x - 100f, at(wed).y), 1050)
        assertEquals(listOf(GestureEffect.SwipeProgress(-100f), GestureEffect.SwipeProgress(0f), GestureEffect.Page(1)), flick.effects)
    }

    @Test
    fun `10 an Up without a Down does nothing`() {
        assertEquals(GestureResult.NONE, up(at(wed), 100))
        assertEquals(GestureResult.NONE, move(at(thu), 150))
    }

    @Test
    fun `AN-08 the month has no pinch`() {
        down(at(wed), 0)
        assertEquals(GestureResult.NONE, send(GestureInput.ExtraPointerDown(at(wed), at(thu), 10)))
        assertEquals(TouchPhase.PRESSED, machine.phase)
        assertFalse(machine.range != null)
    }
}

/** The day view has only the horizontal swipe to the neighbouring day (GE-10, AN-19). */
class DaySwipeMachineTest {

    private val machine = DaySwipeMachine(GestureConfig.fromDensity(1f))
    private val p = Offset2(200f, 300f)

    @Test
    fun `GE-10 a swipe to the left shows the next day and to the right the previous day`() {
        machine.onInput(GestureInput.Down(p, 0))
        val move = machine.onInput(GestureInput.Move(Offset2(100f, 300f), 50))
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(-100f)), move.effects)
        assertTrue(move.consume)
        assertEquals(TouchPhase.SWIPING, machine.phase)
        val up = machine.onInput(GestureInput.Up(Offset2(100f, 300f), 100))
        assertEquals(listOf(GestureEffect.SwipeProgress(0f), GestureEffect.Page(1)), up.effects)

        machine.onInput(GestureInput.Down(p, 1000))
        machine.onInput(GestureInput.Move(Offset2(320f, 300f), 1050))
        assertEquals(GestureEffect.Page(-1), machine.onInput(GestureInput.Up(Offset2(320f, 300f), 1100)).effects.last())
    }

    @Test
    fun `GE-10 a short slow swipe settles back`() {
        machine.onInput(GestureInput.Down(p, 0))
        machine.onInput(GestureInput.Move(Offset2(150f, 300f), 300))
        val up = machine.onInput(GestureInput.Up(Offset2(150f, 300f), 600))
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(0f)), up.effects)
    }

    @Test
    fun `AN-19 vertical scrolling and taps stay with the list, the machine claims nothing`() {
        machine.onInput(GestureInput.Down(p, 0))
        assertEquals(GestureResult.NONE, machine.onInput(GestureInput.Move(Offset2(200f, 400f), 50)))
        assertEquals(GestureResult.NONE, machine.onInput(GestureInput.Up(Offset2(200f, 400f), 100)))
        machine.onInput(GestureInput.Down(p, 1000))
        assertEquals(GestureResult.NONE, machine.onInput(GestureInput.Up(p, 1050)))
        // a long press does nothing in the day view
        machine.onInput(GestureInput.Down(p, 2000))
        assertEquals(GestureResult.NONE, machine.onInput(GestureInput.LongPressTimeout(2400)))
        assertEquals(GestureResult.NONE, machine.onInput(GestureInput.ExtraPointerDown(p, p, 2500)))
    }

    @Test
    fun `GE-10 a cancelled swipe settles`() {
        machine.onInput(GestureInput.Down(p, 0))
        machine.onInput(GestureInput.Move(Offset2(60f, 300f), 50))
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(0f)), machine.onInput(GestureInput.Cancel).effects)
        assertEquals(TouchPhase.IDLE, machine.phase)
    }
}
