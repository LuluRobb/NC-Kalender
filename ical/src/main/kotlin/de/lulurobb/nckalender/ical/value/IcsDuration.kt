package de.lulurobb.nckalender.ical.value

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZonedDateTime

/**
 * DURATION value (RFC 5545 3.3.6), also negative and in weeks (TE-01, ER-01, WH-01).
 *
 * The fields are kept as parsed (`PT90M` stays 90 minutes, not 1 hour 30 minutes). Each field is limited to
 * [MAX_FIELD] so that no arithmetic can overflow; a larger value is rejected at parse time with
 * [IcsValueException]. Weeks and days are calendar days, hours, minutes and seconds are exact time (m5): use
 * the `addTo` functions, which respect that difference. They throw `java.time.DateTimeException` if the result
 * leaves the range of `java.time`.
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
        require(weeks in 0..MAX_FIELD && days in 0..MAX_FIELD && hours in 0..MAX_FIELD && minutes in 0..MAX_FIELD && seconds in 0..MAX_FIELD) {
            "Fields must be between 0 and $MAX_FIELD"
        }
    }

    val isZero: Boolean get() = weeks == 0L && days == 0L && hours == 0L && minutes == 0L && seconds == 0L

    /** Calendar days (weeks times 7 plus days), unsigned. */
    val calendarDays: Long get() = weeks * 7 + days

    /** Exact time part (hours, minutes, seconds) in seconds, unsigned. */
    val timeSeconds: Long get() = hours * 3600 + minutes * 60 + seconds

    /** Same duration with the opposite sign. */
    fun negate(): IcsDuration = copy(negative = !negative)

    /**
     * The value text, e.g. `PT15M`, `-P1D`, `P2W`. Not a copy of the source text: a zero duration is always
     * `PT0S` (without sign), weeks together with days are written as days only, a `+` sign and leading zeros
     * are dropped. Weeks are only written alone (RFC 5545).
     */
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

        /** Largest value of one field (a billion); keeps all sums and products far from overflow. */
        const val MAX_FIELD = 1_000_000_000L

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
            } catch (_: IllegalArgumentException) {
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

        /** Throws `IllegalArgumentException` if the amount exceeds [MAX_FIELD]. */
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
