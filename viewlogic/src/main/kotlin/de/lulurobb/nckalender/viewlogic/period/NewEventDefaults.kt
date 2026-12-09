package de.lulurobb.nckalender.viewlogic.period

import java.time.LocalDate
import java.time.LocalDateTime

/** Start and end of a new event as handed to the form; [allDay] events use the dates and ignore the times. */
data class NewEventTimes(val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean)

/**
 * Defaults for new events (GE-08, GE-02, GE-07, GE-15, ES-04). The results are local date times without a zone.
 * A local time that falls into the gap of a clock change (02:00 to 03:00 on 29 March 2026 in Berlin) is resolved
 * by the caller when it converts to an instant with its zone, like any other time entered in the form.
 */
object NewEventDefaults {

    /**
     * The day of the plus button (GE-08): in the month the selected day, else today; in the day view the shown
     * day; in the week views today when it is visible, else the first visible day.
     */
    fun plusButtonDay(period: Period, selected: LocalDate?, today: LocalDate): LocalDate = when (period) {
        is Period.Day -> period.date
        is Period.Month -> selected ?: today
        else -> if (Periods.contains(period, today)) today else period.firstDay
    }

    /**
     * Start at the next full hour of the current time (GE-08, like the click-dummy `openNewForm`): at the hour
     * after [now]. After 23 o'clock today that is 0:00 of the following day, on other days at most 23:00.
     * The duration is [durationMinutes] (ES-04).
     */
    fun plusButton(day: LocalDate, now: LocalDateTime, durationMinutes: Int): NewEventTimes {
        var hour = now.hour + 1
        if (hour > 23 && day != now.toLocalDate()) hour = 23
        val start = day.atStartOfDay().plusHours(hour.toLong())
        return NewEventTimes(start, start.plusMinutes(durationMinutes.toLong()), allDay = false)
    }

    /** [plusButton] with all inputs: period, selection, clock and ES-04. */
    fun plusButton(
        period: Period,
        selected: LocalDate?,
        now: LocalDateTime,
        durationMinutes: Int,
    ): NewEventTimes = plusButton(plusButtonDay(period, selected, now.toLocalDate()), now, durationMinutes)

    /**
     * New event at a point of the time axis (draft by long press GE-02, double tap GE-15): the start is the
     * touched [minute] of the day rounded down to 15 minutes, the length [durationMinutes] (ES-04), the end at
     * most 23:59 like the click-dummy.
     */
    fun atMinute(day: LocalDate, minute: Int, durationMinutes: Int): NewEventTimes {
        val s = (minute.coerceIn(0, 1440) / 15 * 15).coerceAtMost(1440 - 15)
        val e = (s + durationMinutes).coerceIn(s + 15, 1440).coerceAtMost(1439)
        return NewEventTimes(day.atStartOfDay().plusMinutes(s.toLong()), day.atStartOfDay().plusMinutes(e.toLong()), false)
    }

    /** New all-day event over days dragged in the month (GE-07, several days): [first] to [last] inclusive, in either order. */
    fun allDayRange(first: LocalDate, last: LocalDate): NewEventTimes {
        val from = minOf(first, last)
        val to = maxOf(first, last)
        return NewEventTimes(from.atStartOfDay(), to.atStartOfDay(), allDay = true)
    }
}
