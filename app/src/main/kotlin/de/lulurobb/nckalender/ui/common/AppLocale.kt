package de.lulurobb.nckalender.ui.common

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The language of the app texts and how times and numbers are written (DA-04). The resources decide the text language
 * (German default, English in `values-en`); this object makes the formatted parts agree with it: the language is English
 * when the app locale is English, German in every other case. Digits are always Latin (`-u-nu-latn`). The clock is 24 h
 * in German; in English it follows the system 12/24 h setting through [is24Hour].
 */
object AppLocale {

    /** The locale of the process, replaced in tests. */
    @Volatile
    var provider: () -> Locale = { Locale.getDefault() }

    /** The system 12/24 h setting; the application sets it from `DateFormat.is24HourFormat`. */
    @Volatile
    var systemIs24Hour: () -> Boolean = { true }

    val isEnglish: Boolean get() = provider().language == "en"

    /** The locale for numbers and dates: English (with the region of the device) or German, Latin digits. */
    fun current(): Locale {
        val base = provider()
        val builder = Locale.Builder().setUnicodeLocaleKeyword("nu", "latn")
        return if (base.language == "en") {
            builder.setLanguage("en").setRegion(base.country).build()
        } else {
            builder.setLanguage("de").build()
        }
    }

    /** 24 h clock: always in German, the system setting in English. */
    fun is24Hour(): Boolean = !isEnglish || systemIs24Hour()

    /** The pattern of a time of day: "HH:mm", or "h:mm a" in English on a 12 h device. */
    fun clockPattern(): String = if (is24Hour()) "HH:mm" else "h:mm a"

    fun clockFormatter(): DateTimeFormatter = DateTimeFormatter.ofPattern(clockPattern(), current())

    /** [time] as a clock text; the end of a day at midnight ([midnightIsEnd]) reads "24:00" (24 h) or "12:00 AM". */
    fun clock(time: LocalTime, midnightIsEnd: Boolean = false): String =
        if (midnightIsEnd && is24Hour()) "24:00" else clockFormatter().format(time)

    /** A minute of the day (0 to 1440) as a clock text; 1440 is the end of the day. */
    fun minute(minuteOfDay: Int): String =
        if (minuteOfDay >= 1440) clock(LocalTime.MIDNIGHT, midnightIsEnd = true)
        else clock(LocalTime.of(minuteOfDay / 60, minuteOfDay % 60))

    /** The short date pattern of a day with weekday: "EEE, d. MMM" (German) or "EEE, MMM d" (English). */
    fun shortDatePattern(): String = if (isEnglish) "EEE, MMM d" else "EEE, d. MMM"

    /** The long date pattern with year: "d. MMM yyyy" or "MMM d, yyyy". */
    fun longDatePattern(): String = if (isEnglish) "MMM d, yyyy" else "d. MMM yyyy"
}
