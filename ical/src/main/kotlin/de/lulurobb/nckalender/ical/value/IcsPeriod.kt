package de.lulurobb.nckalender.ical.value

/**
 * PERIOD value (RFC 5545 3.3.9, used by `RDATE;VALUE=PERIOD`): start plus either an explicit end or a duration.
 */
data class IcsPeriod(val start: IcsDateTime, val end: IcsDateTime?, val duration: IcsDuration?) {
    init {
        require((end == null) != (duration == null)) { "A period has exactly one of end and duration" }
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
            return if (isDuration) {
                IcsPeriod(start, null, IcsDuration.parse(second))
            } else {
                IcsPeriod(start, IcsDateTime.parse(second, tzid), null)
            }
        }

        /** Reads a comma separated list of periods. */
        fun parseList(text: String, tzid: String? = null): List<IcsPeriod> =
            text.split(',').filter { it.isNotBlank() }.map { parse(it, tzid) }
    }
}
