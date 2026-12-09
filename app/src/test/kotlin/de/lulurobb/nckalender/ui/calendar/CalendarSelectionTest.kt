package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.FREE
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.FRI
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.MON
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.THU
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.WED
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.block
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.viewlogic.gesture.ActiveSelection
import de.lulurobb.nckalender.viewlogic.gesture.EndReason
import de.lulurobb.nckalender.viewlogic.gesture.GestureEffect
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The selection part of the calendar model (AP-19b): saving per end reason, series question, background rule, undo message. */
@OptIn(ExperimentalCoroutinesApi::class)
class CalendarSelectionTest {

    private fun withEnv(
        vararg occurrences: de.lulurobb.nckalender.model.Occurrence,
        block: suspend TestScope.(GestureEnv) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        block(GestureEnv(this, occurrences.toList(), backgroundScope))
    }

    private fun moved(env: GestureEnv) = env.platform.movedEvents

    private fun hour(day: Int, hour: Int): Instant = Instant.parse("2026-12-%02dT%02d:00:00Z".format(day, hour))

    @Test
    fun `a long press on a writable event selects it and the machine tells the haptic`() = withEnv(block(1, 9)) { env ->
        val result = env.longPress(WED)
        val selection = assertIs<ActiveSelection.Event>(env.model.selection.value)
        assertEquals(10 * 60, selection.startMinute)
        assertTrue(result.effects.any { it is GestureEffect.Haptic })
        assertTrue(env.model.isActive)
        // The effects about data stay in the model.
        assertTrue(result.effects.none { it is GestureEffect.ShowSelection })
    }

    @Test
    fun `a dragged event shows its new time and the others are laid out around it`() = withEnv(block(1, 9)) { env ->
        env.dragEvent(WED, dy = 60f)
        val selection = assertIs<ActiveSelection.Event>(env.model.selection.value)
        assertEquals(11 * 60, selection.startMinute)
        assertEquals(EventTime.Timed(hour(9, 11), hour(9, 12), "UTC"), selection.pendingTime)
        // The layout of the page carries the pending time (optimistic override).
        val placed = env.model.state.value.page!!.grid!!.events.single()
        assertEquals(11 * 60, placed.placement.startMinute)
        assertTrue(moved(env).isEmpty())
    }

    @Test
    fun `back saves a changed single event and posts the message with undo`() = withEnv(block(1, 9)) { env ->
        env.dragEvent(WED, dy = 60f)
        env.model.endSelection()
        assertNull(env.model.selection.value)
        assertEquals(1, moved(env).size)
        val (ref, scope, time) = moved(env).single()
        assertEquals(block(1, 9).ref, ref)
        assertEquals(SeriesScope.THIS, scope)
        assertEquals(EventTime.Timed(hour(9, 11), hour(9, 12), "UTC"), time)
        val message = assertIs<UiMessage.EventChanged>(env.messages.message.value)
        assertNotNull(message.undo)
        assertTrue(message.hasAction)
    }

    @Test
    fun `a tap on free time ends the selection and saves`() = withEnv(block(1, 9)) { env ->
        env.dragEvent(WED, dy = 60f)
        env.down(FREE, 1000)
        val result = env.up(FREE, 1050)
        assertTrue(result.consume)
        assertNull(env.model.selection.value)
        assertEquals(1, moved(env).size)
    }

    @Test
    fun `a tap on another event only ends the selection and opens nothing`() = withEnv(block(1, 9), block(2, 10)) { env ->
        env.dragEvent(WED, dy = 60f)
        env.down(THU, 1000)
        val result = env.up(THU, 1050)
        assertEquals(1, moved(env).size)
        assertTrue(result.effects.none { it is GestureEffect.OpenDetail })
        assertNull(env.model.selection.value)
    }

    @Test
    fun `a change of the view ends the selection and saves`() = withEnv(block(1, 9)) { env ->
        env.dragEvent(WED, dy = 60f)
        env.model.selectView(de.lulurobb.nckalender.model.settings.CalendarView.WEEK)
        assertNull(env.model.selection.value)
        assertEquals(1, moved(env).size)
        assertTrue(env.model.state.value.mode is CalendarMode.Week)
    }

    @Test
    fun `an unchanged selection saves nothing`() = withEnv(block(1, 9)) { env ->
        env.longPress(WED)
        env.up(WED, 450)
        assertNotNull(env.model.selection.value)
        env.model.endSelection(EndReason.TAP_OUTSIDE)
        assertNull(env.model.selection.value)
        assertTrue(moved(env).isEmpty())
        assertNull(env.messages.message.value)
    }

    @Test
    fun `a draft is dropped without saving or asking`() = withEnv(block(1, 9)) { env ->
        env.longPress(FREE)
        env.up(FREE, 450)
        assertIs<ActiveSelection.Draft>(env.model.selection.value)
        env.model.endSelection(EndReason.BACK)
        assertNull(env.model.selection.value)
        assertTrue(env.platform.createdEvents.isEmpty())
        assertTrue(moved(env).isEmpty())
    }

    @Test
    fun `going to the background saves a changed single event at once`() = withEnv(block(1, 9)) { env ->
        env.dragEvent(WED, dy = 60f)
        env.model.onAppStopped()
        assertNull(env.model.selection.value)
        assertEquals(1, moved(env).size)
        assertNull(env.model.seriesQuestion.value)
    }

    @Test
    fun `going to the background drops a draft`() = withEnv(block(1, 9)) { env ->
        env.longPress(FREE)
        env.up(FREE, 450)
        env.model.onAppStopped()
        assertNull(env.model.selection.value)
    }

    @Test
    fun `a changed series event keeps its change in the background and asks on return`() = withEnv(block(3, 11, recurring = true)) { env ->
        env.dragEvent(FRI, dy = 60f)
        env.model.onAppStopped()
        assertNotNull(env.model.selection.value)
        assertNull(env.model.seriesQuestion.value)
        assertTrue(moved(env).isEmpty())
        env.model.onAppStarted()
        val question = assertNotNull(env.model.seriesQuestion.value)
        assertEquals(SeriesScope.entries.toSet(), question.allowed)
        assertTrue(moved(env).isEmpty())
        env.model.answerSeriesQuestion(SeriesScope.THIS)
        assertEquals(1, moved(env).size)
        assertEquals(SeriesScope.THIS, moved(env).single().second)
        assertIs<UiMessage.EventChanged>(env.messages.message.value)
        assertNull(env.model.seriesQuestion.value)
    }

    @Test
    fun `a series question that is cancelled keeps the old state`() = withEnv(block(3, 11, recurring = true)) { env ->
        env.dragEvent(FRI, dy = 60f)
        env.model.endSelection()
        assertNotNull(env.model.seriesQuestion.value)
        // While it waits, the block already stands at the new time.
        assertEquals(11 * 60, env.model.state.value.page!!.grid!!.events.single().placement.startMinute)
        env.model.cancelSeriesQuestion()
        assertNull(env.model.seriesQuestion.value)
        assertTrue(moved(env).isEmpty())
        assertNull(env.messages.message.value)
        assertEquals(10 * 60, env.model.state.value.page!!.grid!!.events.single().placement.startMinute)
    }

    @Test
    fun `the series question offers only the scopes the platform allows`() = withEnv(block(3, 11, recurring = true)) { env ->
        env.platform.allowedScopeSet = setOf(SeriesScope.THIS, SeriesScope.THIS_AND_FOLLOWING)
        env.dragEvent(FRI, dy = 60f)
        env.model.endSelection()
        assertEquals(setOf(SeriesScope.THIS, SeriesScope.THIS_AND_FOLLOWING), env.model.seriesQuestion.value!!.allowed)
        env.model.answerSeriesQuestion(SeriesScope.ALL)
        assertTrue(moved(env).isEmpty())
    }

    @Test
    fun `a read-only event or invitation gets no selection and no haptic`() = withEnv(block(4, 7, readOnly = true)) { env ->
        val result = env.longPress(MON)
        assertNull(env.model.selection.value)
        assertTrue(result.effects.none { it is GestureEffect.Haptic })
        assertFalse(env.model.isActive)
    }

    @Test
    fun `a refused change posts the reason and the block goes back`() = withEnv(block(1, 9)) { env ->
        env.platform.changeResult = ChangeResult.Rejected(ChangeRejection.READ_ONLY)
        env.dragEvent(WED, dy = 60f)
        env.model.endSelection()
        assertEquals(UiMessage.ChangeRejected(ChangeRejection.READ_ONLY), env.messages.message.value)
        assertEquals(10 * 60, env.model.state.value.page!!.grid!!.events.single().placement.startMinute)
    }

    @Test
    fun `the saved time stays in the layout until the data arrives or the safety timer expires`() = withEnv(block(1, 9)) { env ->
        env.platform.changeResult = ChangeResult.Saved(UndoToken(7))
        env.dragEvent(WED, dy = 60f)
        env.model.endSelection()
        assertEquals(11 * 60, env.model.state.value.page!!.grid!!.events.single().placement.startMinute)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(11 * 60, env.model.state.value.page!!.grid!!.events.single().placement.startMinute)
        advanceTimeBy(5_500)
        runCurrent()
        assertEquals(10 * 60, env.model.state.value.page!!.grid!!.events.single().placement.startMinute)
        assertEquals(UiMessage.EventChanged(UndoToken(7)), env.messages.message.value)
    }

    @Test
    fun `a real save moves the event in the data`() = withEnv(block(1, 9)) { env ->
        env.dragEvent(WED, dy = 60f)
        env.model.endSelection()
        advanceTimeBy(2_500)
        runCurrent()
        val saved = env.model.state.value.page!!.occurrences.single()
        assertEquals(EventTime.Timed(hour(9, 11), hour(9, 12), "UTC"), saved.time)
        assertEquals(11 * 60, env.model.state.value.page!!.grid!!.events.single().placement.startMinute)
    }

    @Test
    fun `tapping a draft opens the form and the hint is stored for good`() = withEnv(block(1, 9)) { env ->
        env.longPress(FREE)
        val draft = assertIs<ActiveSelection.Draft>(env.model.selection.value)
        assertTrue(draft.showHint)
        env.up(FREE, 450)
        // The draft stands from 12:00 to 13:00 on Tuesday: its middle is y = 406.
        val middle = Offset2(155f, 406f)
        env.down(middle, 1000)
        val result = env.up(middle, 1040)
        assertTrue(result.effects.any { it is GestureEffect.OpenNewForm })
        assertTrue(env.platform.settings.value.draftHintDone)
        assertNull(env.model.selection.value)
    }

    @Test
    fun `a stored hint is not shown on the next draft`() = withEnv(block(1, 9)) { env ->
        env.platform.updateSettings { it.copy(draftHintDone = true) }
        env.longPress(FREE)
        assertFalse(assertIs<ActiveSelection.Draft>(env.model.selection.value).showHint)
    }

    @Test
    fun `a swipe pages once and keeps the swipe effects for the adapter`() = withEnv(block(1, 9)) { env ->
        val start = Offset2(200f, 400f)
        env.down(start, 0)
        val moveResult = env.move(Offset2(80f, 405f), 100)
        assertTrue(moveResult.consume)
        assertTrue(moveResult.effects.any { it is GestureEffect.SwipeProgress })
        val upResult = env.up(Offset2(80f, 405f), 150)
        assertEquals(CalendarMode.WorkWeek(LocalDate.of(2026, 12, 14)), env.model.state.value.mode)
        assertTrue(upResult.effects.any { it is GestureEffect.SwipeProgress && it.dx == 0f })
        assertTrue(upResult.effects.none { it is GestureEffect.Page })
    }

    @Test
    fun `a swipe never pages while something is selected`() = withEnv(block(1, 9)) { env ->
        env.longPress(WED)
        env.up(WED, 450)
        env.down(FREE, 1000)
        env.move(Offset2(60f, 380f), 1100)
        env.up(Offset2(60f, 380f), 1150)
        assertEquals(CalendarMode.WorkWeek(LocalDate.of(2026, 12, 7)), env.model.state.value.mode)
    }

    @Test
    fun `an external change of the period ends the selection first`() = withEnv(block(1, 9)) { env ->
        env.dragEvent(WED, dy = 60f)
        env.model.setMode(CalendarMode.WorkWeek(LocalDate.of(2026, 12, 14)))
        assertNull(env.model.selection.value)
        assertEquals(1, moved(env).size)
    }

    @Test
    fun `the draft takes the colour of the preselected calendar`() = withEnv(block(1, 9)) { env ->
        assertEquals(0xFF2D6FD6.toInt(), env.model.state.value.draftColor)
        val second = GestureEnv.writableCalendar(2).copy(color = 0xFF23824A.toInt(), isServerDefault = true)
        env.platform.calendars.value = listOf(GestureEnv.writableCalendar(1).copy(isServerDefault = false), second)
        assertEquals(0xFF23824A.toInt(), env.model.state.value.draftColor)
    }

    @Test
    fun `ending without a selection does nothing`() = withEnv(block(1, 9)) { env ->
        env.model.endSelection(EndReason.BACK)
        env.model.onAppStopped()
        env.model.onAppStarted()
        assertFalse(env.model.isActive)
        assertTrue(moved(env).isEmpty())
    }
}
