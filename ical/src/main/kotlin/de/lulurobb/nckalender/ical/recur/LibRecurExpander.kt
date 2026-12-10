package de.lulurobb.nckalender.ical.recur

import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.value.IcsDuration
import de.lulurobb.nckalender.ical.value.IcsPeriod
import de.lulurobb.nckalender.ical.value.IcsValueException
import de.lulurobb.nckalender.ical.zone.Budget
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.ZoneConversion
import de.lulurobb.nckalender.model.EventTime
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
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
 * Durations: a later occurrence has the exact elapsed duration of the first one in days of the wall clock plus
 * exact seconds, as RFC 5545 3.3.6 says. Example: a first occurrence that spans a DST change (Sat 22:00 to
 * Sun 06:00 on the night the clocks go forward is 7 hours long, not 8) gives a 7-hour duration for all later
 * occurrences too, also those that do not span a change. This is deliberate (AP-07 review 9).
 *
 * Sub-daily rules without BY parts (HOURLY, MINUTELY, SECONDLY) in a zone with DST step in absolute time: the
 * instances in a DST gap are not doubled. An instance in the hour that exists twice gets the same recurrence
 * key as the first one and is dropped (a key names one occurrence).
 *
 * Hostile input does not hang or throw: INTERVAL above 9999 makes the rule invalid, lib-recur failures end the
 * iteration as invalid rule, loops have step caps, and one expansion has a time budget ([Expansion.timedOut]).
 *
 * @param maxOccurrences safety limit of instances that overlap the window (default 5000, 6.5 step 3)
 * @param nanoClock monotonic time source for the budget
 * @param budgetNanos time one expansion may take
 */
class LibRecurExpander(
    private val resolver: TimeZoneResolver,
    private val maxOccurrences: Int = DEFAULT_MAX_OCCURRENCES,
    private val nanoClock: () -> Long = System::nanoTime,
    private val budgetNanos: Long = DEFAULT_BUDGET_NANOS,
) : RecurrenceExpander {

    override fun expand(source: RecurringEvent, window: TimeWindow, deviceZone: ZoneId): Expansion =
        Run(source, window, deviceZone).expand()

    /** Duration of an event: whole calendar days (wall clock) plus exact seconds, never negative. */
    private class Dur(val days: Long, val seconds: Long) {
        val approximateSeconds: Long get() = days * 86_400 + seconds
    }

    private enum class Kind { DATE, FLOATING, UTC, ZONED }

    /** The form of a DTSTART: how local times map to instants and how keys are written. */
    private class Basis(
        val kind: Kind,
        val conv: ZoneConversion,
        val zoneIdText: String?,
        val exact: Boolean = true,
        val tzid: String? = null,
    ) {
        fun instant(local: LocalDateTime): Instant = conv.instant(local)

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
        var timedOut = false
        var invalidRule = false
        var unreadableOverrides = 0
        private val budget = Budget(nanoClock, budgetNanos)

        fun expand(): Expansion {
            val master = source.master
            val ignoredExrule = master.property("EXRULE") != null
            val masterSpec = specOf(master, null)
                ?: return Expansion(emptyList(), ignoredExrule = ignoredExrule, masterStartUnreadable = true)
            val basis = masterSpec.basis
            val rules = master.properties("RRULE")
            val recurring = rules.isNotEmpty() || master.properties("RDATE").isNotEmpty()

            val overrides = readOverrides(basis, masterSpec)
            val overrideKeys = overrides.mapTo(HashSet()) { it.key }
            val rangeOverrides = overrides.filter { it.range }.sortedBy { it.ridLocal }

            val result = ArrayList<OccurrenceSpec>()
            if (!recurring) {
                result.add(spec("", timeOf(masterSpec.startLocal, basis, masterSpec.duration), master, false, basis))
            } else {
                for ((key, seed) in seeds(rules, masterSpec, rangeOverrides)) {
                    if (key in overrideKeys) continue
                    val range = rangeOverrides.lastOrNull { !it.ridLocal.isAfter(seed.local) }
                    if (range != null) {
                        // A cancelled THISANDFUTURE override removes this and all following instances.
                        if (range.cancelled) continue
                        val shift = Duration.between(range.ridLocal, normalize(startOf(range.component), basis) ?: range.ridLocal)
                        result.add(
                            spec(key, timeOf(seed.local.plus(shift), basis, range.spec.duration), range.component, false, basis, rangeShifted = true),
                        )
                    } else {
                        result.add(spec(key, timeOf(seed.local, basis, seed.duration ?: masterSpec.duration), master, false, basis))
                    }
                }
            }
            for (override in overrides) {
                if (override.cancelled) continue
                result.add(spec(override.key, timeOf(override.spec.startLocal, override.spec.basis, override.spec.duration), override.component, true, override.spec.basis))
            }

            val inWindow = result.filter { overlaps(it.time) }
                .sortedWith(compareBy<OccurrenceSpec> { startInstant(it.time) }.thenBy { it.recurrenceKey })
            return Expansion(
                inWindow, truncated, invalidRule, rules.size > 1,
                timedOut = timedOut,
                ignoredExrule = ignoredExrule,
                unreadableOverrides = unreadableOverrides,
                zoneExact = basis.exact,
                tzid = basis.tzid,
            )
        }

        private fun spec(key: String, time: EventTime, component: IcsComponent, isOverride: Boolean, basis: Basis, rangeShifted: Boolean = false) =
            OccurrenceSpec(key, time, component, isOverride, rangeShifted, basis.exact, basis.tzid)

        /** True (and the result marked as cut short) if the time budget is used up. */
        fun checkBudget(): Boolean {
            if (!budget.expired()) return false
            truncated = true
            timedOut = true
            return true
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

        /** Zoned bases by TZID and year: a custom VTIMEZONE is resolved once per expansion, not once per value. */
        private val zonedBases = HashMap<Pair<String, Int>, Basis>()

        fun basisOf(value: IcsDateTime): Basis =
            when (value) {
                is IcsDateTime.Date -> Basis(Kind.DATE, ZoneConversion(deviceZone, null), null)
                is IcsDateTime.Floating -> Basis(Kind.FLOATING, ZoneConversion(deviceZone, null), null)
                is IcsDateTime.Utc -> Basis(Kind.UTC, ZoneConversion.UTC, "UTC")
                is IcsDateTime.Zoned -> zonedBases.getOrPut(value.tzid to value.dateTime.year) {
                    val resolved = resolver.resolve(value.tzid, source.document, value.dateTime.year, deviceZone)
                    Basis(Kind.ZONED, ZoneConversion(resolved), resolved.zoneId.id, resolved.exact, value.tzid.trim())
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

        /**
         * The value expressed as local time in the form of [basis] (the form of the master's DTSTART). A zoned
         * value in the zone of the master keeps its wall clock, so a time inside a DST gap still matches the
         * instance that has this wall clock (AP-07 review 4).
         */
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
                    is IcsDateTime.Zoned ->
                        if (basis.kind == Kind.ZONED && basisOf(value).conv.sameAs(basis.conv)) value.dateTime
                        else basis.conv.local(instantOf(value))
                    else -> basis.conv.local(instantOf(value))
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
            val start = basis.instant(local)
            val end = if (basis.kind == Kind.FLOATING) {
                basis.instant(local.plusDays(duration.days).plusSeconds(duration.seconds))
            } else {
                basis.conv.endInstant(local, duration.days, duration.seconds)
            }
            return EventTime.Timed(start, end, basis.zoneIdText)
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
                if (checkBudget()) return@mapNotNull null
                val ridProperty = component.property("RECURRENCE-ID")
                val rid = ridProperty?.let { parseOrNull { IcsDateTime.fromProperty(it) } }
                if (ridProperty == null || rid == null) {
                    unreadableOverrides++
                    return@mapNotNull null
                }
                // A RECURRENCE-ID that is a date on a timed series names the instance of that day: at the time of the start.
                val ridLocal = if (rid is IcsDateTime.Date && basis.kind != Kind.DATE) {
                    rid.date.atTime(masterSpec.startLocal.toLocalTime())
                } else {
                    normalize(rid, basis)!!
                }
                val spec = specOf(component, basis to ridLocal, masterSpec.duration)
                if (spec == null) {
                    unreadableOverrides++
                    return@mapNotNull null
                }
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
                if (checkBudget()) break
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
            val pad = masterSpec.duration.approximateSeconds + shiftPad + 86_400
            val lower = window.start.minusSeconds(pad)
            val upper = window.end.plusSeconds(pad)
            // Only instances that can overlap the window count against the cap, not the margin around it.
            val countLower = window.start.minusSeconds(masterSpec.duration.approximateSeconds + shiftPad)
            val countUpper = window.end.plusSeconds(shiftPad)

            for (rule in rules) {
                val parsed = RuleIteration.parse(rule.value)
                if (parsed == null) {
                    invalidRule = true
                    continue
                }
                val allDay = basis.kind == Kind.DATE
                // Sub-daily rules without BY parts step in absolute time (UTC), not on the wall clock of a zone with DST.
                val absolute = parsed.pureSubDaily && basis.kind == Kind.ZONED
                val startForRule = if (absolute) LocalDateTime.ofInstant(basis.instant(masterSpec.startLocal), ZoneOffset.UTC) else masterSpec.startLocal
                val lowerForRule = if (absolute) LocalDateTime.ofInstant(lower, ZoneOffset.UTC) else basis.conv.local(lower)
                val lastAllowed = RuleIteration.lastAllowedInstance(parsed, startForRule, allDay, budget)
                val iterator = RuleIteration.iterate(parsed, startForRule, allDay, lowerForRule)
                var steps = 0
                var generated = 0
                while (iterator.hasNext()) {
                    if (steps++ >= RuleIteration.MAX_STEPS || generated >= maxOccurrences) {
                        truncated = true
                        break
                    }
                    if (budget.expired()) {
                        truncated = true
                        timedOut = true
                        break
                    }
                    val raw = iterator.next()
                    if (lastAllowed != null && raw.isAfter(lastAllowed)) break
                    val instant = if (absolute) raw.toInstant(ZoneOffset.UTC) else basis.instant(raw)
                    val local = if (absolute) basis.conv.local(instant) else raw
                    if (!instant.isBefore(upper)) break
                    val until = parsed.until
                    if (until != null && RuleIteration.isAfterUntil(until, local, instant, allDay)) break
                    if (!instant.isBefore(countLower) && instant.isBefore(countUpper)) generated++
                    put(Seed(local, null))
                }
                if (iterator.failed) invalidRule = true
            }

            val excludedKeys = HashSet<String>()
            val excludedDays = HashSet<LocalDate>()
            for (property in master.properties("EXDATE")) {
                if (checkBudget()) break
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
        /** Safety limit from 6.5 step 3: instances that overlap the window. */
        const val DEFAULT_MAX_OCCURRENCES = 5000

        /** Time budget of one expansion (three seconds). */
        const val DEFAULT_BUDGET_NANOS = 3_000_000_000L

        private fun formatDate(local: LocalDateTime): String =
            String.format(Locale.ROOT, "%04d%02d%02d", local.year, local.monthValue, local.dayOfMonth)

        private fun formatDateTime(local: LocalDateTime): String =
            formatDate(local) + String.format(Locale.ROOT, "T%02d%02d%02d", local.hour, local.minute, local.second)
    }
}
