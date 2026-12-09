package de.lulurobb.nckalender.ical.value

/**
 * TEXT value escaping (RFC 5545 3.3.11): backslash, semicolon and comma are escaped with a backslash, a line
 * break is written as backslash n (TE-01, TE-02, TE-03, TE-13).
 */
object IcsText {

    private const val BACKSLASH = '\\'

    /** Escapes a plain text for use as property value. Any line break form (CRLF, LF, CR) becomes backslash n. */
    fun escape(text: String): String =
        buildString(text.length + 8) {
            var i = 0
            while (i < text.length) {
                when (val c = text[i]) {
                    BACKSLASH -> append(BACKSLASH).append(BACKSLASH)
                    ';', ',' -> append(BACKSLASH).append(c)
                    '\n' -> append(BACKSLASH).append('n')
                    '\r' -> {
                        append(BACKSLASH).append('n')
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                    }
                    else -> append(c)
                }
                i++
            }
        }

    /**
     * Reads an escaped value. Backslash n and backslash N become a line feed. An unknown escape sequence is
     * kept as written (backslash included), so sloppy text from other programs such as a Windows path is not
     * damaged.
     */
    fun unescape(raw: String): String {
        if (raw.indexOf(BACKSLASH) < 0) return raw
        return buildString(raw.length) {
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                if (c == BACKSLASH && i + 1 < raw.length) {
                    when (val next = raw[i + 1]) {
                        BACKSLASH, ';', ',' -> append(next)
                        'n', 'N' -> append('\n')
                        else -> append(c).append(next)
                    }
                    i += 2
                } else {
                    append(c)
                    i++
                }
            }
        }
    }

    /**
     * Splits a value list (for example CATEGORIES) at unescaped commas and unescapes every element.
     * An empty text is an empty list.
     */
    fun splitList(raw: String): List<String> {
        if (raw.isEmpty()) return emptyList()
        val parts = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < raw.length) {
            when (raw[i]) {
                BACKSLASH -> i++
                ',' -> {
                    parts.add(unescape(raw.substring(start, i)))
                    start = i + 1
                }
            }
            i++
        }
        parts.add(unescape(raw.substring(start)))
        return parts
    }

    /** Escapes every element and joins them with commas. */
    fun joinList(values: List<String>): String = values.joinToString(",") { escape(it) }
}
