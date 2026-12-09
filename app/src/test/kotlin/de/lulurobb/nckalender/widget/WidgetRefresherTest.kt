package de.lulurobb.nckalender.widget

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.assertEquals

/** The refresh rhythm of the widgets (WI-03). */
@OptIn(ExperimentalCoroutinesApi::class)
class WidgetRefresherTest {

    @Test
    fun `the first change goes through at once and a burst is merged into one later draw`() = runTest {
        val source = MutableSharedFlow<Int>(extraBufferCapacity = 16)
        val seen = mutableListOf<Pair<Long, Int>>()
        val job = backgroundScope.launch { source.throttled(5_000).collect { seen += currentTime to it } }
        testScheduler.runCurrent()

        source.tryEmit(1)
        testScheduler.runCurrent()
        source.tryEmit(2)
        source.tryEmit(3)
        testScheduler.advanceTimeBy(4_999)
        testScheduler.runCurrent()
        assertEquals(listOf(0L to 1), seen)

        testScheduler.advanceTimeBy(2)
        testScheduler.runCurrent()
        assertEquals(listOf(0L to 1, 5_000L to 3), seen)
        job.cancel()
    }

    @Test
    fun `the time to the next midnight follows the zone`() {
        val zone = ZoneId.of("Europe/Berlin")
        val evening = ZonedDateTime.of(LocalDate.of(2026, 12, 9), LocalTime.of(23, 30), zone)
        assertEquals(30 * 60_000L, millisToMidnight(evening))
        // The night of the clock change (29 March 2026, 02:00 to 03:00) has 23 hours.
        val before = ZonedDateTime.of(LocalDate.of(2026, 3, 29), LocalTime.of(0, 0), zone)
        assertEquals(23 * 3_600_000L, millisToMidnight(before))
    }

    @Test
    fun `the midnight alarm is one minute after the next local midnight`() {
        val zone = ZoneId.of("Europe/Berlin")
        val evening = ZonedDateTime.of(LocalDate.of(2026, 12, 9), LocalTime.of(23, 30), zone)
        assertEquals(evening.toInstant().toEpochMilli() + 31 * 60_000L, nextMidnightAlarmMillis(evening))
    }

    @Test
    fun `the observation runs only while switched on and starts only once`() = runTest {
        var starts = 0
        var running = false
        val switch = ObservationSwitch(backgroundScope) {
            starts++
            running = true
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                running = false
            }
        }
        testScheduler.runCurrent()
        assertEquals(false, switch.isOn())
        assertEquals(0, starts)

        switch.set(true)
        switch.set(true)
        testScheduler.runCurrent()
        assertEquals(1, starts)
        assertEquals(true, running)

        switch.set(false)
        testScheduler.runCurrent()
        assertEquals(false, running)
        assertEquals(false, switch.isOn())

        switch.set(true)
        testScheduler.runCurrent()
        assertEquals(2, starts)
    }
}
