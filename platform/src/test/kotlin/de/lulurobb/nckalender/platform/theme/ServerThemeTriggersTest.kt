package de.lulurobb.nckalender.platform.theme

import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncReport
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** DA-01, architektur 7.5 step "Themenfarbe": when the server color is refreshed. */
@OptIn(ExperimentalCoroutinesApi::class)
class ServerThemeTriggersTest {

    private fun report(id: Long, outcome: SyncOutcome) = SyncReport(
        id = id, trigger = SyncTrigger.APP_START, finishedAt = Instant.ofEpochSecond(id), outcome = outcome,
        problem = null, uploaded = 0, downloaded = 0, newConflicts = 0, newRejected = 0,
    )

    @Test
    fun `only SUCCESS and PARTIAL runs refresh`() {
        for (outcome in SyncOutcome.entries) {
            val expected = outcome == SyncOutcome.SUCCESS || outcome == SyncOutcome.PARTIAL
            assertEquals(expected, ServerThemeTriggers.refreshesAfter(report(1, outcome)), "$outcome")
        }
    }

    @Test
    fun `every completed run with SUCCESS or PARTIAL refreshes once and the others do not`() = runTest {
        val reports = MutableStateFlow<SyncReport?>(null)
        var calls = 0
        ServerThemeTriggers(reports, MutableStateFlow(false), { true }) { calls++ }.start(backgroundScope)
        runCurrent()
        assertEquals(0, calls, "no run yet")

        reports.value = report(1, SyncOutcome.SUCCESS)
        runCurrent()
        assertEquals(1, calls)

        reports.value = report(2, SyncOutcome.OFFLINE)
        reports.value = report(3, SyncOutcome.AUTH_INVALID)
        runCurrent()
        reports.value = report(4, SyncOutcome.FAILED)
        runCurrent()
        reports.value = report(5, SyncOutcome.NO_ACCOUNT)
        runCurrent()
        assertEquals(1, calls)

        reports.value = report(6, SyncOutcome.PARTIAL)
        runCurrent()
        assertEquals(2, calls)

        reports.value = report(7, SyncOutcome.SUCCESS)
        runCurrent()
        assertEquals(3, calls, "each run refreshes again")
    }

    @Test
    fun `the account appearing refreshes once, not again while it stays and again after it came back`() = runTest {
        val ready = MutableStateFlow(false)
        var calls = 0
        ServerThemeTriggers(MutableStateFlow(null), ready, { true }) { calls++ }.start(backgroundScope)
        runCurrent()
        assertEquals(0, calls, "no account")

        ready.value = true
        runCurrent()
        assertEquals(1, calls)

        ready.value = false
        runCurrent()
        assertEquals(1, calls)

        ready.value = true
        runCurrent()
        assertEquals(2, calls)
    }

    @Test
    fun `KO-12 without any reports only the account appearing triggers, as the avatar backfill needs`() = runTest {
        val ready = MutableStateFlow(false)
        var calls = 0
        ServerThemeTriggers(emptyFlow(), ready, { true }) { calls++ }.start(backgroundScope)
        runCurrent()
        assertEquals(0, calls)

        ready.value = true
        runCurrent()

        assertEquals(1, calls)
    }

    @Test
    fun `an account that exists at the start refreshes once`() = runTest {
        var calls = 0
        ServerThemeTriggers(MutableStateFlow(null), MutableStateFlow(true), { true }) { calls++ }.start(backgroundScope)
        runCurrent()

        assertEquals(1, calls)
    }

    @Test
    fun `a trigger while the slot is not available does nothing`() = runTest {
        val reports = MutableStateFlow<SyncReport?>(null)
        var allowed = false
        var calls = 0
        ServerThemeTriggers(reports, MutableStateFlow(true), { allowed }) { calls++ }.start(backgroundScope)
        runCurrent()
        reports.value = report(1, SyncOutcome.SUCCESS)
        runCurrent()
        assertEquals(0, calls)

        allowed = true
        reports.value = report(2, SyncOutcome.SUCCESS)
        runCurrent()
        assertEquals(1, calls)
    }

    @Test
    fun `a failing refresh is ignored and the next trigger asks again`() = runTest {
        val reports = MutableStateFlow<SyncReport?>(null)
        var calls = 0
        ServerThemeTriggers(reports, MutableStateFlow(false), { true }) {
            calls++
            if (calls == 1) error("cache not writable")
        }.start(backgroundScope)
        runCurrent()

        reports.value = report(1, SyncOutcome.SUCCESS)
        runCurrent()
        reports.value = report(2, SyncOutcome.SUCCESS)
        runCurrent()

        assertEquals(2, calls)
    }

    @Test
    fun `a flow that fails because the database went away ends quietly`() = runTest {
        var calls = 0
        val broken = flow<Boolean> { throw IllegalStateException("closed") }
        ServerThemeTriggers(MutableStateFlow(null), broken, { true }) { calls++ }.start(backgroundScope)

        runCurrent()

        assertEquals(0, calls)
    }

    @Test
    fun `a second start does nothing and cancelling the scope stops the refresh`() = runTest {
        val reports = MutableStateFlow<SyncReport?>(null)
        var calls = 0
        val triggers = ServerThemeTriggers(reports, MutableStateFlow(false), { true }) { calls++ }
        triggers.start(backgroundScope)
        triggers.start(backgroundScope)
        runCurrent()

        reports.value = report(1, SyncOutcome.SUCCESS)
        runCurrent()

        assertEquals(1, calls, "one collector, not two")
    }

    @Test
    fun `cancellation of a running refresh passes through`() = runTest {
        val reports = MutableStateFlow<SyncReport?>(null)
        var cancelled = false
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Job() + kotlinx.coroutines.test.StandardTestDispatcher(testScheduler))
        ServerThemeTriggers(reports, MutableStateFlow(false), { true }) {
            try {
                kotlinx.coroutines.awaitCancellation()
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }.start(scope)
        runCurrent()
        reports.value = report(1, SyncOutcome.SUCCESS)
        runCurrent()
        assertFalse(cancelled)

        scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
        runCurrent()

        assertTrue(cancelled)
    }
}
