package de.lulurobb.nckalender.ical.zone

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.zone.ZoneRules

/**
 * Conversion between wall clock and instant for a [ResolvedZone]: a platform zone, or the rules built from a
 * VTIMEZONE that matches no platform zone (6.3 step 3). Gap and overlap follow RFC 5545 3.3.5: a time in a gap
 * moves forward by the length of the gap, a time in an overlap takes the earlier instant.
 */
internal class ZoneConversion(val zone: ZoneId, private val rules: ZoneRules?) {

    constructor(resolved: ResolvedZone) : this(resolved.zoneId, resolved.rules)

    fun sameAs(other: ZoneConversion): Boolean = zone == other.zone && rules === other.rules

    fun instant(local: LocalDateTime): Instant {
        if (rules == null) return ZonedDateTime.ofLocal(local, zone, null).toInstant()
        val offsets = rules.getValidOffsets(local)
        return when (offsets.size) {
            1 -> local.toInstant(offsets[0])
            2 -> local.toInstant(offsets[0])
            else -> {
                val transition = rules.getTransition(local)
                local.plus(transition.duration).toInstant(transition.offsetAfter)
            }
        }
    }

    fun local(instant: Instant): LocalDateTime =
        if (rules == null) LocalDateTime.ofInstant(instant, zone) else LocalDateTime.ofInstant(instant, rules.getOffset(instant))

    /** Start (wall clock) plus whole days on the wall clock plus exact seconds, as instant. */
    fun endInstant(start: LocalDateTime, days: Long, seconds: Long): Instant =
        if (rules == null) {
            ZonedDateTime.ofLocal(start, zone, null).plusDays(days).plusSeconds(seconds).toInstant()
        } else {
            instant(start.plusDays(days)).plusSeconds(seconds)
        }

    companion object {
        val UTC = ZoneConversion(ZoneOffset.UTC, null)
    }
}
