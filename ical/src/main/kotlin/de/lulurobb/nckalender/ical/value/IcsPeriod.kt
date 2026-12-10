package de.lulurobb.nckalender.ical.value

/**
 * PERIOD value (RFC 5545 3.3.9, used by `RDATE;VALUE=PERIOD`, WH-03): start plus either an explicit end or a
 * duration. Start and end are date-times (a DATE is rejected); the end must not be before the start (checked
 * when both are of the same form); a duration must be positive, a leading `+` is allowed, as in the RFC.
 */
data class IcsPeriod(val start: IcsDateTime, val end: IcsDateTime?, val duration: IcsDuration?) {
    init {
        require((end == null) != (duration == null)) { "A period has exactly one of end and duration" }
        require(start !is IcsDateTime.Date && end !is IcsDateTime.Date) { "A period needs date-times, not dates" }
        require(duration == null || !duration.negative) { "The duration of a period must be positive" }
        require(end == null || !isBefore(end, start)) { "The end of a period must not be before its start" }
    }

    /** The value text, e.g. `20261209T100000Z/20261209T110000Z` or `20261209T100000Z/PT1H`. */
    fun format(): String = start.format() + "/" + (end?.format() ?: duration!!.format())

    override fun toString(): String = format()

    companion object {

        /** Reads one period. [tzid] applies to start and end (the RDATE parameter). Throws [IcsValueException]. */
        fun parse(text: String, tzid: String? = null): IcsPeriod {
            val parts = text.trim().split('/')
            if (parts.size != 2) throw IcsValueException("Not a PERIOD: '$text'")
            val start = IcsDateTime.parse(parts[0], tzid)
            val second = parts[1].trim()
            val isDuration = second.startsWith("P", ignoreCase = true) || second.startsWith("+P", ignoreCase = true) ||
                second.startsWith("-P", ignoreCase = true)
            try {
                return if (isDuration) {
                    IcsPeriod(start, null, IcsDuration.parse(second))
                } else {
                    IcsPeriod(start, IcsDateTime.parse(second, tzid), null)
                }
            } catch (e: IcsValueException) {
                throw e
            } catch (_: IllegalArgumentException) {
                throw IcsValueException("Not a valid PERIOD: '$text'")
            }
        }

        /** True if [end] is before [start]; only values of the same form can be compared. */
        private fun isBefore(end: IcsDateTime, start: IcsDateTime): Boolean =
            when {
                end is IcsDateTime.Utc && start is IcsDateTime.Utc -> end.instant.isBefore(start.instant)
                end is IcsDateTime.Floating && start is IcsDateTime.Floating -> end.dateTime.isBefore(start.dateTime)
                end is IcsDateTime.Zoned && start is IcsDateTime.Zoned && end.tzid == start.tzid -> end.dateTime.isBefore(start.dateTime)
                else -> false
            }

        /** Reads a comma separated list of periods. */
        fun parseList(text: String, tzid: String? = null): List<IcsPeriod> =
            text.split(',').filter { it.isNotBlank() }.map { parse(it, tzid) }
    }
}
