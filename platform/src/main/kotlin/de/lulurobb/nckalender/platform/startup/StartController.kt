package de.lulurobb.nckalender.platform.startup

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs the start-up sequence once and lets every caller wait for it (`NcPlatform.start`).
 *
 * - A call while a start is running awaits the running one and gets its result; the sequence never runs twice at the same
 *   time and a caller never sees [StartupState.Starting] as a result.
 * - The run lives in [scope], not in the caller: cancelling a caller only stops its waiting.
 * - After `Running` or `Restarting` further calls return that state. After `TeardownIncomplete` a call runs the sequence
 *   again (the "try again" of the screen). After a failure the state is `NotStarted` again, the failure is thrown to the
 *   callers that waited, and the next call starts anew.
 * - [allowed] false (a process other than the main one) does nothing and returns the current state: nothing may start
 *   there.
 */
internal class StartController(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<StartupState>,
    private val sequence: suspend (onReady: (StartupState) -> Unit) -> StartupState,
    private val allowed: () -> Boolean = { true },
) {
    private val lock = Any()
    private var running: CompletableDeferred<StartupState>? = null

    /** See the class comment. */
    suspend fun start(): StartupState {
        val ready = synchronized(lock) {
            if (!allowed()) return state.value
            val current = running
            when {
                current != null && !current.isCompleted -> current
                state.value == StartupState.Running || state.value == StartupState.Restarting -> return state.value
                else -> begin()
            }
        }
        return ready.await()
    }

    private fun begin(): CompletableDeferred<StartupState> {
        val ready = CompletableDeferred<StartupState>()
        running = ready
        state.value = StartupState.Starting
        scope.launch {
            try {
                val end = sequence { reached ->
                    state.value = reached
                    ready.complete(reached)
                }
                state.value = end
                ready.complete(end)
            } catch (e: CancellationException) {
                state.value = StartupState.NotStarted
                ready.cancel(e)
                throw e
            } catch (e: Exception) {
                state.value = StartupState.NotStarted
                ready.completeExceptionally(e)
            }
        }
        return ready
    }
}
