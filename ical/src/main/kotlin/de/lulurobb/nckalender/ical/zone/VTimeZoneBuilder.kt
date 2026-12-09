package de.lulurobb.nckalender.ical.zone

import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.value.IcsUtcOffset
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Builds the VTIMEZONE component for a platform zone (TE-12, docs/architektur.md 6.3 and 6.10).
 *
 * - Zones without offset changes get a STANDARD observance only.
 * - Zones with two regular changes per year get a DAYLIGHT and a STANDARD observance with a yearly RRULE
 *   (for example `FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU`), starting in 1970.
 * - Everything else (irregular zones) gets one observance per change of the reference year, without RRULE.
 *
 * Irregular zones get observances for the reference year (and its neighbours) only; the component then holds
 * the zone correctly for these years, not for others (AP-07 review 13). A fixed UTC offset ([ZoneOffset]) has no
 * TZID and is refused: callers write such times as UTC (`NewEventBuilder`, the editor).
 *
 * The result is checked against the platform rules of the reference year and its neighbours, so the
 * component always reproduces the zone for these years; if the yearly pattern does not, the explicit form is used.
 */
object VTimeZoneBuilder {

    /** Builds the VTIMEZONE for [zone] as valid around [referenceYear] (normally the year of the event). */
    fun build(zone: ZoneId, referenceYear: Int): IcsComponent {
        require(zone !is ZoneOffset) { "A fixed offset has no TZID; write the time as UTC" }
        val rules = zone.rules
        val from = yearStart(referenceYear)
        val to = yearStart(referenceYear + 1)
        val actual = VTimeZoneReader.transitions(rules, from, to)

        val component = IcsComponent("VTIMEZONE")
        component.addProperty(IcsProperty("TZID", value = zone.id))

        if (actual.isEmpty()) {
            val offset = rules.getOffset(from.plusSeconds((to.epochSecond - from.epochSecond) / 2))
            component.children.add(observance("STANDARD", LocalDateTime.of(1970, 1, 1, 0, 0), offset, offset, null))
            return component
        }

        if (actual.size == 2) {
            val yearly = yearlyObservances(zone, actual)
            if (yearly != null && reproduces(zone, yearly, referenceYear)) {
                yearly.forEach { component.children.add(it) }
                return component
            }
        }

        for (transition in actual) {
            val daylight = rules.isDaylightSavings(transition.instant)
            val local = LocalDateTime.ofInstant(transition.instant, transition.before)
            component.children.add(
                observance(if (daylight) "DAYLIGHT" else "STANDARD", local, transition.before, transition.after, null),
            )
        }
        return component
    }

    private fun yearlyObservances(zone: ZoneId, actual: List<OffsetTransition>): List<IcsComponent>? {
        val rules = zone.rules
        return actual.map { transition ->
            val local = LocalDateTime.ofInstant(transition.instant, transition.before)
            val dayOfWeek = local.dayOfWeek
            val last = local.dayOfMonth + 7 > local.toLocalDate().lengthOfMonth()
            val ordinal = if (last) -1 else (local.dayOfMonth - 1) / 7 + 1
            val rule = "FREQ=YEARLY;BYMONTH=${local.monthValue};BYDAY=${if (last) "-1" else ordinal.toString()}${dayCode(dayOfWeek)}"
            val first = LocalDate.of(1970, local.monthValue, 1).with(
                if (last) TemporalAdjusters.lastInMonth(dayOfWeek) else TemporalAdjusters.dayOfWeekInMonth(ordinal, dayOfWeek),
            )
            val daylight = rules.isDaylightSavings(transition.instant)
            observance(if (daylight) "DAYLIGHT" else "STANDARD", first.atTime(local.toLocalTime()), transition.before, transition.after, rule)
        }
    }

    /** True if the observances give the same offset changes as the platform zone in the year and its neighbours. */
    private fun reproduces(zone: ZoneId, components: List<IcsComponent>, referenceYear: Int): Boolean {
        val vtimezone = IcsComponent("VTIMEZONE", components.toMutableList())
        val observances = VTimeZoneReader.observances(vtimezone)
        return (referenceYear - 1..referenceYear + 1).all { year ->
            val from = yearStart(year)
            val to = yearStart(year + 1)
            VTimeZoneReader.transitions(observances, from, to) == VTimeZoneReader.transitions(zone.rules, from, to)
        }
    }

    private fun observance(
        name: String,
        start: LocalDateTime,
        from: ZoneOffset,
        to: ZoneOffset,
        rrule: String?,
    ): IcsComponent {
        val component = IcsComponent(name)
        component.addProperty(IcsProperty("TZOFFSETFROM", value = IcsUtcOffset.format(from)))
        component.addProperty(IcsProperty("TZOFFSETTO", value = IcsUtcOffset.format(to)))
        component.addProperty(IcsProperty("DTSTART", value = formatLocal(start)))
        if (rrule != null) component.addProperty(IcsProperty("RRULE", value = rrule))
        return component
    }

    private fun formatLocal(local: LocalDateTime): String =
        String.format(
            Locale.ROOT, "%04d%02d%02dT%02d%02d%02d",
            local.year, local.monthValue, local.dayOfMonth, local.hour, local.minute, local.second,
        )

    private fun dayCode(day: DayOfWeek): String = day.name.substring(0, 2)

    private fun yearStart(year: Int) = ZonedDateTime.of(year, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant()
}
