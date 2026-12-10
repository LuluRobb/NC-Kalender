package de.lulurobb.nckalender.core.place

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** One request per second for the whole app (TE-03, Nominatim usage policy), in virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class RequestSpacerTest {

    @Test
    fun `the first request starts at once and returns the value of the block`() = runTest {
        val spacer = RequestSpacer { currentTime }

        assertEquals("a", spacer.run { "a" })
        assertEquals(0, currentTime)
    }

    @Test
    fun `a request starts at least 1100 ms after the start of the one before`() = runTest {
        val spacer = RequestSpacer { currentTime }
        val starts = mutableListOf<Long>()

        repeat(3) { spacer.run { starts += currentTime } }

        assertEquals(listOf(0L, 1_100L, 2_200L), starts)
    }

    @Test
    fun `a request after a long pause does not wait`() = runTest {
        val spacer = RequestSpacer { currentTime }
        spacer.run { }
        delay(5_000)

        val before = currentTime
        spacer.run { }

        assertEquals(before, currentTime)
    }

    @Test
    fun `concurrent requests run one at a time and in order`() = runTest {
        val spacer = RequestSpacer { currentTime }
        val log = mutableListOf<String>()
        var running = 0
        var most = 0

        val jobs = (1..3).map { n ->
            launch {
                spacer.run {
                    running++
                    most = maxOf(most, running)
                    log += "start$n@$currentTime"
                    delay(3_000)
                    running--
                    log += "end$n@$currentTime"
                }
            }
        }
        jobs.forEach { it.join() }

        // The gap counts from the start of the one before, so a long request does not delay the next one more.
        assertEquals(1, most)
        assertEquals(listOf("start1@0", "end1@3000", "start2@3000", "end2@6000", "start3@6000", "end3@9000"), log)
    }

    @Test
    fun `cancelling a waiting request frees the lock and the gap counts from the last real start`() = runTest {
        val spacer = RequestSpacer { currentTime }
        spacer.run { }
        val waiting = launch { spacer.run { error("must not run") } }
        runCurrent()
        advanceTimeBy(500)
        waiting.cancel()
        runCurrent()

        val started = CompletableDeferred<Long>()
        launch { spacer.run { started.complete(currentTime) } }
        advanceTimeBy(599)
        runCurrent()
        assertTrue(!started.isCompleted)
        advanceTimeBy(1)
        runCurrent()

        assertEquals(1_100L, started.await())
    }

    @Test
    fun `cancelling the request that runs frees the lock`() = runTest {
        val spacer = RequestSpacer { currentTime }
        val running = launch { spacer.run { delay(60_000) } }
        runCurrent()
        running.cancel()
        runCurrent()

        assertEquals("next", spacer.run { "next" })
    }

    @Test
    fun `a failing block passes its exception on and the gap is still kept`() = runTest {
        val spacer = RequestSpacer { currentTime }
        assertFailsWith<IllegalStateException> { spacer.run { error("boom") } }

        val start = async { spacer.run { currentTime } }

        assertEquals(1_100L, start.await())
    }

    @Test
    fun `the gap is configurable`() = runTest {
        val spacer = RequestSpacer(minGapMillis = 250) { currentTime }
        spacer.run { }

        assertEquals(250L, spacer.run { currentTime })
    }
}
