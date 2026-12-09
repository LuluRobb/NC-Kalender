package de.lulurobb.nckalender.viewlogic.period

import de.lulurobb.nckalender.model.EventTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Minutes of a timed event on one day, 0..1440. [end] is 1440 for an event that runs to the end of the day. */
data class MinuteSpan(val start: Int, val end: Int)

/**
 * The days an event covers, as the views need them (6.8, AN-04, AN-12, AN-19). Time and zone come in as
 * parameters; floating times are read in the device zone like all other times.
 *
 * @property lastDay for an event with times, an end exactly at 0:00 counts for the previous day.
 */
data class EventSpan(val firstDay: LocalDate, val lastDay: LocalDate, val allDay: Boolean) {

    /**
     * Shown as bar (all-day bar strip, month bar, "Ganztägig"/"Beginn"/"Ende" in the agenda): all-day, or the
     * last day lies after the first day. A timed event over midnight (22 to 2 o'clock) is therefore a bar.
     */
    val isBar: Boolean get() = allDay || lastDay.isAfter(firstDay)

    val dayCount: Int get() = (lastDay.toEpochDay() - firstDay.toEpochDay()).toInt() + 1

    fun touches(day: LocalDate): Boolean = !day.isBefore(firstDay) && !day.isAfter(lastDay)

    companion object {

        fun of(time: EventTime, zone: ZoneId): EventSpan = when (time) {
            is EventTime.AllDay -> EventSpan(time.start, maxOf(time.start, time.endInclusive), true)
            is EventTime.Timed -> {
                val start = time.start.atZone(zone)
                val end = time.end.atZone(zone)
                var last = end.toLocalDate()
                if (end.toLocalTime() == LocalTime.MIDNIGHT && time.end.isAfter(time.start)) last = last.minusDays(1)
                EventSpan(start.toLocalDate(), maxOf(start.toLocalDate(), last), false)
            }
        }

        /** First instant of the event for sorting; an all-day event starts at midnight of its first day. */
        fun startInstant(time: EventTime, zone: ZoneId): Instant = when (time) {
            is EventTime.AllDay -> time.start.atStartOfDay(zone).toInstant()
            is EventTime.Timed -> time.start
        }

        /** End of the event (exclusive); an all-day event ends at midnight after its last day. */
        fun endInstant(time: EventTime, zone: ZoneId): Instant = when (time) {
            is EventTime.AllDay -> maxOf(time.start, time.endInclusive).plusDays(1).atStartOfDay(zone).toInstant()
            is EventTime.Timed -> time.end
        }

        /** Past events are shown faded (AN-15, AN-19): the event has ended at [now]. */
        fun isPast(time: EventTime, now: Instant, zone: ZoneId): Boolean = !endInstant(time, zone).isAfter(now)

        /**
         * The minutes the timed event occupies on [day]: from its start (0 if it began earlier) to its end
         * (1440 if it ends later or exactly at midnight). An event that would have no length is given 15
         * minutes (like the click-dummy); the real minimum height is applied by the layout.
         *
         * Minutes are wall clock minutes of the zone, not elapsed time: on the day the clocks change an event
         * from 01:30 to 03:30 on 29 March 2026 in Berlin spans minutes 90 to 210 although it lasts one hour.
         */
        fun minutesOn(time: EventTime.Timed, day: LocalDate, zone: ZoneId): MinuteSpan {
            val start = time.start.atZone(zone)
            val end = time.end.atZone(zone)
            val s = if (start.toLocalDate() == day) start.toLocalTime().toMinuteOfDay() else 0
            // A midnight end means "end of this day" only for an event with positive length (not for DTEND == DTSTART at 0:00).
            val endsToday = end.toLocalDate() == day && (end.toLocalTime() != LocalTime.MIDNIGHT || !time.end.isAfter(time.start))
            var e = if (endsToday) end.toLocalTime().toMinuteOfDay() else 1440
            if (e <= s) e = minOf(s + 15, 1440)
            return MinuteSpan(s, maxOf(e, s))
        }

        private fun LocalTime.toMinuteOfDay(): Int = hour * 60 + minute
    }
}
