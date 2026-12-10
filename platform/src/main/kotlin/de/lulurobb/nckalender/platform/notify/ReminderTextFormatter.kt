package de.lulurobb.nckalender.platform.notify

import android.content.Context
import android.text.format.DateFormat
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.platform.R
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

/** The locale of the notification texts: English when the app locale is English, German otherwise, always Latin digits (DA-04). */
internal fun notificationLocale(): Locale {
    val base = Locale.getDefault()
    val builder = Locale.Builder().setUnicodeLocaleKeyword("nu", "latn")
    return if (base.language == "en") builder.setLanguage("en").setRegion(base.country).build() else builder.setLanguage("de").build()
}

/**
 * The time pattern: the resource (24 h), or [TWELVE_HOUR_PATTERN] in English when the device uses a 12 h clock. The space
 * before AM/PM is a no-break space, so a notification never wraps between the time and its AM/PM.
 */
internal fun timePattern(context: Context, locale: Locale): String =
    if (locale.language == "en" && !DateFormat.is24HourFormat(context)) TWELVE_HOUR_PATTERN else context.getString(R.string.platform_reminder_time_pattern)

/** "h:mm a" with a no-break space (U+00A0) before AM/PM. */
internal const val TWELVE_HOUR_PATTERN = "h:mm\u00A0a"
