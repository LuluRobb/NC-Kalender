package de.lulurobb.nckalender.ical.value

import java.time.ZoneOffset
import java.util.Locale

/** UTC-OFFSET values (RFC 5545 3.3.14) as used in `TZOFFSETFROM` and `TZOFFSETTO` (TE-12). */
object IcsUtcOffset {

    private val pattern = Regex("""([+-])(\d{2}):?(\d{2})(?::?(\d{2}))?""")

    /** Reads `+0100`, `-053045` and, tolerantly, `+01:00`. Throws [IcsValueException]. */
    fun parse(text: String): ZoneOffset {
        val match = pattern.matchEntire(text.trim()) ?: throw IcsValueException("Not a UTC offset: '$text'")
        val sign = if (match.groupValues[1] == "-") -1 else 1
        val hours = match.groupValues[2].toInt()
        val minutes = match.groupValues[3].toInt()
        val seconds = match.groupValues[4].ifEmpty { "0" }.toInt()
        if (minutes > 59 || seconds > 59) throw IcsValueException("Not a UTC offset: '$text'")
        try {
            return ZoneOffset.ofTotalSeconds(sign * (hours * 3600 + minutes * 60 + seconds))
        } catch (_: java.time.DateTimeException) {
            throw IcsValueException("UTC offset out of range: '$text'")
        }
    }

    /** `+0100`, with seconds (`+010030`) only if they are not zero. */
    fun format(offset: ZoneOffset): String {
        val total = offset.totalSeconds
        val sign = if (total < 0) '-' else '+'
        val abs = Math.abs(total)
        val base = String.format(Locale.ROOT, "%c%02d%02d", sign, abs / 3600, abs % 3600 / 60)
        return if (abs % 60 == 0) base else base + String.format(Locale.ROOT, "%02d", abs % 60)
    }
}
