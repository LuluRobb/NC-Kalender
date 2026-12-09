package de.lulurobb.nckalender.core.occurrence

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The time range for which the occurrences of recurring events are materialized (5.3, table `expansion_window`).
 *
 * The bounds are always midnight at the start of a month in [zone] (from the start of a month, to the start of the month
 * after the last month covered). [zone] is the device zone at the time the window was created or last moved: all-day
 * and floating occurrences are computed in it (5.3 rule 4), so every expansion uses this zone and never the clock's
 * zone directly. It changes only through [OccurrenceMaterializer.onTimeZoneChanged] and [OccurrenceMaterializer.refresh].
 *
 * @property from inclusive start.
 * @property to exclusive end.
 */
data class ExpansionWindow(val from: Instant, val to: Instant, val zone: ZoneId) {
    /** The first day of the window in [zone]. */
    internal val fromDate: LocalDate get() = from.atZone(zone).toLocalDate()

    /** The first day after the window in [zone]. */
    internal val toDate: LocalDate get() = to.atZone(zone).toLocalDate()
}

/** The calendar arithmetic of the window (5.3 rules 1 and 2). */
internal object WindowMath {
    /** The initial window starts this many months before the current month. */
    const val BACK_MONTHS: Long = 12

    /** The initial window ends this many months after the current month (the month itself is not counted). */
    const val AHEAD_MONTHS: Long = 24

    /** Extension step (5.3 rule 2). */
    const val STEP_MONTHS: Long = 12

    /** The window never grows before this day (guards against hostile ranges, keeps every expansion bounded). */
    val MIN_DATE: LocalDate = LocalDate.of(1970, 1, 1)

    /** The window never grows beyond this day. */
    val MAX_DATE: LocalDate = LocalDate.of(2100, 1, 1)

    /** Midnight at the start of [date] in [zone]. */
    fun at(date: LocalDate, zone: ZoneId): Instant = date.atStartOfDay(zone).toInstant()

    /** First day of the window created on [today]: the start of the month 12 months back. */
    fun initialFrom(today: LocalDate): LocalDate = today.withDayOfMonth(1).minusMonths(BACK_MONTHS)

    /** Exclusive end of the window for [today]: the start of the month after the month 24 months ahead. */
    fun targetEnd(today: LocalDate): LocalDate = today.withDayOfMonth(1).plusMonths(AHEAD_MONTHS + 1)

    /** The window created on [today] in [zone] (5.3 rule 1). */
    fun initial(today: LocalDate, zone: ZoneId): ExpansionWindow =
        ExpansionWindow(at(initialFrom(today), zone), at(targetEnd(today), zone), zone)
}
