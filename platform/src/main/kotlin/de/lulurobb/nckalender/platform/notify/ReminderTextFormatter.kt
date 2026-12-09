package de.lulurobb.nckalender.platform.notify

import de.lulurobb.nckalender.model.EventTime
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Builds the time line of a reminder notification, for example "Heute, 14:00 - 15:00" (8.4). The words and patterns come
 * from the `platform_` resources (DA-03); this class only combines them, so it runs on the JVM.
 *
 * @param today word for today, @param tomorrow word for tomorrow.
 * @param datePattern pattern of a day that is neither, for example `EEE, d. MMM`.
 * @param timePattern pattern of a time of day, for example `HH:mm`.
 * @param allDaySingle template with one `%1$s` (the day) for a one-day all-day event.
 * @param allDayRange template with `%1$s` (first day) and `%2$s` (last day) for a multi-day all-day event.
 */
internal class ReminderTextFormatter(
    private val today: String,
    private val tomorrow: String,
    datePattern: String,
    timePattern: String,
    private val allDaySingle: String,
    private val allDayRange: String,
    private val locale: Locale,
) {
    private val dateFormat = DateTimeFormatter.ofPattern(datePattern, locale)
    private val timeFormat = DateTimeFormatter.ofPattern(timePattern, locale)

    /** The line for [time], with days named relative to [now]'s date in [zone]. */
    fun timeLine(time: EventTime, now: LocalDate, zone: ZoneId): String = when (time) {
        is EventTime.AllDay ->
            if (time.start == time.endInclusive) {
                String.format(locale, allDaySingle, day(time.start, now))
            } else {
                String.format(locale, allDayRange, day(time.start, now), day(time.endInclusive, now))
            }
        is EventTime.Timed -> {
            val start = time.start.atZone(zone)
            val end = time.end.atZone(zone)
            val first = "${day(start.toLocalDate(), now)}, ${timeFormat.format(start)}"
            when {
                time.end <= time.start -> first
                end.toLocalDate() == start.toLocalDate() -> "$first - ${timeFormat.format(end)}"
                else -> "$first - ${day(end.toLocalDate(), now)}, ${timeFormat.format(end)}"
            }
        }
    }

    private fun day(date: LocalDate, now: LocalDate): String = when (date) {
        now -> today
        now.plusDays(1) -> tomorrow
        else -> dateFormat.format(date)
    }
}
