package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MutableClock
import de.lulurobb.nckalender.state.ScopePurpose
import de.lulurobb.nckalender.state.TEST_NOW
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.WED
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.block
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.viewlogic.gesture.EndReason
import de.lulurobb.nckalender.viewlogic.gesture.GestureEffect
import de.lulurobb.nckalender.viewlogic.gesture.GestureInput
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The review fixes of the selection part (AP-19b, A3, A4, A8 and the decision about the menu and the plus button): the effects of
 * calls without a pointer event, the optimistic time that goes with the data (and with an undo), errors of the platform, and
 * navigation that waits for the series question. A platform wrapper lets the tests hold back or break single calls.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CalendarSelectionDataTest {

    /** The fake platform with a gate in front of the calls a test wants to hold back or break. */
    private class GatedPlatform(val inner: FakeAppPlatform) : AppPlatform by inner {
        var moveGate: CompletableDeferred<Unit>? = null
        var scopeGate: CompletableDeferred<Unit>? = null
        var moveFails = false
        var scopesFail = false
        var keepData = false

        override suspend fun moveEvent(ref: OccurrenceRef, scope: SeriesScope, newTime: EventTime): ChangeResult {
            moveGate?.await()
            if (moveFails) throw IllegalStateException("move")
            return if (keepData) ChangeResult.Saved(UndoToken(1)) else inner.moveEvent(ref, scope, newTime)
        }

        override suspend fun allowedScopes(ref: OccurrenceRef, dayShift: Boolean, purpose: ScopePurpose): Set<SeriesScope> {
            scopeGate?.await()
            if (scopesFail) throw IllegalStateException("scopes")
            return inner.allowedScopes(ref, dayShift, purpose)
        }
    }

    private class Env(val platform: GatedPlatform, val model: CalendarModel, val messages: AppMessages, val scope: TestScope) {
        fun geometry() = GridGeometry(model.state.value.page!!.grid!!, GridMetrics.fromDensity(1f), 400f, 600f, 60f, 400f)
        fun send(input: GestureInput) = model.onGestureInput(input, geometry(), 1f)

        /** Long press on the event, drag it by [dy] pixels and release; the selection stays. */
        fun drag(dy: Float) {
            send(GestureInput.Down(WED, 0))
            send(GestureInput.LongPressTimeout(400))
            send(GestureInput.Move(Offset2(WED.x, WED.y + dy), 500))
            send(GestureInput.Up(Offset2(WED.x, WED.y + dy), 600))
        }

        /** The platform delivers its data again, unchanged in time (a different title makes the flow emit). */
        fun reemit() {
            platform.inner.occurrenceList.value = platform.inner.occurrenceList.value.map { it.copy(title = it.title + ".") }
        }

        fun startMinute() = model.state.value.page!!.grid!!.events.single().placement.startMinute
    }

    private fun withEnv(event: Occurrence, block: suspend TestScope.(Env) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val time = TimeSource(MutableClock(TEST_NOW)) { ZoneOffset.UTC }
        val fake = FakeAppPlatform(time)
        fake.calendars.value = listOf(GestureEnv.writableCalendar(1))
        fake.occurrenceList.value = listOf(event)
        val platform = GatedPlatform(fake)
        val messages = AppMessages()
        val model = CalendarModel(platform, backgroundScope, time, messages, computeDispatcher = UnconfinedTestDispatcher(testScheduler))
        block(Env(platform, model, messages, this))
    }

    @Test
    fun `the effects of ending a selection by back reach the adapter, the auto-scroll stops (A3)`() = withEnv(block(1, 9)) { env ->
        val seen = mutableListOf<GestureEffect>()
        backgroundScope.launch { env.model.gestureEffects.collect { seen += it } }
        env.send(GestureInput.Down(WED, 0))
        env.send(GestureInput.LongPressTimeout(400))
        // Drag to the bottom edge of the time axis: the machine asks for auto-scroll.
        val g = env.geometry()
        val edge = Offset2(WED.x, g.gridTop + g.viewportHeight - 5f)
        val moved = env.send(GestureInput.Move(edge, 500))
        assertTrue(moved.effects.any { it is GestureEffect.AutoScroll && it.pxPerSecond > 0f }, "no auto-scroll: ${moved.effects}")
        // No pointer event any more: the app goes back. The machine stops the auto-scroll, and the model passes it on.
        env.model.endSelection(EndReason.BACK)
        runCurrent()
        assertTrue(seen.any { it is GestureEffect.AutoScroll && it.pxPerSecond == 0f }, "effects: $seen")
    }

    @Test
    fun `the time of a saved change goes when the data carries it, not after a timer (A4)`() = withEnv(block(1, 9)) { env ->
        env.drag(60f)
        env.model.endSelection()
        // The fake platform changed its data at once: the override is already gone, long before any timer.
        assertTrue(env.model.pendingOverrides.value.isEmpty())
        assertEquals(11 * 60, env.startMinute())
    }

    @Test
    fun `the old time in the data while the save runs keeps the override, after the save any other time drops it (undo)`() =
        withEnv(block(1, 9)) { env ->
            val gate = CompletableDeferred<Unit>()
            env.platform.moveGate = gate
            env.platform.keepData = true
            env.drag(60f)
            env.model.endSelection()
            assertEquals(1, env.platform.inner.occurrenceList.value.size)
            // The data emits again with the old time while the save is still running: the override stays.
            env.reemit()
            assertEquals(1, env.model.pendingOverrides.value.size)
            assertEquals(11 * 60, env.startMinute())
            // The save finishes (the fake keeps the old data); the next emission with the old time is an undo: the override goes.
            gate.complete(Unit)
            runCurrent()
            assertEquals(1, env.model.pendingOverrides.value.size)
            env.reemit()
            assertTrue(env.model.pendingOverrides.value.isEmpty())
            assertEquals(10 * 60, env.startMinute())
        }

    @Test
    fun `the undo hook drops what is pending (A4)`() = withEnv(block(1, 9)) { env ->
        env.platform.keepData = true
        env.drag(60f)
        env.model.endSelection()
        assertEquals(1, env.model.pendingOverrides.value.size)
        env.model.onChangeUndone()
        assertTrue(env.model.pendingOverrides.value.isEmpty())
        assertEquals(10 * 60, env.startMinute())
    }

    @Test
    fun `the safety timer still drops an override when no data ever arrives`() = withEnv(block(1, 9)) { env ->
        env.platform.keepData = true
        env.drag(60f)
        env.model.endSelection()
        advanceTimeBy(9_000)
        runCurrent()
        assertEquals(1, env.model.pendingOverrides.value.size)
        advanceTimeBy(1_500)
        runCurrent()
        assertTrue(env.model.pendingOverrides.value.isEmpty())
    }

    @Test
    fun `an exception of the platform when saving posts a message and drops the override (A8)`() = withEnv(block(1, 9)) { env ->
        env.platform.moveFails = true
        env.drag(60f)
        env.model.endSelection()
        assertEquals(UiMessage.ChangeFailed, env.messages.message.value)
        assertTrue(env.model.pendingOverrides.value.isEmpty())
        assertEquals(10 * 60, env.startMinute())
    }

    @Test
    fun `an exception when asking for the scopes of a series posts a message and drops the override (A8)`() =
        withEnv(block(3, 9, recurring = true)) { env ->
            env.platform.scopesFail = true
            env.drag(60f)
            env.model.endSelection()
            assertEquals(UiMessage.ChangeFailed, env.messages.message.value)
            assertNull(env.model.seriesQuestion.value)
            assertTrue(env.model.pendingOverrides.value.isEmpty())
        }

    @Test
    fun `the menu and the plus button wait for the series question`() = withEnv(block(3, 9, recurring = true)) { env ->
        val gate = CompletableDeferred<Unit>()
        env.platform.scopeGate = gate
        env.drag(60f)
        var ran = 0
        env.model.endSelectionThen(EndReason.OTHER_EVENT) { ran++ }
        // The platform has not said which scopes exist yet: the question is about to be asked, nothing runs.
        assertEquals(0, ran)
        gate.complete(Unit)
        runCurrent()
        assertNotNull(env.model.seriesQuestion.value)
        assertEquals(0, ran)
        env.model.answerSeriesQuestion(SeriesScope.THIS)
        assertEquals(1, ran)
    }

    @Test
    fun `a cancelled question also lets the navigation go on`() = withEnv(block(3, 9, recurring = true)) { env ->
        env.drag(60f)
        var ran = 0
        env.model.endSelectionThen(EndReason.OTHER_EVENT) { ran++ }
        assertNotNull(env.model.seriesQuestion.value)
        assertEquals(0, ran)
        env.model.cancelSeriesQuestion()
        assertEquals(1, ran)
    }

    @Test
    fun `a single event and no selection do not wait`() = withEnv(block(1, 9)) { env ->
        var ran = 0
        env.model.endSelectionThen(EndReason.OTHER_EVENT) { ran++ }
        assertEquals(1, ran)
        env.drag(60f)
        env.model.endSelectionThen(EndReason.OTHER_EVENT) { ran++ }
        assertEquals(2, ran)
    }

    @Test
    fun `a failed lookup lets the navigation go on`() = withEnv(block(3, 9, recurring = true)) { env ->
        env.platform.scopesFail = true
        env.drag(60f)
        var ran = 0
        env.model.endSelectionThen(EndReason.OTHER_EVENT) { ran++ }
        assertEquals(1, ran)
    }
}
