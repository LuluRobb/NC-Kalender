package de.lulurobb.nckalender.state

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Clock and time zone for mapping instants to the local time of the UI (9.1). The zone is read on every use,
 * because the system zone can change while the app runs. Both parts are replaced in tests (`MutableClock`).
 */
class TimeSource(
    private val clock: Clock = Clock.systemUTC(),
    private val zoneOf: () -> ZoneId = { ZoneId.systemDefault() },
) {
    val zone: ZoneId get() = zoneOf()

    fun now(): Instant = clock.instant()

    /** [instant] as local date and time in the current zone. */
    fun local(instant: Instant): LocalDateTime = LocalDateTime.ofInstant(instant, zone)

    fun localNow(): LocalDateTime = local(now())

    fun today(): LocalDate = localNow().toLocalDate()
}
