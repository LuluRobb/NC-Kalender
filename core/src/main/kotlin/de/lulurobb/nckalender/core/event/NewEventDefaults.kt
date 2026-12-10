package de.lulurobb.nckalender.core.event

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Defaults for the start of a new event, shared by the plus button and "add to calendar" from other apps (GE-08, IM-03). */
object NewEventDefaults {

    /** The next full hour after [now] in [zone] (GE-08): 10:00 gives 11:00, 10:20 gives 11:00. */
    fun nextFullHour(now: Instant, zone: ZoneId): LocalDateTime =
        LocalDateTime.ofInstant(now, zone).truncatedTo(ChronoUnit.HOURS).plusHours(1)
}
