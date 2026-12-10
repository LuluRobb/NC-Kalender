package de.lulurobb.nckalender.core.occurrence

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The time range for which the occurrences of recurring events are materialized (5.3, table `expansion_window`).
 *
 * The bounds are always midnight **UTC** at the start of a month (from the start of a month, to the start of the month
 * after the last month covered). They do not depend on the device zone, so a zone change leaves no hole at the ends of the
 * window: the rows of events with their own zone (or UTC) do not depend on the device zone at all, and the rows of all-day
 * and floating events are rebuilt for the whole window after a zone change. [zone] is the device zone at the time the window
 * was created or last moved: all-day and floating occurrences are computed in it (5.3 rule 4), so every expansion uses
 * this zone and never the clock's zone directly. It changes only through [OccurrenceMaterializer.onTimeZoneChanged] and
 * [OccurrenceMaterializer.refresh].
 *
 * @property from inclusive start.
 * @property to exclusive end.
 */
data class ExpansionWindow(val from: Instant, val to: Instant, val zone: ZoneId) {
    /** The first day of the window (UTC). */
    internal val fromDate: LocalDate get() = from.atOffset(ZoneOffset.UTC).toLocalDate()

    /** The first day after the window (UTC). */
    internal val toDate: LocalDate get() = to.atOffset(ZoneOffset.UTC).toLocalDate()
}

/**
 * How far recurring events are materialized at most: from [from] (inclusive) to [to] (exclusive), both UTC month starts
 * (5.3). The limit moves with the date: ten years ([OccurrenceMaterializer.LIMIT_YEARS]) before the current month to ten
 * years after it. A view must not page beyond it: [OccurrenceMaterializer.ensureCovered] does not materialize outside, so
 * a recurring event has no rows there (single events always have theirs).
 */
data class MaterializationLimit(val from: Instant, val to: Instant)

/** The calendar arithmetic of the window (5.3 rules 1 and 2). */
internal object WindowMath {
    /** The initial window starts this many months before the current month. */
    const val BACK_MONTHS: Long = 12

    /** The initial window ends this many months after the current month (the month itself is not counted). */
    const val AHEAD_MONTHS: Long = 24

    /** Extension step (5.3 rule 2); every step is its own transaction. */
    const val STEP_MONTHS: Long = 12

    /** Midnight UTC at the start of [date]. */
    fun at(date: LocalDate): Instant = date.atStartOfDay(ZoneOffset.UTC).toInstant()

    /** First day of the window created on [today]: the start of the month 12 months back. */
    fun initialFrom(today: LocalDate): LocalDate = today.withDayOfMonth(1).minusMonths(BACK_MONTHS)

    /** Exclusive end of the window for [today]: the start of the month after the month 24 months ahead. */
    fun targetEnd(today: LocalDate): LocalDate = today.withDayOfMonth(1).plusMonths(AHEAD_MONTHS + 1)

    /** The window created on [today] in [zone] (5.3 rule 1). */
    fun initial(today: LocalDate, zone: ZoneId): ExpansionWindow =
        ExpansionWindow(at(initialFrom(today)), at(targetEnd(today)), zone)

    /** First day of the limit (the month [years] years before [today]). */
    fun limitFrom(today: LocalDate, years: Long): LocalDate = today.withDayOfMonth(1).minusYears(years)

    /** Exclusive end of the limit (the start of the month after the one [years] years after [today]). */
    fun limitTo(today: LocalDate, years: Long): LocalDate = today.withDayOfMonth(1).plusYears(years).plusMonths(1)
}
