package de.lulurobb.nckalender.ical.recur

import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.value.IcsDuration
import de.lulurobb.nckalender.ical.value.IcsPeriod
import de.lulurobb.nckalender.ical.value.IcsValueException
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.model.EventTime
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/**
 * [RecurrenceExpander] on top of lib-recur (docs/architektur.md 6.5, WH-01 to WH-07).
 *
 * lib-recur only produces the instances of one RRULE as floating local times. Everything else is done here
 * with `java.time`:
 *
 * - zone handling: a local time in a DST gap moves forward by the gap, a time in an overlap uses the earlier
 *   offset (RFC 5545 3.3.5); series in a zone keep their wall clock time over DST changes, series in UTC keep
 *   the UTC time, floating series keep the local time in the device zone (TE-12)
 * - UNTIL in any form (date, floating, UTC) and EXDATE in any form, normalized to the form of DTSTART
 * - RDATE (also as period), several RRULE lines (united), the always-present DTSTART instance
 * - overrides by RECURRENCE-ID, cancelled overrides (hidden), overrides without a regular instance (shown),
 *   `RECURRENCE-ID;RANGE=THISANDFUTURE` (shift and duration apply to all following instances)
 *
 * @param maxOccurrences safety limit of generated instances per expansion (default 5000, 6.5 step 3)
 */
class LibRecurExpander(
    private val resolver: TimeZoneResolver,
    private val maxOccurrences: Int = DEFAULT_MAX_OCCURRENCES,
) : RecurrenceExpander {

    override fun expand(source: RecurringEvent, window: TimeWindow, deviceZone: ZoneId): Expansion =
        Run(source, window, deviceZone).expand()

    /** Duration of an event: whole calendar days (wall clock) plus exact seconds, never negative. */
    private class Dur(val days: Long, val seconds: Long) {
        val approximateSeconds: Long get() = days * 86_400 + seconds
    }

    private enum class Kind { DATE, FLOATING, UTC, ZONED }

    /** The form of a DTSTART: how local times map to instants and how keys are written. */
    private class Basis(val kind: Kind, val conversionZone: ZoneId, val zoneIdText: String?) {
        fun instant(local: LocalDateTime): Instant = ZonedDateTime.ofLocal(local, conversionZone, null).toInstant()

        fun key(local: LocalDateTime): String =
            when (kind) {
                Kind.DATE -> formatDate(local)
                Kind.UTC -> formatDateTime(local) + "Z"
                else -> formatDateTime(local)
            }
    }

    private class Spec(val basis: Basis, val startLocal: LocalDateTime, val duration: Dur)

    private class Seed(val local: LocalDateTime, val duration: Dur?)

    private class Override(
        val component: IcsComponent,
        val key: String,
        val ridLocal: LocalDateTime,
        val range: Boolean,
        val spec: Spec,
        val cancelled: Boolean,
    )

    private inner class Run(val source: RecurringEvent, val window: TimeWindow, val deviceZone: ZoneId) {

        var truncated = false
        var invalidRule = false

        fun expand(): Expansion {
            val master = source.master
            val masterSpec = specOf(master, null) ?: return Expansion(emptyList())
            val basis = masterSpec.basis
            val rules = master.properties("RRULE")
            val recurring = rules.isNotEmpty() || master.properties("RDATE").isNotEmpty()

            val overrides = readOverrides(basis, masterSpec)
            val overrideKeys = overrides.mapTo(HashSet()) { it.key }
            val rangeOverrides = overrides.filter { it.range }.sortedBy { it.ridLocal }

            val result = ArrayList<OccurrenceSpec>()
            if (!recurring) {
                result.add(OccurrenceSpec("", timeOf(masterSpec.startLocal, basis, masterSpec.duration), master, false))
            } else {
                for ((key, seed) in seeds(rules, masterSpec, rangeOverrides)) {
                    if (key in overrideKeys) continue
                    val range = rangeOverrides.lastOrNull { !it.ridLocal.isAfter(seed.local) }
                    if (range != null) {
                        val shift = Duration.between(range.ridLocal, normalize(startOf(range.component), basis) ?: range.ridLocal)
                        result.add(
                            OccurrenceSpec(key, timeOf(seed.local.plus(shift), basis, range.spec.duration), range.component, true),
                        )
                    } else {
                        result.add(OccurrenceSpec(key, timeOf(seed.local, basis, seed.duration ?: masterSpec.duration), master, false))
                    }
                }
            }
            for (override in overrides) {
                if (override.cancelled) continue
                result.add(OccurrenceSpec(override.key, timeOf(override.spec.startLocal, override.spec.basis, override.spec.duration), override.component, true))
            }

            val inWindow = result.filter { overlaps(it.time) }
                .sortedWith(compareBy<OccurrenceSpec> { startInstant(it.time) }.thenBy { it.recurrenceKey })
            return Expansion(inWindow, truncated, invalidRule, rules.size > 1)
        }

        // ---- reading times ----

        fun startOf(component: IcsComponent): IcsDateTime? =
            component.property("DTSTART")?.let { parseOrNull { IcsDateTime.fromProperty(it) } }

        private inline fun <T> parseOrNull(block: () -> T): T? =
            try {
                block()
            } catch (_: IcsValueException) {
                null
            }

        fun basisOf(value: IcsDateTime): Basis =
            when (value) {
                is IcsDateTime.Date -> Basis(Kind.DATE, deviceZone, null)
                is IcsDateTime.Floating -> Basis(Kind.FLOATING, deviceZone, null)
                is IcsDateTime.Utc -> Basis(Kind.UTC, ZoneOffset.UTC, "UTC")
                is IcsDateTime.Zoned -> {
                    val resolved = resolver.resolve(value.tzid, source.document, value.dateTime.year, deviceZone)
                    Basis(Kind.ZONED, resolved.zoneId, resolved.zoneId.id)
                }
            }

        fun instantOf(value: IcsDateTime): Instant =
            when (value) {
                is IcsDateTime.Date -> value.date.atStartOfDay(deviceZone).toInstant()
                is IcsDateTime.Floating -> value.dateTime.atZone(deviceZone).toInstant()
                is IcsDateTime.Utc -> value.instant
                is IcsDateTime.Zoned -> basisOf(value).instant(value.dateTime)
            }

        fun localOf(value: IcsDateTime): LocalDateTime =
            when (value) {
                is IcsDateTime.Date -> value.date.atStartOfDay()
                is IcsDateTime.Floating -> value.dateTime
                is IcsDateTime.Utc -> LocalDateTime.ofInstant(value.instant, ZoneOffset.UTC)
                is IcsDateTime.Zoned -> value.dateTime
            }

        /** The value expressed as local time in the form of [basis] (the form of the master's DTSTART). */
        fun normalize(value: IcsDateTime?, basis: Basis): LocalDateTime? {
            if (value == null) return null
            return when (basis.kind) {
                Kind.DATE -> when (value) {
                    is IcsDateTime.Utc -> LocalDateTime.ofInstant(value.instant, deviceZone).toLocalDate().atStartOfDay()
                    else -> localOf(value).toLocalDate().atStartOfDay()
                }
                Kind.FLOATING -> when (value) {
                    is IcsDateTime.Floating, is IcsDateTime.Date -> localOf(value)
                    else -> LocalDateTime.ofInstant(instantOf(value), deviceZone)
                }
                Kind.UTC, Kind.ZONED -> when (value) {
                    is IcsDateTime.Floating, is IcsDateTime.Date -> localOf(value)
                    else -> LocalDateTime.ofInstant(instantOf(value), basis.conversionZone)
                }
            }
        }

        /** Start, form and duration of a VEVENT. [fallback] and [fallbackDuration] are used if DTSTART or the end is missing. */
        fun specOf(component: IcsComponent, fallback: Pair<Basis, LocalDateTime>?, fallbackDuration: Dur? = null): Spec? {
            val start = startOf(component)
            val basis: Basis
            val startLocal: LocalDateTime
            if (start == null) {
                if (fallback == null) return null
                basis = fallback.first
                startLocal = fallback.second
            } else {
                basis = basisOf(start)
                startLocal = localOf(start)
            }
            val duration = durationOf(component, start, basis, startLocal) ?: fallbackDuration ?: defaultDuration(basis)
            return Spec(basis, startLocal, duration)
        }

        fun defaultDuration(basis: Basis): Dur = if (basis.kind == Kind.DATE) Dur(1, 0) else Dur(0, 0)

        /** DTEND or DURATION of the component as duration, null if it has neither (or unreadable ones). */
        fun durationOf(component: IcsComponent, start: IcsDateTime?, basis: Basis, startLocal: LocalDateTime): Dur? {
            val endProperty = component.property("DTEND")
            if (endProperty != null) {
                val end = parseOrNull { IcsDateTime.fromProperty(endProperty) }
                if (end != null) {
                    if (basis.kind == Kind.DATE) {
                        val days = ChronoUnit.DAYS.between(startLocal.toLocalDate(), normalize(end, basis)!!.toLocalDate())
                        return Dur(maxOf(days, 1), 0)
                    }
                    val seconds = if (start is IcsDateTime.Floating && end is IcsDateTime.Floating) {
                        Duration.between(startLocal, end.dateTime).seconds
                    } else {
                        Duration.between(basis.instant(startLocal), instantOf(end)).seconds
                    }
                    return Dur(0, maxOf(seconds, 0))
                }
            }
            val durationProperty = component.property("DURATION") ?: return null
            val duration = IcsDuration.parseOrNull(durationProperty.value) ?: return null
            if (duration.negative) return defaultDuration(basis)
            return if (basis.kind == Kind.DATE) {
                Dur(maxOf(duration.calendarDays + duration.timeSeconds / 86_400, 1), 0)
            } else {
                Dur(duration.calendarDays, duration.timeSeconds)
            }
        }

        fun timeOf(local: LocalDateTime, basis: Basis, duration: Dur): EventTime {
            if (basis.kind == Kind.DATE) {
                val day = local.toLocalDate()
                return EventTime.AllDay(day, day.plusDays(maxOf(duration.days, 1) - 1))
            }
            val startZoned = ZonedDateTime.ofLocal(local, basis.conversionZone, null)
            val end = if (basis.kind == Kind.FLOATING) {
                basis.instant(local.plusDays(duration.days).plusSeconds(duration.seconds))
            } else {
                startZoned.plusDays(duration.days).plusSeconds(duration.seconds).toInstant()
            }
            return EventTime.Timed(startZoned.toInstant(), end, basis.zoneIdText)
        }

        fun startInstant(time: EventTime): Instant =
            when (time) {
                is EventTime.AllDay -> time.start.atStartOfDay(deviceZone).toInstant()
                is EventTime.Timed -> time.start
            }

        fun overlaps(time: EventTime): Boolean {
            val start = startInstant(time)
            val end = when (time) {
                is EventTime.AllDay -> time.endInclusive.plusDays(1).atStartOfDay(deviceZone).toInstant()
                is EventTime.Timed -> time.end
            }
            return if (end == start) !start.isBefore(window.start) && start.isBefore(window.end)
            else start.isBefore(window.end) && end.isAfter(window.start)
        }

        // ---- overrides ----

        fun readOverrides(basis: Basis, masterSpec: Spec): List<Override> =
            source.overrides.mapNotNull { component ->
                val ridProperty = component.property("RECURRENCE-ID") ?: return@mapNotNull null
                val rid = parseOrNull { IcsDateTime.fromProperty(ridProperty) } ?: return@mapNotNull null
                val ridLocal = normalize(rid, basis) ?: return@mapNotNull null
                val spec = specOf(component, basis to ridLocal, masterSpec.duration) ?: return@mapNotNull null
                Override(
                    component = component,
                    key = basis.key(ridLocal),
                    ridLocal = ridLocal,
                    range = ridProperty.paramValue("RANGE").equals("THISANDFUTURE", ignoreCase = true),
                    spec = spec,
                    cancelled = component.property("STATUS")?.value?.trim().equals("CANCELLED", ignoreCase = true),
                )
            }

        // ---- instances ----

        /** All regular instances (rule, RDATE, DTSTART) by key, minus EXDATE; may reach beyond the window. */
        fun seeds(rules: List<IcsProperty>, masterSpec: Spec, rangeOverrides: List<Override>): Map<String, Seed> {
            val basis = masterSpec.basis
            val master = source.master
            val found = java.util.TreeMap<LocalDateTime, Pair<String, Seed>>()
            fun put(seed: Seed) {
                found.putIfAbsent(seed.local, basis.key(seed.local) to seed)
            }
            put(Seed(masterSpec.startLocal, null))

            for (property in master.properties("RDATE")) {
                val tzid = property.paramValue("TZID")?.trim()
                val isPeriod = property.paramValue("VALUE").equals("PERIOD", ignoreCase = true)
                try {
                    if (isPeriod) {
                        for (period in IcsPeriod.parseList(property.value, tzid)) {
                            val local = normalize(period.start, basis) ?: continue
                            val end = period.end
                            val explicit = period.duration
                            val duration = when {
                                explicit != null -> Dur(explicit.calendarDays, explicit.timeSeconds)
                                end != null -> Dur(0, maxOf(Duration.between(instantOf(period.start), instantOf(end)).seconds, 0))
                                else -> null
                            }
                            put(Seed(local, duration))
                        }
                    } else {
                        for (value in IcsDateTime.listFromProperty(property)) {
                            put(Seed(normalize(value, basis) ?: continue, null))
                        }
                    }
                } catch (_: IcsValueException) {
                    // An unreadable RDATE is ignored; the property itself stays in the text tree.
                }
            }

            // Bounds for the rule iteration: a margin for duration, moved overrides and zone differences.
            val shiftPad = rangeOverrides.maxOfOrNull {
                abs(Duration.between(it.ridLocal, normalize(startOf(it.component), basis) ?: it.ridLocal).seconds) + it.spec.duration.approximateSeconds
            } ?: 0
            val pad = masterSpec.duration.approximateSeconds + shiftPad + 2 * 86_400
            val lower = window.start.minusSeconds(pad)
            val upper = window.end.plusSeconds(pad)
            val lowerLocal = LocalDateTime.ofInstant(lower, basis.conversionZone)

            for (rule in rules) {
                val parsed = RuleIteration.parse(rule.value)
                if (parsed == null) {
                    invalidRule = true
                    continue
                }
                val allDay = basis.kind == Kind.DATE
                val lastAllowed = RuleIteration.lastAllowedInstance(parsed, masterSpec.startLocal, allDay)
                val iterator = RuleIteration.iterate(parsed, masterSpec.startLocal, allDay, lowerLocal)
                var steps = 0
                var generated = 0
                while (iterator.hasNext()) {
                    if (steps++ >= MAX_STEPS || generated >= maxOccurrences) {
                        truncated = true
                        break
                    }
                    val local = iterator.next()
                    if (lastAllowed != null && local.isAfter(lastAllowed)) break
                    val instant = basis.instant(local)
                    if (!instant.isBefore(upper)) break
                    val until = parsed.until
                    if (until != null && RuleIteration.isAfterUntil(until, local, instant)) break
                    generated++
                    put(Seed(local, null))
                }
            }

            val excludedKeys = HashSet<String>()
            val excludedDays = HashSet<LocalDate>()
            for (property in master.properties("EXDATE")) {
                val values = try {
                    IcsDateTime.listFromProperty(property)
                } catch (_: IcsValueException) {
                    continue
                }
                for (value in values) {
                    if (value is IcsDateTime.Date && basis.kind != Kind.DATE) {
                        excludedDays.add(value.date)
                    } else {
                        normalize(value, basis)?.let { excludedKeys.add(basis.key(it)) }
                    }
                }
            }
            val result = LinkedHashMap<String, Seed>()
            for ((_, entry) in found) {
                val (key, seed) = entry
                if (key in excludedKeys || (basis.kind != Kind.DATE && seed.local.toLocalDate() in excludedDays)) continue
                result[key] = seed
            }
            return result
        }
    }

    companion object {
        /** Safety limit from 6.5 step 3. */
        const val DEFAULT_MAX_OCCURRENCES = 5000

        /** Hard limit of iteration steps per rule, protects against rules that never match. */
        private const val MAX_STEPS = 200_000

        private fun formatDate(local: LocalDateTime): String =
            String.format(Locale.ROOT, "%04d%02d%02d", local.year, local.monthValue, local.dayOfMonth)

        private fun formatDateTime(local: LocalDateTime): String =
            formatDate(local) + String.format(Locale.ROOT, "T%02d%02d%02d", local.hour, local.minute, local.second)
    }
}
