package de.lulurobb.nckalender.viewlogic.period

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A range of calendar days, [start] inclusive and [endExclusive] exclusive. */
data class DateSpan(val start: LocalDate, val endExclusive: LocalDate) {

    init {
        require(!endExclusive.isBefore(start)) { "endExclusive before start" }
    }

    val dayCount: Int get() = (endExclusive.toEpochDay() - start.toEpochDay()).toInt()

    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && date.isBefore(endExclusive)

    /** The same range as instants for the data query (9.6), midnight to midnight in [zone]. */
    fun toInstants(zone: ZoneId): Pair<Instant, Instant> =
        start.atStartOfDay(zone).toInstant() to endExclusive.atStartOfDay(zone).toInstant()
}
