package de.lulurobb.nckalender.core.time

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimeSourceTest {

    @Test
    fun `a mutable clock starts at the given time and zone`() {
        val clock = MutableClock(Instant.parse("2026-03-29T00:30:00Z"), ZoneId.of("Europe/Berlin"))
        assertEquals(Instant.parse("2026-03-29T00:30:00Z"), clock.now())
        assertEquals(ZoneId.of("Europe/Berlin"), clock.zone())
    }

    @Test
    fun `advance and set move the time`() {
        val clock = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
        clock.advance(Duration.ofMinutes(90))
        assertEquals(Instant.parse("2026-01-01T01:30:00Z"), clock.now())
        clock.set(Instant.parse("2026-06-01T12:00:00Z"))
        assertEquals(Instant.parse("2026-06-01T12:00:00Z"), clock.now())
        clock.advance(Duration.ofHours(-1))
        assertEquals(Instant.parse("2026-06-01T11:00:00Z"), clock.now())
    }

    @Test
    fun `changing the zone does not change the time`() {
        val clock = MutableClock(Instant.parse("2026-01-01T23:30:00Z"))
        assertEquals(ZoneOffset.UTC, clock.zone())
        clock.setZone(ZoneId.of("Asia/Tokyo"))
        assertEquals(ZoneId.of("Asia/Tokyo"), clock.zone())
        assertEquals(Instant.parse("2026-01-01T23:30:00Z"), clock.now())
    }

    @Test
    fun `today uses the zone of the clock`() {
        val clock = MutableClock(Instant.parse("2026-01-01T23:30:00Z"))
        assertEquals(LocalDate.of(2026, 1, 1), clock.today())
        clock.setZone(ZoneId.of("Asia/Tokyo"))
        assertEquals(LocalDate.of(2026, 1, 2), clock.today())
    }

    @Test
    fun `nowMillis is the epoch millisecond of now`() {
        val clock = MutableClock(Instant.ofEpochMilli(1_234_567L))
        assertEquals(1_234_567L, clock.nowMillis())
    }

    @Test
    fun `the system time source gives a current time and a zone`() {
        val source = SystemTimeSource()
        val before = Instant.now()
        val now = source.now()
        assertTrue(!now.isBefore(before) && !now.isAfter(Instant.now()))
        assertEquals(ZoneId.systemDefault(), source.zone())
    }
}
