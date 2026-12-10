package de.lulurobb.nckalender.ical.recur

import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.zone.Budget
import org.dmfs.rfc5545.DateTime
import org.dmfs.rfc5545.recur.InvalidRecurrenceRuleException
import org.dmfs.rfc5545.recur.RecurrenceRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Thin layer over lib-recur (docs/architektur.md 6.1, 6.5). All iteration runs on floating local times, so
 * the time zone logic (DST gaps and overlaps, UNTIL) stays in this module and uses `java.time`. Nothing
 * outside this file and `RecurrenceExpander` implementations touches lib-recur classes.
 *
 * Hostile or broken rules must not hang or throw (review AP-07): an INTERVAL above [MAX_INTERVAL] makes the
 * rule invalid, every call into lib-recur is guarded (any `RuntimeException` ends the iteration and sets
 * [RuleIterator.failed]), and every loop in this module has a step cap.
 */
internal object RuleIteration {

    /** Largest INTERVAL that is accepted; a larger one makes the rule invalid (it would only stall lib-recur). */
    const val MAX_INTERVAL = 9_999

    /** Step cap for loops that walk the instances of one rule. */
    const val MAX_STEPS = 200_000

    /** The last year that is iterated; lib-recur wraps around after it instead of ending. */
    private const val LAST_YEAR = 9999

    /**
     * A parsed RRULE: the library rule without UNTIL, and the UNTIL value read separately.
     * [pureSubDaily] is true for an HOURLY, MINUTELY or SECONDLY rule without any BY part: such a rule steps in
     * absolute time (review AP-07 finding 3), so it is iterated on UTC and not on the wall clock of a zone with DST.
     */
    class ParsedRule(val rule: RecurrenceRule, val until: IcsDateTime?, val pureSubDaily: Boolean)

    /** Parses an RRULE value (lenient RFC 5545 mode); null if lib-recur rejects it (for example RSCALE) or INTERVAL is too large. */
    fun parse(text: String): ParsedRule? {
        var until: IcsDateTime? = null
        val kept = ArrayList<String>()
        var freq: String? = null
        var onlyBasicParts = true
        for (part in text.split(';')) {
            if (part.isBlank()) continue
            val name = part.substringBefore('=').trim().uppercase()
            val value = part.substringAfter('=', "").trim()
            when (name) {
                "UNTIL" -> {
                    until = IcsDateTime.parseOrNull(value) ?: return null
                    continue
                }
                "INTERVAL" -> if ((value.toIntOrNull() ?: Int.MAX_VALUE) > MAX_INTERVAL) return null
                "FREQ" -> freq = value.uppercase()
                "COUNT", "WKST" -> Unit
                else -> onlyBasicParts = false
            }
            kept.add(part)
        }
        return try {
            val rule = RecurrenceRule(kept.joinToString(";"), RecurrenceRule.RfcMode.RFC5545_LAX)
            ParsedRule(rule, until, onlyBasicParts && freq in setOf("HOURLY", "MINUTELY", "SECONDLY"))
        } catch (_: InvalidRecurrenceRuleException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /**
     * The instances of a rule as local date-times, strictly increasing within one iteration. It ends at the
     * end of the rule, after the year 9999 (lib-recur would wrap around), and when lib-recur fails; [failed]
     * tells the last case apart.
     */
    class RuleIterator internal constructor(private val supplier: () -> DateTime?) : Iterator<LocalDateTime> {
        /** True if lib-recur threw: the rule could not be iterated (treat as invalid rule). */
        var failed: Boolean = false
            private set

        private var buffer: LocalDateTime? = null
        private var finished = false
        private var lastYear = Int.MIN_VALUE

        override fun hasNext(): Boolean {
            if (buffer != null) return true
            if (finished) return false
            val dt = try {
                supplier()
            } catch (_: RuntimeException) {
                failed = true
                null
            }
            if (dt == null || dt.year > LAST_YEAR || dt.year < lastYear) {
                finished = true
                return false
            }
            lastYear = dt.year
            buffer = try {
                LocalDateTime.of(dt.year, dt.month + 1, dt.dayOfMonth, dt.hours, dt.minutes, dt.seconds)
            } catch (_: RuntimeException) {
                failed = true
                finished = true
                return false
            }
            return true
        }

        override fun next(): LocalDateTime {
            if (!hasNext()) throw NoSuchElementException()
            val value = buffer!!
            buffer = null
            return value
        }
    }

    /**
     * The instances of the rule as local date-times (all-day instances at 00:00), starting with [start] if it
     * matches the rule. With [fastForwardTo] instances before that local time may be skipped.
     */
    fun iterate(parsed: ParsedRule, start: LocalDateTime, allDay: Boolean, fastForwardTo: LocalDateTime?): RuleIterator {
        val source = try {
            parsed.rule.iterator(toDateTime(start, allDay)).also {
                if (fastForwardTo != null && fastForwardTo.isAfter(start)) it.fastForward(toDateTime(fastForwardTo, allDay))
            }
        } catch (_: IllegalArgumentException) {
            // lib-recur refuses to iterate rules that can never produce an instance.
            return RuleIterator { null }
        } catch (_: RuntimeException) {
            return RuleIterator { throw IllegalStateException("lib-recur failed") }
        }
        return RuleIterator {
            try {
                if (source.hasNext()) source.nextDateTime() else null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }

    /**
     * RFC 5545 counts DTSTART as the first occurrence even if it does not match the rule. If the rule has a
     * COUNT and [start] is not its first instance, the rule may only produce COUNT - 1 instances: the result
     * is the last allowed instance (a time before [start] if none is allowed). Null means no restriction, also
     * if COUNT is so large that it cannot be reached within [MAX_STEPS] instances.
     */
    fun lastAllowedInstance(parsed: ParsedRule, start: LocalDateTime, allDay: Boolean, budget: Budget? = null): LocalDateTime? {
        val count = parsed.rule.count ?: return null
        val all = iterate(parsed, start, allDay, null)
        if (!all.hasNext()) return null
        val first = all.next()
        if (first == start) return null
        if (count - 1L > MAX_STEPS) return null
        var last = start.minusSeconds(1)
        var index = 0
        var current: LocalDateTime? = first
        var steps = 0
        while (current != null && index < count - 1 && steps++ < MAX_STEPS) {
            if (budget != null && budget.expired()) return null
            last = current
            index++
            current = if (all.hasNext()) all.next() else null
        }
        return last
    }

    /**
     * True if the instance lies after UNTIL. [instant] is the instance as point in time (used for UTC UNTIL).
     * For an all-day series ([allDay]) a UTC UNTIL counts by its date in UTC, not in the device zone (AP-07 review 12).
     */
    fun isAfterUntil(until: IcsDateTime, local: LocalDateTime, instant: Instant, allDay: Boolean = false): Boolean =
        when (until) {
            is IcsDateTime.Date -> local.toLocalDate().isAfter(until.date)
            is IcsDateTime.Floating -> local.isAfter(until.dateTime)
            is IcsDateTime.Zoned -> local.isAfter(until.dateTime)
            is IcsDateTime.Utc ->
                if (allDay) local.toLocalDate().isAfter(until.instant.atZone(ZoneOffset.UTC).toLocalDate()) else instant.isAfter(until.instant)
        }

    private fun toDateTime(local: LocalDateTime, allDay: Boolean): DateTime =
        if (allDay) {
            DateTime(local.year, local.monthValue - 1, local.dayOfMonth)
        } else {
            DateTime(local.year, local.monthValue - 1, local.dayOfMonth, local.hour, local.minute, local.second)
        }
}
