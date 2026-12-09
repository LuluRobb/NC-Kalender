package de.lulurobb.nckalender.core.time

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * A [TimeSource] whose time and zone are set by hand. For tests, also of other modules (it is part of the
 * main sources for that reason). Not thread safe beyond visibility of the two values.
 */
class MutableClock(
    initial: Instant = Instant.parse("2026-01-15T10:00:00Z"),
    initialZone: ZoneId = ZoneOffset.UTC,
) : TimeSource {
    @Volatile
    private var current: Instant = initial

    @Volatile
    private var currentZone: ZoneId = initialZone

    override fun now(): Instant = current

    override fun zone(): ZoneId = currentZone

    /** Sets the current time. */
    fun set(instant: Instant) {
        current = instant
    }

    /** Moves the time forward (or backward with a negative [duration]). */
    fun advance(duration: Duration) {
        current = current.plus(duration)
    }

    /** Changes the device zone, as a time zone change of the system would. */
    fun setZone(zone: ZoneId) {
        currentZone = zone
    }
}
