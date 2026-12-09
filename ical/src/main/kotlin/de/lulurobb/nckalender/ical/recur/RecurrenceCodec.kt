package de.lulurobb.nckalender.ical.recur

import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.MonthlyMode
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

/**
 * The DTSTART of a series in the two frames the recurrence codec needs.
 *
 * - [ruleLocal] is the wall clock in the frame the rule runs in: the local time of a zoned or floating
 *   start, the UTC time of a start with `Z`, midnight of an all-day date. `BYMONTHDAY` and `BYDAY` of the
 *   rule refer to this frame.
 * - [userLocal] is the wall clock the user sees: the start converted to the device zone (for all-day and
 *   floating starts the same as [ruleLocal]). The end date of a recurrence (`RecurrenceEnd.Until`) is a day in
 *   this frame.
 *
 * Both frames agree for the usual case (the event zone is the device zone). They differ for events in other
 * zones and for UTC starts near midnight; the codec then reports weekday and day-of-month dependent rules as not
 * representable instead of showing a wrong day (WH-07).
 */
class SeriesStart private constructor(
    val value: IcsDateTime,
    val ruleLocal: LocalDateTime,
    val userLocal: LocalDateTime,
    val deviceZone: ZoneId,
) {
    /** True if the series starts on an all-day date (`VALUE=DATE`). */
    val isAllDay: Boolean get() = value is IcsDateTime.Date

    /** True if the start is a point in time with a zone (a TZID or `Z`): the `UNTIL` of a rule is then in UTC. */
    val isZonedOrUtc: Boolean get() = value is IcsDateTime.Utc || value is IcsDateTime.Zoned

    companion object {

        /**
         * @param value the parsed DTSTART of the master
         * @param zone the resolved zone of a [IcsDateTime.Zoned] value (from `TimeZoneResolver`); null = [deviceZone]
         * @param deviceZone the zone the user sees times in
         */
        fun of(value: IcsDateTime, zone: ZoneId?, deviceZone: ZoneId): SeriesStart =
            when (value) {
                is IcsDateTime.Date -> value.date.atStartOfDay().let { SeriesStart(value, it, it, deviceZone) }
                is IcsDateTime.Floating -> SeriesStart(value, value.dateTime, value.dateTime, deviceZone)
                is IcsDateTime.Utc -> SeriesStart(
                    value,
                    LocalDateTime.ofInstant(value.instant, ZoneOffset.UTC),
                    LocalDateTime.ofInstant(value.instant, deviceZone),
                    deviceZone,
                )
                is IcsDateTime.Zoned -> {
                    val instant = ZonedDateTime.ofLocal(value.dateTime, zone ?: deviceZone, null).toInstant()
                    SeriesStart(value, value.dateTime, LocalDateTime.ofInstant(instant, deviceZone), deviceZone)
                }
            }
    }
}

/**
 * Maps an RRULE to the form (`RecurrenceSpec`) and back (WH-01 to WH-04, WH-07, docs/architektur.md 6.5 step 8).
 *
 * A rule is representable if it only contains
 *
 * - `FREQ` (daily, weekly, monthly, yearly), `INTERVAL` and either `COUNT` or `UNTIL`
 * - weekly: `BYDAY` with plain weekdays
 * - monthly: nothing, or `BYMONTHDAY` with the one value that is the day of the start, or `BYDAY` with one
 *   weekday and an ordinal (1 to 5, or -1 for the last)
 *
 * and the series has exactly one RRULE and no RDATE. Everything else is `RecurrenceInfo.Custom` (shown
 * correctly, changed only if the user sets the recurrence anew).
 *
 * Extensions to the wording of 6.5 that do not change the meaning of a rule: a `WKST` is ignored if it has no
 * effect (not weekly, interval 1, or Monday); a yearly rule may carry `BYMONTH` and `BYMONTHDAY` equal to the
 * month and day of the start (some programs write them); an ordinal of 5 is accepted because
 * `MonthlyMode.ByNthWeekday` allows it. [format] never writes these redundant parts.
 *
 * `RecurrenceEnd.Until` is the last day with an occurrence, as a date in the device zone ([SeriesStart.userLocal]).
 * Reading maps `UNTIL` to the last day on which an occurrence still falls before it: an `UNTIL` earlier than the
 * time of the start on its date belongs to the day before. A rule whose end date lies before the start is
 * not representable. Writing gives the end of that day (all-day: the date; floating: `T235959`; otherwise the
 * end of the day in the device zone as UTC with `Z`).
 *
 * Stateless, safe to share between threads.
 */
object RecurrenceCodec {

    private val dayCodes = mapOf(
        "MO" to DayOfWeek.MONDAY, "TU" to DayOfWeek.TUESDAY, "WE" to DayOfWeek.WEDNESDAY, "TH" to DayOfWeek.THURSDAY,
        "FR" to DayOfWeek.FRIDAY, "SA" to DayOfWeek.SATURDAY, "SU" to DayOfWeek.SUNDAY,
    )

    private val allowedParts = setOf("FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "BYMONTHDAY", "BYMONTH", "WKST")

    private val byDayToken = Regex("""([+-]?\d{1,2})?(MO|TU|WE|TH|FR|SA|SU)""")

    // ---- reading ----

    /**
     * What the master says about repetition: [RecurrenceInfo.None] without RRULE and RDATE, the form view if
     * the rule is representable, else [RecurrenceInfo.Custom] with the raw RRULE value (the first one if there are
     * several; empty if there is an RDATE but no RRULE). [start] null (DTSTART unreadable) gives Custom for every
     * recurrence.
     */
    fun read(master: IcsComponent, start: SeriesStart?): RecurrenceInfo {
        val rules = master.properties("RRULE").filter { it.value.isNotBlank() }
        val hasRdate = master.properties("RDATE").isNotEmpty()
        if (rules.isEmpty() && !hasRdate) return RecurrenceInfo.None
        if (rules.size == 1 && !hasRdate && start != null) {
            parse(rules[0].value, start)?.let { return RecurrenceInfo.Representable(it) }
        }
        return RecurrenceInfo.Custom(rules.firstOrNull()?.value.orEmpty())
    }

    /** True if the master repeats at all: it has an RRULE (not blank) or an RDATE. */
    fun isRecurring(master: IcsComponent): Boolean =
        master.properties("RRULE").any { it.value.isNotBlank() } || master.properties("RDATE").isNotEmpty()

    /** The form view of an RRULE value, or null if the rule is not representable. */
    fun parse(rule: String, start: SeriesStart): RecurrenceSpec? {
        val parts = HashMap<String, String>()
        for (raw in rule.split(';')) {
            val text = raw.trim()
            if (text.isEmpty()) continue
            val eq = text.indexOf('=')
            if (eq <= 0) return null
            val name = text.substring(0, eq).trim().uppercase(Locale.ROOT)
            if (name !in allowedParts || parts.put(name, text.substring(eq + 1).trim()) != null) return null
        }
        val frequency = when (parts["FREQ"]?.uppercase(Locale.ROOT)) {
            "DAILY" -> Frequency.DAILY
            "WEEKLY" -> Frequency.WEEKLY
            "MONTHLY" -> Frequency.MONTHLY
            "YEARLY" -> Frequency.YEARLY
            else -> return null
        }
        val interval = if ("INTERVAL" in parts) parts.getValue("INTERVAL").toIntOrNull()?.takeIf { it >= 1 } ?: return null else 1
        if ("COUNT" in parts && "UNTIL" in parts) return null
        val end = when {
            "COUNT" in parts -> RecurrenceEnd.Count(parts.getValue("COUNT").toIntOrNull()?.takeIf { it >= 1 } ?: return null)
            "UNTIL" in parts -> RecurrenceEnd.Until(untilDate(parts.getValue("UNTIL"), start) ?: return null)
            else -> RecurrenceEnd.Never
        }
        val wkst = parts["WKST"]?.uppercase(Locale.ROOT)
        if (wkst != null && wkst != "MO" && frequency == Frequency.WEEKLY && interval != 1) return null
        if (wkst != null && wkst !in dayCodes) return null

        val sameDay = start.ruleLocal.toLocalDate() == start.userLocal.toLocalDate()
        val byDay = parts["BYDAY"]?.let { parseByDay(it) ?: return null }
        val byMonthDay = parts["BYMONTHDAY"]
        val byMonth = parts["BYMONTH"]

        return when (frequency) {
            Frequency.DAILY -> {
                if (byDay != null || byMonthDay != null || byMonth != null) return null
                RecurrenceSpec(frequency, interval, end = end)
            }
            Frequency.WEEKLY -> {
                if (byMonthDay != null || byMonth != null) return null
                if (byDay == null) return RecurrenceSpec(frequency, interval, end = end)
                if (!sameDay || byDay.any { it.first != null }) return null
                RecurrenceSpec(frequency, interval, weekdays = byDay.mapTo(LinkedHashSet()) { it.second }, end = end)
            }
            Frequency.MONTHLY -> {
                if (byMonth != null || !sameDay) return null
                val mode = when {
                    byDay != null && byMonthDay != null -> return null
                    byDay != null -> {
                        val only = byDay.singleOrNull() ?: return null
                        val nth = only.first ?: return null
                        if (nth !in 1..5 && nth != -1) return null
                        MonthlyMode.ByNthWeekday(nth, only.second)
                    }
                    byMonthDay != null -> {
                        if (byMonthDay.toIntOrNull() != start.ruleLocal.dayOfMonth) return null
                        MonthlyMode.ByMonthDay
                    }
                    else -> MonthlyMode.ByMonthDay
                }
                RecurrenceSpec(frequency, interval, monthlyMode = mode, end = end)
            }
            Frequency.YEARLY -> {
                if (byDay != null) return null
                if (byMonth != null && byMonth.toIntOrNull() != start.ruleLocal.monthValue) return null
                // BYMONTHDAY without BYMONTH would repeat in every month, so it is only redundant together with it.
                if (byMonthDay != null && (byMonth == null || byMonthDay.toIntOrNull() != start.ruleLocal.dayOfMonth)) return null
                RecurrenceSpec(frequency, interval, end = end)
            }
        }
    }

    /** `BYDAY` tokens as (ordinal or null, weekday); null if a token cannot be read or the list is empty. */
    private fun parseByDay(text: String): List<Pair<Int?, DayOfWeek>>? {
        val result = ArrayList<Pair<Int?, DayOfWeek>>()
        for (raw in text.split(',')) {
            val match = byDayToken.matchEntire(raw.trim().uppercase(Locale.ROOT)) ?: return null
            val ordinal = match.groupValues[1].ifEmpty { null }?.toIntOrNull()
            if (match.groupValues[1].isNotEmpty() && ordinal == null) return null
            result.add(ordinal to dayCodes.getValue(match.groupValues[2]))
        }
        return result.takeIf { it.isNotEmpty() }
    }

    /** The last day with an occurrence for an UNTIL value (see the class description), null if unreadable or before the start. */
    private fun untilDate(text: String, start: SeriesStart): LocalDate? {
        val until = IcsDateTime.parseOrNull(text) ?: return null
        val startDate = start.userLocal.toLocalDate()
        val date = when (until) {
            is IcsDateTime.Date -> until.date
            is IcsDateTime.Floating -> dayOfLastOccurrence(until.dateTime, start.ruleLocal.toLocalTime())
            is IcsDateTime.Zoned -> dayOfLastOccurrence(until.dateTime, start.ruleLocal.toLocalTime())
            is IcsDateTime.Utc ->
                if (start.isAllDay) {
                    LocalDateTime.ofInstant(until.instant, start.deviceZone).toLocalDate()
                } else {
                    dayOfLastOccurrence(LocalDateTime.ofInstant(until.instant, start.deviceZone), start.userLocal.toLocalTime())
                }
        }
        return date.takeIf { !it.isBefore(startDate) }
    }

    /** The date of [until], or the day before if [until] is earlier than the time of day of the occurrences. */
    private fun dayOfLastOccurrence(until: LocalDateTime, timeOfDay: LocalTime): LocalDate =
        if (until.toLocalTime().isBefore(timeOfDay)) until.toLocalDate().minusDays(1) else until.toLocalDate()

    // ---- writing ----

    /**
     * The RRULE value for [spec] (without the `RRULE:` name), for a series that starts at [start]. For example
     * `FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,TH;COUNT=10` or `FREQ=MONTHLY;BYDAY=-1FR;UNTIL=20271231T225959Z`.
     * Monthly by date writes `BYMONTHDAY` with the day of the start, so the rule survives programs that need it.
     *
     * @throws IllegalArgumentException for an interval or count below 1 or an ordinal outside 1..5 and -1
     */
    fun format(spec: RecurrenceSpec, start: SeriesStart): String {
        require(spec.interval >= 1) { "Interval must be at least 1" }
        val parts = ArrayList<String>()
        parts.add("FREQ=" + spec.frequency.name)
        if (spec.interval > 1) parts.add("INTERVAL=${spec.interval}")
        when (spec.frequency) {
            Frequency.WEEKLY ->
                if (spec.weekdays.isNotEmpty()) parts.add("BYDAY=" + spec.weekdays.sorted().joinToString(",") { code(it) })
            Frequency.MONTHLY -> when (val mode = spec.monthlyMode) {
                MonthlyMode.ByMonthDay -> parts.add("BYMONTHDAY=${start.ruleLocal.dayOfMonth}")
                is MonthlyMode.ByNthWeekday -> {
                    require(mode.nth in 1..5 || mode.nth == -1) { "Ordinal must be 1..5 or -1" }
                    parts.add("BYDAY=${mode.nth}${code(mode.day)}")
                }
            }
            else -> Unit
        }
        when (val end = spec.end) {
            RecurrenceEnd.Never -> Unit
            is RecurrenceEnd.Count -> {
                require(end.n >= 1) { "Count must be at least 1" }
                parts.add("COUNT=${end.n}")
            }
            is RecurrenceEnd.Until -> parts.add("UNTIL=" + formatUntil(end.date, start))
        }
        return parts.joinToString(";")
    }

    /** The `UNTIL` value for "last day [date], inclusive", in the form that fits the start (RFC 5545 3.3.10). */
    fun formatUntil(date: LocalDate, start: SeriesStart): String =
        when (start.value) {
            is IcsDateTime.Date -> IcsDateTime.Date(date).format()
            is IcsDateTime.Floating -> IcsDateTime.Floating(date.atTime(23, 59, 59)).format()
            is IcsDateTime.Utc, is IcsDateTime.Zoned ->
                IcsDateTime.Utc(ZonedDateTime.ofLocal(date.atTime(23, 59, 59), start.deviceZone, null).toInstant()).format()
        }

    private fun code(day: DayOfWeek): String = day.name.substring(0, 2)
}
