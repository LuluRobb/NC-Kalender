@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.platform.startup

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StartControllerTest {

    @Test
    fun `m2 a second call while the start runs awaits the same run and never sees Starting`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        val state = MutableStateFlow<StartupState>(StartupState.NotStarted)
        val controller = StartController(backgroundScope, state, { onReady ->
            runs++
            gate.await()
            onReady(StartupState.Running)
            StartupState.Running
        })

        val first = async { controller.start() }
        val second = async { controller.start() }
        advanceUntilIdle()
        assertEquals(StartupState.Starting, state.value)
        gate.complete(Unit)

        assertEquals(StartupState.Running, first.await())
        assertEquals(StartupState.Running, second.await())
        assertEquals(1, runs)
        assertEquals(StartupState.Running, controller.start())
        assertEquals(1, runs)
    }

    @Test
    fun `m2 cancelling the caller does not stop the start`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val state = MutableStateFlow<StartupState>(StartupState.NotStarted)
        val controller = StartController(backgroundScope, state, { onReady ->
            gate.await()
            onReady(StartupState.Running)
            StartupState.Running
        })

        val caller = async { controller.start() }
        advanceUntilIdle()
        caller.cancel()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(StartupState.Running, state.value)
        assertEquals(StartupState.Running, controller.start())
    }

    @Test
    fun `m2 a failing start resets the state, throws to the waiting callers and the next call starts again`() = runTest {
        var runs = 0
        val state = MutableStateFlow<StartupState>(StartupState.NotStarted)
        val controller = StartController(backgroundScope, state, { onReady ->
            runs++
            if (runs == 1) throw IllegalStateException("open failed")
            onReady(StartupState.Running)
            StartupState.Running
        })

        assertFailsWith<IllegalStateException> { controller.start() }
        assertEquals(StartupState.NotStarted, state.value)

        assertEquals(StartupState.Running, controller.start())
        assertEquals(2, runs)
    }

    @Test
    fun `an incomplete teardown can be retried and runs the sequence again`() = runTest {
        var runs = 0
        val state = MutableStateFlow<StartupState>(StartupState.NotStarted)
        val controller = StartController(backgroundScope, state, { onReady ->
            runs++
            val result = if (runs == 1) StartupState.TeardownIncomplete else StartupState.Running
            onReady(result)
            result
        })

        assertEquals(StartupState.TeardownIncomplete, controller.start())
        assertEquals(StartupState.TeardownIncomplete, state.value)
        assertEquals(StartupState.Running, controller.start())
        assertEquals(2, runs)
    }

    @Test
    fun `Restarting is final and a later call returns it`() = runTest {
        var runs = 0
        val state = MutableStateFlow<StartupState>(StartupState.NotStarted)
        val controller = StartController(backgroundScope, state, { onReady ->
            runs++
            onReady(StartupState.Running)
            StartupState.Restarting
        })

        controller.start()
        advanceUntilIdle()

        assertEquals(StartupState.Restarting, controller.start())
        assertEquals(1, runs)
    }

    @Test
    fun `M1 outside the main process nothing starts`() = runTest {
        var runs = 0
        val state = MutableStateFlow<StartupState>(StartupState.NotStarted)
        val controller = StartController(backgroundScope, state, { runs++; StartupState.Running }, allowed = { false })

        assertEquals(StartupState.NotStarted, controller.start())
        assertEquals(0, runs)
    }

    // ---- foreground sync rule (7.9) ----

    private val now = Instant.parse("2026-12-09T12:00:00Z")

    @Test
    fun `m5 changes that wait or no known attempt ask for a sync`() {
        assertTrue(ForegroundSync.shouldRequest(now, now.minusSeconds(10), pendingCount = 1))
        assertTrue(ForegroundSync.shouldRequest(now, null, pendingCount = 0))
    }

    @Test
    fun `m5 an attempt younger than 5 minutes is not repeated, one of 5 minutes or older is`() {
        assertFalse(ForegroundSync.shouldRequest(now, now.minus(Duration.ofMinutes(5)).plusSeconds(1), 0))
        assertTrue(ForegroundSync.shouldRequest(now, now.minus(Duration.ofMinutes(5)), 0))
        assertTrue(ForegroundSync.shouldRequest(now, now.minus(Duration.ofHours(2)), 0))
    }

    @Test
    fun `m5 an attempt in the future after a clock change counts as due`() {
        assertTrue(ForegroundSync.shouldRequest(now, now.plusSeconds(60), 0))
    }
}
