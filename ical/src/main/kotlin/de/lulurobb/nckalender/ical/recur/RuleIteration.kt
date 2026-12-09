package de.lulurobb.nckalender.ical.recur

import de.lulurobb.nckalender.ical.value.IcsDateTime
import org.dmfs.rfc5545.DateTime
import org.dmfs.rfc5545.recur.InvalidRecurrenceRuleException
import org.dmfs.rfc5545.recur.RecurrenceRule
import java.time.Instant
import java.time.LocalDateTime

/**
 * Thin layer over lib-recur (docs/architektur.md 6.1, 6.5). All iteration runs on floating local times, so
 * the time zone logic (DST gaps and overlaps, UNTIL) stays in this module and uses `java.time`. Nothing
 * outside this file and `RecurrenceExpander` implementations touches lib-recur classes.
 */
internal object RuleIteration {

    /** A parsed RRULE: the library rule without UNTIL, and the UNTIL value read separately. */
    class ParsedRule(val rule: RecurrenceRule, val until: IcsDateTime?)

    /** Parses an RRULE value (lenient RFC 5545 mode); null if lib-recur rejects it (for example RSCALE). */
    fun parse(text: String): ParsedRule? {
        var until: IcsDateTime? = null
        val kept = ArrayList<String>()
        for (part in text.split(';')) {
            if (part.startsWith("UNTIL=", ignoreCase = true)) {
                until = IcsDateTime.parseOrNull(part.substring(6)) ?: return null
            } else if (part.isNotBlank()) {
                kept.add(part)
            }
        }
        return try {
            ParsedRule(RecurrenceRule(kept.joinToString(";"), RecurrenceRule.RfcMode.RFC5545_LAX), until)
        } catch (_: InvalidRecurrenceRuleException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * The instances of the rule as local date-times (all-day instances at 00:00), starting with [start] if it
     * matches the rule. With [fastForwardTo] instances before that local time may be skipped.
     * Instances beyond year 9999 end the iteration.
     */
    fun iterate(parsed: ParsedRule, start: LocalDateTime, allDay: Boolean, fastForwardTo: LocalDateTime?): Iterator<LocalDateTime> {
        val iterator = try {
            parsed.rule.iterator(toDateTime(start, allDay)).also {
                if (fastForwardTo != null && fastForwardTo.isAfter(start)) it.fastForward(toDateTime(fastForwardTo, allDay))
            }
        } catch (_: IllegalArgumentException) {
            // lib-recur refuses to iterate rules that can never produce an instance.
            return emptyList<LocalDateTime>().iterator()
        }
        return object : Iterator<LocalDateTime> {
            override fun hasNext(): Boolean =
                try {
                    iterator.hasNext()
                } catch (_: IllegalArgumentException) {
                    false
                }

            override fun next(): LocalDateTime {
                val dt = iterator.nextDateTime()
                return LocalDateTime.of(dt.year, dt.month + 1, dt.dayOfMonth, dt.hours, dt.minutes, dt.seconds)
            }
        }
    }

    /**
     * RFC 5545 counts DTSTART as the first occurrence even if it does not match the rule. If the rule has a
     * COUNT and [start] is not its first instance, the rule may only produce COUNT - 1 instances: the result
     * is the last allowed instance (a time before [start] if none is allowed). Null means no restriction.
     */
    fun lastAllowedInstance(parsed: ParsedRule, start: LocalDateTime, allDay: Boolean): LocalDateTime? {
        val count = parsed.rule.count ?: return null
        val all = iterate(parsed, start, allDay, null)
        if (!all.hasNext()) return null
        val first = all.next()
        if (first == start) return null
        var last = start.minusSeconds(1)
        var index = 0
        var current: LocalDateTime? = first
        while (current != null && index < count - 1) {
            last = current
            index++
            current = if (all.hasNext()) all.next() else null
        }
        return last
    }

    /** True if the instance lies after UNTIL. [instant] is the instance as point in time (used for UTC UNTIL). */
    fun isAfterUntil(until: IcsDateTime, local: LocalDateTime, instant: Instant): Boolean =
        when (until) {
            is IcsDateTime.Date -> local.toLocalDate().isAfter(until.date)
            is IcsDateTime.Floating -> local.isAfter(until.dateTime)
            is IcsDateTime.Zoned -> local.isAfter(until.dateTime)
            is IcsDateTime.Utc -> instant.isAfter(until.instant)
        }

    private fun toDateTime(local: LocalDateTime, allDay: Boolean): DateTime =
        if (allDay) {
            DateTime(local.year, local.monthValue - 1, local.dayOfMonth)
        } else {
            DateTime(local.year, local.monthValue - 1, local.dayOfMonth, local.hour, local.minute, local.second)
        }
}
