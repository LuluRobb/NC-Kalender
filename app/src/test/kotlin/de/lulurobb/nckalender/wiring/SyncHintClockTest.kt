package de.lulurobb.nckalender.wiring

import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.state.SyncHint
import de.lulurobb.nckalender.state.TEST_NOW
import de.lulurobb.nckalender.state.TimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The sync hint with its clock (AP-22a, SY-09, 14.1 Nr. 16). */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncHintClockTest {

    private fun waiting(now: Instant, seconds: Long, pending: Int = 2) =
        EMPTY_SYNC_OVERVIEW.copy(pendingCount = pending, oldestPendingAt = now.minusSeconds(seconds))

    @Test
    fun `a young waiting change asks for a new look when it passes 60 seconds`() {
        assertEquals(Duration.ofSeconds(50).plusMillis(1), syncHintChangeAfter(waiting(TEST_NOW, 10), TEST_NOW))
        assertEquals(Duration.ofMillis(1), syncHintChangeAfter(waiting(TEST_NOW, 60), TEST_NOW))
    }

    @Test
    fun `no clock is needed when only a new overview can change the hint`() {
        assertNull(syncHintChangeAfter(EMPTY_SYNC_OVERVIEW, TEST_NOW))
        assertNull(syncHintChangeAfter(waiting(TEST_NOW, 61), TEST_NOW))
        assertNull(syncHintChangeAfter(waiting(TEST_NOW, 10).copy(lastUploadFailed = true), TEST_NOW))
        assertNull(syncHintChangeAfter(waiting(TEST_NOW, 10).copy(offline = true), TEST_NOW))
        assertNull(syncHintChangeAfter(waiting(TEST_NOW, 10).copy(conflictCount = 1), TEST_NOW))
        assertNull(syncHintChangeAfter(waiting(TEST_NOW, 10).copy(authInvalid = true), TEST_NOW))
        assertNull(syncHintChangeAfter(waiting(TEST_NOW, 10).copy(oldestPendingAt = null), TEST_NOW))
    }

    /** A clock that follows the virtual time of the test. */
    private class SchedulerClock(private val start: Instant, private val elapsedMillis: () -> Long) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        // Not named millis: that would call Clock.millis(), which calls instant() again.
        override fun instant(): Instant = start.plusMillis(elapsedMillis())
    }

    @Test
    fun `the waiting hint appears when the 60 seconds are over, without a new overview`() = runTest(UnconfinedTestDispatcher()) {
        val time = TimeSource(SchedulerClock(TEST_NOW) { testScheduler.currentTime }) { ZoneOffset.UTC }
        val overview = MutableStateFlow<SyncOverview>(waiting(TEST_NOW, 30))
        val hints = mutableListOf<SyncHint?>()
        backgroundScope.launch { syncHints(overview, time).collect { hints += it } }
        runCurrent()
        assertEquals(listOf<SyncHint?>(null), hints)

        advanceTimeBy(29_000)
        assertEquals(listOf<SyncHint?>(null), hints)

        advanceTimeBy(2_000)
        assertEquals(listOf<SyncHint?>(null, SyncHint.Waiting(2)), hints)

        // The upload went through: the hint goes away at once.
        overview.value = EMPTY_SYNC_OVERVIEW
        runCurrent()
        assertEquals(listOf<SyncHint?>(null, SyncHint.Waiting(2), null), hints)
    }
}
