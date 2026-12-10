package de.lulurobb.nckalender.ui.calendar

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** The long press timer of the gesture adapters counts on the clock of the pointer events only. */
class LongPressWaitTest {

    @Test
    fun `right after the down the whole long press time is left`() {
        assertEquals(400L, longPressWait(downTime = 1_000L, longPressMs = 400L, lastEventTime = 1_000L))
    }

    @Test
    fun `a later event shortens the wait to the rest of the time after the down`() {
        assertEquals(250L, longPressWait(downTime = 1_000L, longPressMs = 400L, lastEventTime = 1_150L))
    }

    @Test
    fun `event times on a clock far from the system uptime still leave the full wait`() {
        // Injected events (UI tests) start near 0 while the device uptime is large: the timer must not fire at once.
        assertEquals(500L, longPressWait(downTime = 0L, longPressMs = 500L, lastEventTime = 0L))
    }

    @Test
    fun `after the long press time the wait is at least one millisecond`() {
        assertEquals(1L, longPressWait(downTime = 1_000L, longPressMs = 400L, lastEventTime = 1_600L))
    }
}
