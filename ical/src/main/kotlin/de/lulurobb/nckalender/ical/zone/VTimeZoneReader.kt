package de.lulurobb.nckalender.ical.zone

import de.lulurobb.nckalender.ical.recur.RuleIteration
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.value.IcsUtcOffset
import de.lulurobb.nckalender.ical.value.IcsValueException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.zone.ZoneRules

/** One STANDARD or DAYLIGHT observance of a VTIMEZONE. */
internal class Observance(
    val isDaylight: Boolean,
    /** Local time (in the offset before the change) of the first onset. */
    val start: LocalDateTime,
    val offsetFrom: ZoneOffset,
    val offsetTo: ZoneOffset,
    val rrule: String?,
    val rdates: List<LocalDateTime>,
)

/** A change of the UTC offset. */
internal data class OffsetTransition(val instant: Instant, val before: ZoneOffset, val after: ZoneOffset)

/** Reads a VTIMEZONE component into observances and computes its transitions (TE-12, 6.3 step 3). */
internal object VTimeZoneReader {

    /** The VTIMEZONE of the document whose TZID equals [tzid] (spaces and quotes around it are ignored). */
    fun find(document: IcsDocument, tzid: String): IcsComponent? {
        val wanted = TimeZoneResolver.clean(tzid)
        return document.root.components("VTIMEZONE").firstOrNull {
            TimeZoneResolver.clean(it.property("TZID")?.value.orEmpty()) == wanted
        }
    }

    /** Observances with readable start and offsets; unreadable ones are skipped. */
    fun observances(vtimezone: IcsComponent): List<Observance> =
        vtimezone.components().filter { it.name == "STANDARD" || it.name == "DAYLIGHT" }.mapNotNull { child ->
            try {
                val start = IcsDateTime.parse(child.property("DTSTART")?.value ?: return@mapNotNull null)
                val startLocal = when (start) {
                    is IcsDateTime.Floating -> start.dateTime
                    is IcsDateTime.Zoned -> start.dateTime
                    is IcsDateTime.Date -> start.date.atStartOfDay()
                    is IcsDateTime.Utc -> LocalDateTime.ofInstant(start.instant, ZoneOffset.UTC)
                }
                Observance(
                    isDaylight = child.name == "DAYLIGHT",
                    start = startLocal,
                    offsetFrom = IcsUtcOffset.parse(child.property("TZOFFSETFROM")?.value ?: return@mapNotNull null),
                    offsetTo = IcsUtcOffset.parse(child.property("TZOFFSETTO")?.value ?: return@mapNotNull null),
                    rrule = child.property("RRULE")?.value,
                    rdates = child.properties("RDATE").flatMap { IcsDateTime.parseList(it.value) }.map {
                        when (it) {
                            is IcsDateTime.Floating -> it.dateTime
                            is IcsDateTime.Zoned -> it.dateTime
                            is IcsDateTime.Date -> it.date.atStartOfDay()
                            is IcsDateTime.Utc -> LocalDateTime.ofInstant(it.instant, ZoneOffset.UTC)
                        }
                    },
                )
            } catch (_: IcsValueException) {
                null
            }
        }

    /** The offset to use when no platform zone matches: TZOFFSETTO of the latest STANDARD, else of any observance. */
    fun standardOffset(observances: List<Observance>): ZoneOffset {
        val standard = observances.filter { !it.isDaylight }.ifEmpty { observances }
        return standard.maxByOrNull { it.start }!!.offsetTo
    }

    /** All offset changes with an instant in [from, to), sorted. Observances that change nothing are skipped. */
    fun transitions(observances: List<Observance>, from: Instant, to: Instant): List<OffsetTransition> {
        val result = HashSet<OffsetTransition>()
        for (observance in observances) {
            if (observance.offsetFrom == observance.offsetTo) continue
            fun add(local: LocalDateTime) {
                val instant = local.toInstant(observance.offsetFrom)
                if (instant >= from && instant < to) result.add(OffsetTransition(instant, observance.offsetFrom, observance.offsetTo))
            }
            add(observance.start)
            observance.rdates.forEach(::add)
            val parsed = observance.rrule?.let { RuleIteration.parse(it) } ?: continue
            // Local time of the earliest instant that could still be in the range, with a margin of two days.
            val lowerLocal = LocalDateTime.ofInstant(from.minusSeconds(2 * 86_400), observance.offsetFrom)
            val iterator = RuleIteration.iterate(parsed, observance.start, allDay = false, fastForwardTo = lowerLocal)
            var steps = 0
            while (iterator.hasNext() && steps++ < 10_000) {
                val local = iterator.next()
                val instant = local.toInstant(observance.offsetFrom)
                if (instant >= to) break
                val until = parsed.until
                if (until != null && RuleIteration.isAfterUntil(until, local, instant)) break
                add(local)
            }
        }
        return result.sortedBy { it.instant }
    }

    /** The offset changes of a platform zone with an instant in [from, to). */
    fun transitions(rules: ZoneRules, from: Instant, to: Instant): List<OffsetTransition> {
        val result = ArrayList<OffsetTransition>()
        var next = rules.nextTransition(from.minusSeconds(1))
        while (next != null && next.instant < to) {
            result.add(OffsetTransition(next.instant, next.offsetBefore, next.offsetAfter))
            next = rules.nextTransition(next.instant)
        }
        return result
    }
}
