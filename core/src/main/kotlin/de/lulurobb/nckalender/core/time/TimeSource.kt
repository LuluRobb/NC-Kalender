package de.lulurobb.nckalender.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The only way :core reads the current time and the device zone. Code never calls `Instant.now()` or
 * `ZoneId.systemDefault()` itself, so reminders, expansion windows and the queue can be tested with
 * [MutableClock] (SY-03, ER-03, 5.3).
 */
interface TimeSource {
    /** The current point in time. */
    fun now(): Instant

    /** The current zone of the device. It can change while the app runs (5.3 rule 4, ER-05). */
    fun zone(): ZoneId
}

/** Current time in epoch milliseconds, the form all database columns use (5.1). */
fun TimeSource.nowMillis(): Long = now().toEpochMilli()

/** Today's date in the current device zone. */
fun TimeSource.today(): LocalDate = LocalDate.ofInstant(now(), zone())

/** The real clock and zone of the device. */
class SystemTimeSource : TimeSource {
    override fun now(): Instant = Instant.now()

    override fun zone(): ZoneId = ZoneId.systemDefault()
}
