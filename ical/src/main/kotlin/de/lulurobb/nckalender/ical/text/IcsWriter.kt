package de.lulurobb.nckalender.ical.text

/**
 * Writes an iCalendar text tree (TE-13, docs/architektur.md 6.2).
 *
 * Unchanged nodes are written with their original physical lines (old folding stays). New or changed
 * properties are serialized as `NAME;PARAM=value:VALUE`, parameter values containing `:`, `;` or `,` in double
 * quotes (RFC 6868 caret encoding for caret, double quote and line break), folded after 75 octets without
 * splitting a UTF-8 character. Line ends are always CRLF.
 */
object IcsWriter {

    private const val CRLF = "\r\n"
    private const val MAX_OCTETS = 75

    /** Writes the whole document. */
    fun write(document: IcsDocument): String {
        val lines = ArrayList<String>()
        lines.addAll(document.preamble)
        collect(document.root, lines)
        lines.addAll(document.epilogue)
        val text = lines.joinToString(CRLF)
        return if (lines.isEmpty() || !document.endsWithLineBreak) text else text + CRLF
    }

    /** UTF-8 bytes of [write]. */
    fun writeBytes(document: IcsDocument): ByteArray = write(document).toByteArray(Charsets.UTF_8)

    /** Writes one component with all its children, every line terminated by CRLF (e.g. for hashing a VALARM). */
    fun writeComponent(component: IcsComponent): String {
        val lines = ArrayList<String>()
        collect(component, lines)
        return lines.joinToString(CRLF, postfix = CRLF)
    }

    /** Writes one property, every physical line terminated by CRLF. */
    fun writeProperty(property: IcsProperty): String =
        propertyLines(property).joinToString(CRLF, postfix = CRLF)

    /** The physical lines of a property: the original ones, or the folded new serialization. */
    fun propertyLines(property: IcsProperty): List<String> =
        property.rawLines ?: fold(serialize(property))

    /** Folds a logical line: at most 75 octets per physical line, continuation lines start with one space. */
    fun fold(line: String): List<String> {
        if (utf8Length(line) <= MAX_OCTETS) return listOf(line)
        val result = ArrayList<String>()
        val current = StringBuilder()
        var octets = 0
        var limit = MAX_OCTETS
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val size = utf8Length(cp)
            if (octets + size > limit) {
                result.add(current.toString())
                current.setLength(0)
                current.append(' ')
                octets = 1
                limit = MAX_OCTETS
            }
            current.appendCodePoint(cp)
            octets += size
            i += Character.charCount(cp)
        }
        if (current.isNotEmpty()) result.add(current.toString())
        return result
    }

    private fun collect(component: IcsComponent, out: MutableList<String>) {
        out.addAll(component.beginLines ?: listOf("BEGIN:${component.name}"))
        for (child in component.children) {
            when (child) {
                is IcsProperty -> out.addAll(propertyLines(child))
                is IcsComponent -> collect(child, out)
                is IcsUnparsed -> out.addAll(child.rawLines)
            }
        }
        out.addAll(component.endLines ?: listOf("END:${component.name}"))
    }

    private fun serialize(property: IcsProperty): String =
        buildString {
            append(property.name)
            for (param in property.params) {
                append(';').append(param.name)
                if (param.values.isNotEmpty()) {
                    append('=')
                    append(param.values.joinToString(",") { quoteParamValue(it) })
                }
            }
            append(':')
            // A line break inside a raw value would break the content line; the escaped form is \n.
            append(property.value.replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n"))
        }

    /** RFC 6868 encoding (caret, double quote, line break), then double quotes around values with `:`, `;` or `,`. */
    private fun quoteParamValue(value: String): String {
        val clean = StringBuilder(value.length + 2)
        var i = 0
        while (i < value.length) {
            when (val c = value[i]) {
                '^' -> clean.append("^^")
                '"' -> clean.append("^'")
                '\n' -> clean.append("^n")
                '\r' -> {
                    clean.append("^n")
                    if (i + 1 < value.length && value[i + 1] == '\n') i++
                }
                else -> clean.append(c)
            }
            i++
        }
        val text = clean.toString()
        return if (text.any { it == ':' || it == ';' || it == ',' }) "\"$text\"" else text
    }

    private fun utf8Length(text: String): Int {
        var total = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            total += utf8Length(cp)
            i += Character.charCount(cp)
        }
        return total
    }

    private fun utf8Length(codePoint: Int): Int =
        when {
            codePoint < 0x80 -> 1
            codePoint < 0x800 -> 2
            codePoint < 0x10000 -> 3
            else -> 4
        }
}
