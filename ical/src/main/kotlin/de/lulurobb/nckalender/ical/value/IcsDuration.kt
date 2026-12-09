package de.lulurobb.nckalender.ical.value

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZonedDateTime

/**
 * DURATION value (RFC 5545 3.3.6), also negative and in weeks.
 *
 * The fields are kept as written (`PT90M` stays 90 minutes). Weeks and days are calendar days, hours, minutes
 * and seconds are exact time (m5): use the `addTo` functions, which respect that difference.
 */
data class IcsDuration(
    val negative: Boolean = false,
    val weeks: Long = 0,
    val days: Long = 0,
    val hours: Long = 0,
    val minutes: Long = 0,
    val seconds: Long = 0,
) {
    init {
        require(weeks >= 0 && days >= 0 && hours >= 0 && minutes >= 0 && seconds >= 0) { "Fields must not be negative" }
    }

    val isZero: Boolean get() = weeks == 0L && days == 0L && hours == 0L && minutes == 0L && seconds == 0L

    /** Calendar days (weeks times 7 plus days), unsigned. */
    val calendarDays: Long get() = weeks * 7 + days

    /** Exact time part (hours, minutes, seconds) in seconds, unsigned. */
    val timeSeconds: Long get() = hours * 3600 + minutes * 60 + seconds

    /** Same duration with the opposite sign. */
    fun negate(): IcsDuration = copy(negative = !negative)

    /** The value text, e.g. `PT15M`, `-P1D`, `P2W`. Weeks are only written alone (RFC 5545), otherwise as days. */
    fun format(): String {
        val sign = if (negative && !isZero) "-" else ""
        if (isZero) return "PT0S"
        val timeOnly = days == 0L && hours == 0L && minutes == 0L && seconds == 0L
        if (weeks > 0 && timeOnly) return "${sign}P${weeks}W"
        return buildString {
            append(sign).append('P')
            if (calendarDays > 0) append(calendarDays).append('D')
            if (timeSeconds > 0) {
                append('T')
                if (hours > 0) append(hours).append('H')
                if (minutes > 0) append(minutes).append('M')
                if (seconds > 0) append(seconds).append('S')
            }
        }
    }

    /** Signed calendar days. */
    private fun signedDays(): Long = if (negative) -calendarDays else calendarDays

    /** Signed exact seconds. */
    private fun signedSeconds(): Long = if (negative) -timeSeconds else timeSeconds

    /** Adds to a local time (floating or all-day): days move the date, the time part moves the clock. */
    fun addTo(start: LocalDateTime): LocalDateTime = start.plusDays(signedDays()).plusSeconds(signedSeconds())

    /** Adds in a zone: days keep the wall clock time across DST changes, the time part is exact. */
    fun addTo(start: ZonedDateTime): ZonedDateTime = start.plusDays(signedDays()).plusSeconds(signedSeconds())

    /** Adds to a point in time (UTC has no DST, so a day is 24 hours). */
    fun addTo(start: Instant): Instant = start.plusSeconds(signedDays() * 86_400 + signedSeconds())

    /** Nominal length with a day counted as 24 hours; for display and sorting, not for calendar arithmetic. */
    fun toNominalDuration(): Duration = Duration.ofSeconds(signedDays() * 86_400 + signedSeconds())

    override fun toString(): String = format()

    companion object {
        private val pattern = Regex("""([+-])?P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?""", RegexOption.IGNORE_CASE)

        val ZERO = IcsDuration()

        /** Reads `-PT15M`, `P1D`, `P1W`, `PT0S` and, tolerantly, `P1W2D`. Throws [IcsValueException]. */
        fun parse(text: String): IcsDuration {
            val s = text.trim()
            val match = pattern.matchEntire(s)
            if (match == null || s.endsWith("P", ignoreCase = true) || s.endsWith("T", ignoreCase = true)) {
                throw IcsValueException("Not a DURATION: '$text'")
            }
            val g = match.groupValues
            try {
                return IcsDuration(
                    negative = g[1] == "-",
                    weeks = g[2].ifEmpty { "0" }.toLong(),
                    days = g[3].ifEmpty { "0" }.toLong(),
                    hours = g[4].ifEmpty { "0" }.toLong(),
                    minutes = g[5].ifEmpty { "0" }.toLong(),
                    seconds = g[6].ifEmpty { "0" }.toLong(),
                )
            } catch (_: NumberFormatException) {
                throw IcsValueException("DURATION out of range: '$text'")
            }
        }

        /** Like [parse], null instead of an exception. */
        fun parseOrNull(text: String): IcsDuration? =
            try {
                parse(text)
            } catch (_: IcsValueException) {
                null
            }

        fun ofDays(days: Long): IcsDuration = IcsDuration(negative = days < 0, days = Math.abs(days))

        fun ofWeeks(weeks: Long): IcsDuration = IcsDuration(negative = weeks < 0, weeks = Math.abs(weeks))

        /** From exact seconds into hours, minutes and seconds (no days), e.g. 5400 gives `PT1H30M`. */
        fun ofSeconds(totalSeconds: Long): IcsDuration {
            val abs = Math.abs(totalSeconds)
            return IcsDuration(
                negative = totalSeconds < 0,
                hours = abs / 3600,
                minutes = abs % 3600 / 60,
                seconds = abs % 60,
            )
        }
    }
}
