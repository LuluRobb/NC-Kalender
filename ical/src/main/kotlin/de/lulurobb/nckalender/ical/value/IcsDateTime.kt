package de.lulurobb.nckalender.ical.value

import de.lulurobb.nckalender.ical.text.IcsParameter
import de.lulurobb.nckalender.ical.text.IcsProperty
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * DATE and DATE-TIME values (RFC 5545 3.3.4, 3.3.5) in the four forms of 6.3 (TE-12).
 *
 * The time zone of [Zoned] is only carried as text here; resolving a TZID to a zone is the job of the time
 * zone code (`ical.zone`). Sub-second precision does not exist in iCalendar: a value text with a fraction is
 * rejected, and an [Utc] instant with nanoseconds is written truncated to whole seconds (TE-12).
 */
sealed interface IcsDateTime {

    /** The value text: `20261209`, `20261209T140000` or `20261209T130000Z`. */
    fun format(): String

    /** A new property with the matching `VALUE=DATE` or `TZID` parameter. */
    fun toProperty(name: String): IcsProperty = IcsProperty(name, parameters(), format())

    /** The parameters belonging to this form (`VALUE=DATE`, `TZID=...`, or none). */
    fun parameters(): List<IcsParameter>

    /** `VALUE=DATE`, an all-day date. */
    data class Date(val date: LocalDate) : IcsDateTime {
        override fun format(): String = formatDate(date)
        override fun parameters(): List<IcsParameter> = listOf(IcsParameter("VALUE", "DATE"))
    }

    /** Local time without zone ("floating"): stays the same wall clock time everywhere. */
    data class Floating(val dateTime: LocalDateTime) : IcsDateTime {
        override fun format(): String = formatDateTime(dateTime)
        override fun parameters(): List<IcsParameter> = emptyList()
    }

    /** A point in time, written with the `Z` suffix. */
    data class Utc(val instant: Instant) : IcsDateTime {
        override fun format(): String = formatDateTime(LocalDateTime.ofInstant(instant, ZoneOffset.UTC)) + "Z"
        override fun parameters(): List<IcsParameter> = emptyList()
    }

    /** Local time in the zone named by [tzid] (raw text of the `TZID` parameter). */
    data class Zoned(val dateTime: LocalDateTime, val tzid: String) : IcsDateTime {
        init {
            require(tzid.isNotBlank()) { "TZID must not be empty" }
        }

        override fun format(): String = formatDateTime(dateTime)
        override fun parameters(): List<IcsParameter> = listOf(IcsParameter("TZID", tzid))
    }

    companion object {

        /**
         * Reads one value. [isDate] is true for `VALUE=DATE` and then the text must be exactly 8 digits; a text of
         * 8 digits is a date anyway. A `Z` suffix gives [Utc] (also if [tzid] is set), otherwise [tzid] gives
         * [Zoned] (an empty [tzid] is rejected), otherwise [Floating]. Second 60 (leap second) is read as 59;
         * seconds 61 to 99 are rejected. Throws [IcsValueException].
         */
        fun parse(text: String, tzid: String? = null, isDate: Boolean = false): IcsDateTime {
            val s = text.trim()
            if (isDate || s.length == 8) return Date(parseDate(s, text))
            val utc = s.endsWith("Z") || s.endsWith("z")
            val body = if (utc) s.substring(0, s.length - 1) else s
            if (body.length != 15 || (body[8] != 'T' && body[8] != 't')) throw IcsValueException("Not a DATE-TIME: '$text'")
            val dateTime = LocalDateTime.of(parseDate(body.substring(0, 8), text), parseTime(body.substring(9), text))
            if (!utc && tzid != null && tzid.isBlank()) throw IcsValueException("Empty TZID for '$text'")
            return when {
                utc -> Utc(dateTime.toInstant(ZoneOffset.UTC))
                tzid != null -> Zoned(dateTime, tzid)
                else -> Floating(dateTime)
            }
        }

        /** Like [parse], null instead of an exception. */
        fun parseOrNull(text: String, tzid: String? = null, isDate: Boolean = false): IcsDateTime? =
            try {
                parse(text, tzid, isDate)
            } catch (_: IcsValueException) {
                null
            }

        /** Reads a comma separated list (EXDATE, RDATE); an empty element is skipped. */
        fun parseList(text: String, tzid: String? = null, isDate: Boolean = false): List<IcsDateTime> =
            text.split(',').filter { it.isNotBlank() }.map { parse(it, tzid, isDate) }

        /** Reads a property such as DTSTART using its `VALUE` and `TZID` parameters. Throws [IcsValueException]. */
        fun fromProperty(property: IcsProperty): IcsDateTime =
            parse(property.value, property.paramValue("TZID")?.trim(), property.paramValue("VALUE").equals("DATE", ignoreCase = true))

        /** Reads all values of a property (EXDATE, RDATE as DATE or DATE-TIME). */
        fun listFromProperty(property: IcsProperty): List<IcsDateTime> =
            parseList(property.value, property.paramValue("TZID")?.trim(), property.paramValue("VALUE").equals("DATE", ignoreCase = true))

        /** A new property with several values (EXDATE, RDATE); all values must be of the same form. */
        fun listToProperty(name: String, values: List<IcsDateTime>): IcsProperty {
            require(values.isNotEmpty()) { "No values" }
            val first = values.first()
            require(values.all { it::class == first::class && (it !is Zoned || it.tzid == (first as Zoned).tzid) }) {
                "Mixed value forms"
            }
            return IcsProperty(name, first.parameters(), values.joinToString(",") { it.format() })
        }

        internal fun formatDate(date: LocalDate): String =
            String.format(java.util.Locale.ROOT, "%04d%02d%02d", date.year, date.monthValue, date.dayOfMonth)

        internal fun formatDateTime(dateTime: LocalDateTime): String =
            formatDate(dateTime.toLocalDate()) + String.format(
                java.util.Locale.ROOT, "T%02d%02d%02d", dateTime.hour, dateTime.minute, dateTime.second,
            )

        private fun parseDate(digits: String, original: String): LocalDate {
            if (digits.length != 8 || !digits.all { it in '0'..'9' }) throw IcsValueException("Not a DATE: '$original'")
            try {
                return LocalDate.of(digits.substring(0, 4).toInt(), digits.substring(4, 6).toInt(), digits.substring(6, 8).toInt())
            } catch (_: java.time.DateTimeException) {
                throw IcsValueException("Not a DATE: '$original'")
            }
        }

        private fun parseTime(digits: String, original: String): LocalTime {
            if (digits.length != 6 || !digits.all { it in '0'..'9' }) throw IcsValueException("Not a TIME: '$original'")
            val hour = digits.substring(0, 2).toInt()
            val minute = digits.substring(2, 4).toInt()
            // Only a leap second (60) is clamped to 59; LocalTime rejects 61 to 99.
            val rawSecond = digits.substring(4, 6).toInt()
            val second = if (rawSecond == 60) 59 else rawSecond
            try {
                return LocalTime.of(hour, minute, second)
            } catch (_: java.time.DateTimeException) {
                throw IcsValueException("Not a TIME: '$original'")
            }
        }
    }
}
