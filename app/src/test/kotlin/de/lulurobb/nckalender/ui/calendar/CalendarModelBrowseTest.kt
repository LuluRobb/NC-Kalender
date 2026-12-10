package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MutableClock
import de.lulurobb.nckalender.state.TEST_NOW
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.viewlogic.gesture.GestureEffect
import de.lulurobb.nckalender.viewlogic.gesture.GestureInput
import de.lulurobb.nckalender.viewlogic.gesture.GestureResult
import de.lulurobb.nckalender.viewlogic.gesture.HapticKind
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import de.lulurobb.nckalender.viewlogic.period.MonthGrid
import de.lulurobb.nckalender.viewlogic.period.Period
import de.lulurobb.nckalender.viewlogic.period.TodayAction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The month and the day view in the model (AP-20): the data of a month page, selecting a day, opening the day view, the dragged
 * range, paging in both views, the way back, the switcher from the day view, "Heute" and the plus button target. The gestures
 * run on the real machines of `:viewlogic` with a month page of 700 x 528 px at density 1: header 28, five rows of 100,
 * seven columns of 100 (no week number column). 9 December 2026 (Wednesday, today) is in row 1, column 2: centre (250, 178).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CalendarModelBrowseTest {

    private class Env(val platform: FakeAppPlatform, val model: CalendarModel)

    private val december = YearMonth.of(2026, 12)

    private fun withModel(mode: CalendarMode, events: List<Occurrence> = emptyList(), block: suspend TestScope.(Env) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val time = TimeSource(MutableClock(TEST_NOW)) { ZoneOffset.UTC }
            val platform = FakeAppPlatform(time)
            platform.occurrenceList.value = events
            val model = CalendarModel(platform, backgroundScope, time, initialMode = mode, computeDispatcher = UnconfinedTestDispatcher(testScheduler))
            block(Env(platform, model))
        }

    private fun event(id: Long, day: Int, hour: Int = 10) = Occurrence(
        ref = OccurrenceRef(ObjectId(id), ""),
        calendarId = CalendarId(1),
        title = "Event $id",
        location = null,
        time = EventTime.Timed(
            Instant.parse("2026-12-%02dT%02d:00:00Z".format(day, hour)),
            Instant.parse("2026-12-%02dT%02d:00:00Z".format(day, hour + 1)),
            "UTC",
        ),
        color = 0xFF2D6FD6.toInt(),
        isRecurring = false,
        readOnly = false,
        hasConflict = false,
    )

    private fun geometry(env: Env): MonthGeometry =
        MonthGeometry(env.model.state.value.page!!.month!!.grid, 700f, 528f, 28f, 0f)

    private fun cell(row: Int, column: Int) = Offset2(column * 100f + 50f, 28f + row * 100f + 50f)

    private val wed = cell(1, 2)

    private fun Env.monthSend(input: GestureInput): GestureResult = model.onMonthInput(input, geometry(this), 1f)

    private fun Env.tap(pos: Offset2, t: Long = 0): GestureResult {
        monthSend(GestureInput.Down(pos, t))
        return monthSend(GestureInput.Up(pos, t + 50))
    }

    private fun GestureResult.forms() = effects.filterIsInstance<GestureEffect.OpenNewForm>()

    @Test
    fun `a month page carries the bars and counts of its month and the neighbours are loaded`() =
        withModel(CalendarMode.Month(december, null), listOf(event(1, 9), event(2, 9), event(3, 20))) { env ->
            val data = env.model.state.value.page!!.month!!
            assertEquals(MonthGrid.of(december, env.platform.settings.value.weekStart), data.grid)
            assertEquals(2, data.eventCounts[LocalDate.of(2026, 12, 9)])
            assertEquals(setOf(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 20)), data.daysWithEvents)
            assertEquals(
                setOf(Period.Month(YearMonth.of(2026, 11)), Period.Month(december), Period.Month(YearMonth.of(2027, 1))),
                env.model.state.value.pages.keys,
            )
            assertNull(env.model.state.value.page!!.grid)
        }

    @Test
    fun `the day page carries the occurrences of its day`() = withModel(CalendarMode.Day(LocalDate.of(2026, 12, 9)), listOf(event(1, 9), event(2, 10))) { env ->
        assertEquals(listOf(event(1, 9).ref), env.model.state.value.page!!.occurrences.map { it.ref })
        assertNull(env.model.state.value.page!!.month)
    }

    @Test
    fun `a tap selects a day and nothing else`() = withModel(CalendarMode.Month(december, null), listOf(event(1, 9))) { env ->
        val result = env.tap(wed)
        assertEquals(CalendarMode.Month(december, LocalDate.of(2026, 12, 9)), env.model.state.value.mode)
        assertTrue(result.consume)
        assertTrue(result.effects.none { it is GestureEffect.OpenNewForm })
        env.tap(cell(2, 4), 1000)
        assertEquals(LocalDate.of(2026, 12, 18), (env.model.state.value.mode as CalendarMode.Month).selected)
    }

    @Test
    fun `a tap on a day of the previous month selects it without changing the month`() = withModel(CalendarMode.Month(december, null)) { env ->
        env.tap(cell(0, 0))
        assertEquals(CalendarMode.Month(december, LocalDate.of(2026, 11, 30)), env.model.state.value.mode)
    }

    @Test
    fun `a second tap on the selected day with events opens the day view and stores the month`() =
        withModel(CalendarMode.Month(december, null), listOf(event(1, 9))) { env ->
            env.platform.updateSettings { it.copy(lastView = CalendarView.WEEK) }
            env.tap(wed)
            env.tap(wed, 1000)
            assertEquals(CalendarMode.Day(LocalDate.of(2026, 12, 9)), env.model.state.value.mode)
            assertNull(env.model.state.value.selectedView)
            assertEquals(CalendarView.MONTH, env.platform.settings.value.lastView)
        }

    @Test
    fun `a second tap on the selected day without events asks for a form at the plus button time`() =
        withModel(CalendarMode.Month(december, null), listOf(event(1, 9))) { env ->
            val free = cell(2, 4)
            env.tap(free)
            val result = env.tap(free, 1000)
            // The clock stands at 10:00 UTC on the 9th; on another day the start is the next full hour of the clock: 11:00.
            assertEquals(
                listOf(GestureEffect.OpenNewForm(LocalDateTime.of(2026, 12, 18, 11, 0), LocalDateTime.of(2026, 12, 18, 12, 0), allDay = false)),
                result.forms(),
            )
            assertTrue(env.model.state.value.mode is CalendarMode.Month)
        }

    @Test
    fun `the plus button time follows the default duration`() = withModel(CalendarMode.Month(december, LocalDate.of(2026, 12, 15))) { env ->
        env.platform.updateSettings { it.copy(defaultDurationMinutes = 90) }
        val times = env.model.plusButtonTimes()
        assertEquals(LocalDateTime.of(2026, 12, 15, 11, 0), times.start)
        assertEquals(LocalDateTime.of(2026, 12, 15, 12, 30), times.end)
        assertEquals(false, times.allDay)
    }

    @Test
    fun `a long press and drag over days tints them and opens an all day form on release`() = withModel(CalendarMode.Month(december, null)) { env ->
        val down = env.monthSend(GestureInput.Down(cell(1, 3), 0))
        assertTrue(down.effects.isEmpty())
        val press = env.monthSend(GestureInput.LongPressTimeout(400))
        assertEquals(HapticKind.LONG_PRESS, (press.effects.single() as GestureEffect.Haptic).kind)
        assertEquals(LocalDate.of(2026, 12, 10) to LocalDate.of(2026, 12, 10), env.model.dayRange.value)
        val move = env.monthSend(GestureInput.Move(cell(2, 1), 500))
        assertTrue(move.consume)
        assertEquals(HapticKind.DAY_CHANGE, (move.effects.first() as GestureEffect.Haptic).kind)
        assertEquals(LocalDate.of(2026, 12, 10) to LocalDate.of(2026, 12, 15), env.model.dayRange.value)
        val up = env.monthSend(GestureInput.Up(cell(2, 1), 600))
        assertNull(env.model.dayRange.value)
        assertEquals(
            listOf(GestureEffect.OpenNewForm(LocalDateTime.of(2026, 12, 10, 0, 0), LocalDateTime.of(2026, 12, 15, 0, 0), allDay = true)),
            up.forms(),
        )
    }

    @Test
    fun `a long press on one day opens a timed form for that day`() = withModel(CalendarMode.Month(december, null)) { env ->
        env.monthSend(GestureInput.Down(cell(3, 0), 0))
        env.monthSend(GestureInput.LongPressTimeout(400))
        val up = env.monthSend(GestureInput.Up(cell(3, 0), 500))
        assertEquals(
            listOf(GestureEffect.OpenNewForm(LocalDateTime.of(2026, 12, 21, 11, 0), LocalDateTime.of(2026, 12, 21, 12, 0), allDay = false)),
            up.forms(),
        )
    }

    @Test
    fun `a cancelled drag clears the range`() = withModel(CalendarMode.Month(december, null)) { env ->
        env.monthSend(GestureInput.Down(wed, 0))
        env.monthSend(GestureInput.LongPressTimeout(400))
        assertNotNull(env.model.dayRange.value)
        env.monthSend(GestureInput.Cancel)
        assertNull(env.model.dayRange.value)
    }

    @Test
    fun `a view change while dragging clears the range`() = withModel(CalendarMode.Month(december, null)) { env ->
        env.monthSend(GestureInput.Down(wed, 0))
        env.monthSend(GestureInput.LongPressTimeout(400))
        env.model.selectView(CalendarView.WEEK)
        assertNull(env.model.dayRange.value)
    }

    @Test
    fun `a swipe in the month pages to the next month and drops a selection outside it`() =
        withModel(CalendarMode.Month(december, LocalDate.of(2026, 12, 9))) { env ->
            env.monthSend(GestureInput.Down(Offset2(500f, 300f), 0))
            val move = env.monthSend(GestureInput.Move(Offset2(300f, 300f), 100))
            assertEquals(GestureEffect.SwipeProgress(-200f), move.effects.single())
            val up = env.monthSend(GestureInput.Up(Offset2(300f, 300f), 150))
            assertEquals(GestureEffect.SwipeProgress(0f), up.effects.single())
            assertEquals(CalendarMode.Month(YearMonth.of(2027, 1), null), env.model.state.value.mode)
        }

    @Test
    fun `a swipe to the right pages back to the previous month`() =
        withModel(CalendarMode.Month(december, LocalDate.of(2026, 12, 9))) { env ->
            env.monthSend(GestureInput.Down(Offset2(300f, 300f), 0))
            env.monthSend(GestureInput.Move(Offset2(500f, 300f), 100))
            env.monthSend(GestureInput.Up(Offset2(500f, 300f), 150))
            assertEquals(CalendarMode.Month(YearMonth.of(2026, 11), null), env.model.state.value.mode)
        }

    @Test
    fun `a vertical move in the month is not claimed`() = withModel(CalendarMode.Month(december, null)) { env ->
        env.monthSend(GestureInput.Down(wed, 0))
        assertEquals(false, env.monthSend(GestureInput.Move(Offset2(wed.x, wed.y + 40f), 50)).consume)
        assertEquals(false, env.monthSend(GestureInput.Up(Offset2(wed.x, wed.y + 40f), 100)).consume)
        assertNull((env.model.state.value.mode as CalendarMode.Month).selected)
    }

    @Test
    fun `a tap on the weekday row selects nothing`() = withModel(CalendarMode.Month(december, null)) { env ->
        env.tap(Offset2(250f, 10f))
        assertNull((env.model.state.value.mode as CalendarMode.Month).selected)
    }

    @Test
    fun `selecting a day does nothing outside the month view`() = withModel(CalendarMode.WorkWeek(LocalDate.of(2026, 12, 7))) { env ->
        env.model.selectDay(LocalDate.of(2026, 12, 9))
        assertEquals(CalendarMode.WorkWeek(LocalDate.of(2026, 12, 7)), env.model.state.value.mode)
    }

    @Test
    fun `a swipe in the day view goes to the neighbouring day`() = withModel(CalendarMode.Day(LocalDate.of(2026, 12, 9))) { env ->
        env.model.onDayInput(GestureInput.Down(Offset2(500f, 300f), 0), 1f)
        val move = env.model.onDayInput(GestureInput.Move(Offset2(300f, 300f), 100), 1f)
        assertTrue(move.consume)
        env.model.onDayInput(GestureInput.Up(Offset2(300f, 300f), 150), 1f)
        assertEquals(CalendarMode.Day(LocalDate.of(2026, 12, 10)), env.model.state.value.mode)
        env.model.onDayInput(GestureInput.Down(Offset2(300f, 300f), 1000), 1f)
        env.model.onDayInput(GestureInput.Move(Offset2(500f, 300f), 1100), 1f)
        env.model.onDayInput(GestureInput.Up(Offset2(500f, 300f), 1150), 1f)
        assertEquals(CalendarMode.Day(LocalDate.of(2026, 12, 9)), env.model.state.value.mode)
    }

    @Test
    fun `the day view has no long press and no scrolling claim`() = withModel(CalendarMode.Day(LocalDate.of(2026, 12, 9))) { env ->
        env.model.onDayInput(GestureInput.Down(Offset2(300f, 300f), 0), 1f)
        assertTrue(env.model.onDayInput(GestureInput.LongPressTimeout(400), 1f).effects.isEmpty())
        assertEquals(false, env.model.onDayInput(GestureInput.Move(Offset2(300f, 360f), 450), 1f).consume)
        assertEquals(false, env.model.onDayInput(GestureInput.Up(Offset2(300f, 360f), 500), 1f).consume)
        assertEquals(CalendarMode.Day(LocalDate.of(2026, 12, 9)), env.model.state.value.mode)
    }

    @Test
    fun `back from the day view leads to the month of the shown day with the day selected, also after swiping`() =
        withModel(CalendarMode.Month(december, null)) { env ->
            env.model.openDay(LocalDate.of(2026, 12, 31))
            env.model.page(1)
            assertEquals(CalendarMode.Day(LocalDate.of(2027, 1, 1)), env.model.state.value.mode)
            env.model.leaveDay()
            assertEquals(CalendarMode.Month(YearMonth.of(2027, 1), LocalDate.of(2027, 1, 1)), env.model.state.value.mode)
        }

    @Test
    fun `the switcher leaves the day view for the period of the shown day and stores the view`() =
        withModel(CalendarMode.Day(LocalDate.of(2026, 12, 9))) { env ->
            env.model.selectView(CalendarView.WEEK)
            assertEquals(CalendarMode.Week(LocalDate.of(2026, 12, 7)), env.model.state.value.mode)
            assertEquals(CalendarView.WEEK, env.platform.settings.value.lastView)
            env.model.openDay(LocalDate.of(2026, 12, 9))
            env.model.selectView(CalendarView.MONTH)
            assertEquals(CalendarMode.Month(december, LocalDate.of(2026, 12, 9)), env.model.state.value.mode)
            assertEquals(CalendarView.MONTH, env.platform.settings.value.lastView)
        }

    @Test
    fun `the month from the switcher keeps the selected day in the week and the next start`() =
        withModel(CalendarMode.Month(december, LocalDate.of(2026, 12, 15))) { env ->
            env.model.selectView(CalendarView.WORK_WEEK)
            assertEquals(CalendarMode.WorkWeek(LocalDate.of(2026, 12, 14)), env.model.state.value.mode)
        }

    @Test
    fun `Heute in the day view jumps to today and then asks to scroll to the marker`() =
        withModel(CalendarMode.Day(LocalDate.of(2026, 12, 12))) { env ->
            assertTrue(env.model.state.value.todayState.highlighted)
            assertEquals(TodayAction.GO_TO_TODAY, env.model.onTodayClicked())
            assertEquals(CalendarMode.Day(LocalDate.of(2026, 12, 9)), env.model.state.value.mode)
            assertEquals(TodayAction.SCROLL_TO_NOW, env.model.onTodayClicked())
            assertEquals(CalendarMode.Day(LocalDate.of(2026, 12, 9)), env.model.state.value.mode)
        }

    @Test
    fun `Heute in the month goes to the current month and, when today is shown already, selects today`() =
        withModel(CalendarMode.Month(YearMonth.of(2027, 3), null)) { env ->
            assertEquals(TodayAction.GO_TO_TODAY, env.model.onTodayClicked())
            assertEquals(december, (env.model.state.value.mode as CalendarMode.Month).month)
            assertEquals(false, env.model.state.value.todayState.highlighted)
            assertNull((env.model.state.value.mode as CalendarMode.Month).selected)
            assertEquals(TodayAction.SCROLL_TO_NOW, env.model.onTodayClicked())
            assertEquals(CalendarMode.Month(december, LocalDate.of(2026, 12, 9)), env.model.state.value.mode)
        }

    @Test
    fun `a selected day of a neighbouring month is kept when the user pages into that month`() = withModel(CalendarMode.Month(december, null)) { env ->
        env.tap(cell(0, 0))
        assertEquals(LocalDate.of(2026, 11, 30), (env.model.state.value.mode as CalendarMode.Month).selected)
        env.model.page(-1)
        assertEquals(CalendarMode.Month(YearMonth.of(2026, 11), LocalDate.of(2026, 11, 30)), env.model.state.value.mode)
    }

    @Test
    fun `a view change while swiping tells the adapters to reset the swipe offset`() = withModel(CalendarMode.Month(december, null)) { env ->
        val seen = mutableListOf<GestureEffect>()
        backgroundScope.launch { env.model.gestureEffects.collect { seen += it } }
        env.monthSend(GestureInput.Down(Offset2(500f, 300f), 0))
        env.monthSend(GestureInput.Move(Offset2(400f, 300f), 100))
        env.model.selectView(CalendarView.WEEK)
        runCurrent()
        assertTrue(seen.any { it is GestureEffect.SwipeProgress && it.dx == 0f }, "effects: $seen")
    }

    @Test
    fun `the plus button target per mode`() {
        // Selected day of the month, else today.
        withModel(CalendarMode.Month(december, null)) { env ->
            assertEquals(LocalDateTime.of(2026, 12, 9, 11, 0), env.model.plusButtonTimes().start)
        }
        withModel(CalendarMode.Month(december, LocalDate.of(2026, 12, 24))) { env ->
            assertEquals(LocalDateTime.of(2026, 12, 24, 11, 0), env.model.plusButtonTimes().start)
        }
        // The shown day of the day view.
        withModel(CalendarMode.Day(LocalDate.of(2026, 12, 3))) { env ->
            assertEquals(LocalDateTime.of(2026, 12, 3, 11, 0), env.model.plusButtonTimes().start)
        }
        // Week views: today when visible, else the first visible day.
        withModel(CalendarMode.Week(LocalDate.of(2026, 12, 7))) { env ->
            assertEquals(LocalDateTime.of(2026, 12, 9, 11, 0), env.model.plusButtonTimes().start)
        }
        withModel(CalendarMode.Week(LocalDate.of(2026, 12, 14))) { env ->
            assertEquals(LocalDateTime.of(2026, 12, 14, 11, 0), env.model.plusButtonTimes().start)
        }
    }

    @Test
    fun `the persisted last view after the month is the month and the model starts there`() = runTest(UnconfinedTestDispatcher()) {
        val time = TimeSource(MutableClock(TEST_NOW)) { ZoneOffset.UTC }
        val platform = FakeAppPlatform(time)
        platform.updateSettings { it.copy(lastView = CalendarView.MONTH) }
        val model = CalendarModel(platform, backgroundScope, time, computeDispatcher = UnconfinedTestDispatcher(testScheduler))
        assertEquals(CalendarMode.Month(december, null), model.state.value.mode)
        model.openDay(LocalDate.of(2026, 12, 9))
        assertEquals(CalendarView.MONTH, platform.settings.value.lastView)
        // Starting again after the day view: the month (AN-06).
        val again = CalendarModel(platform, backgroundScope, time, computeDispatcher = UnconfinedTestDispatcher(testScheduler))
        assertTrue(again.state.value.mode is CalendarMode.Month)
    }

    @Test
    fun `hidden calendars leave the month counts`() = withModel(CalendarMode.Month(december, null), listOf(event(1, 9))) { env ->
        assertEquals(1, env.model.state.value.page!!.month!!.eventCounts[LocalDate.of(2026, 12, 9)])
        env.platform.calendars.value = listOf(hiddenCalendar())
        assertNull(env.model.state.value.page!!.month!!.eventCounts[LocalDate.of(2026, 12, 9)])
    }

    private fun hiddenCalendar() = GestureEnv.writableCalendar(1).copy(hidden = true)
}
