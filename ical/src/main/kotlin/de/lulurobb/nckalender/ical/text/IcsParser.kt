package de.lulurobb.nckalender.ical.text

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Tolerant, lossless iCalendar parser (TE-13, docs/architektur.md 6.2).
 *
 * - Line ends CRLF, LF or CR; a line starting with space or tab continues the previous one.
 * - Missing END at the end of the text is added on write; a mismatching END closes the open components up to
 *   the component of that name; an END without any matching open component is dropped.
 * - Everything else stays in the tree unchanged: unknown properties, unknown components, lines that are not
 *   valid content lines (kept as [IcsUnparsed]).
 */
object IcsParser {

    /** Parses [text]; a leading byte order mark is removed. Throws [IcsParseException] if there is no VCALENDAR. */
    fun parse(text: String): IcsDocument {
        val source = if (text.startsWith(BOM)) text.substring(1) else text
        val (physical, endsWithLineBreak) = splitPhysicalLines(source)
        val groups = groupLogicalLines(physical)

        val preamble = ArrayList<String>()
        val epilogue = ArrayList<String>()
        val stack = ArrayList<IcsComponent>()
        var root: IcsComponent? = null
        var closed = false

        for (group in groups) {
            val line = parseContentLine(group)
            when {
                root == null -> {
                    if (line is ContentLine && line.name == "BEGIN" && line.value.trim().equals("VCALENDAR", ignoreCase = true)) {
                        val component = IcsComponent(line.value.trim())
                        component.beginLines = group.raw
                        root = component
                        stack.add(component)
                    } else {
                        preamble.addAll(group.raw)
                    }
                }
                closed -> epilogue.addAll(group.raw)
                line is ContentLine && line.name == "BEGIN" -> {
                    val component = IcsComponent(line.value.trim())
                    component.beginLines = group.raw
                    stack.last().children.add(component)
                    stack.add(component)
                }
                line is ContentLine && line.name == "END" -> {
                    val target = line.value.trim()
                    val index = stack.indexOfLast { it.name.equals(target, ignoreCase = true) }
                    if (index >= 0) {
                        // Components above the match were never closed: their END is added on write.
                        while (stack.size > index + 1) stack.removeAt(stack.size - 1)
                        stack.removeAt(index).endLines = group.raw
                        if (index == 0) closed = true
                    }
                }
                line is ContentLine ->
                    stack.last().children.add(IcsProperty(line.name, line.params, line.value, group.raw))
                else -> stack.last().children.add(IcsUnparsed(group.raw))
            }
        }

        val calendar = root ?: throw IcsParseException("No VCALENDAR component found")
        val document = IcsDocument(calendar)
        document.preamble = preamble
        document.epilogue = epilogue
        document.endsWithLineBreak = endsWithLineBreak
        return document
    }

    /**
     * Decodes UTF-8 (with a fallback to ISO-8859-1 for invalid UTF-8, so no character is replaced by a
     * placeholder) and parses the text.
     */
    fun parse(bytes: ByteArray): IcsDocument = parse(decode(bytes))

    internal fun decode(bytes: ByteArray): String =
        try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charsets.ISO_8859_1)
        }

    private const val BOM = "\uFEFF"

    /** A logical line: its physical lines and the unfolded text. */
    private class Group(val raw: List<String>, val text: String)

    private class ContentLine(val name: String, val params: List<IcsParameter>, val value: String)

    /** Splits at CRLF, LF and CR. The flag tells whether the last line was terminated. */
    private fun splitPhysicalLines(text: String): Pair<List<String>, Boolean> {
        val lines = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\n' || c == '\r') {
                lines.add(text.substring(start, i))
                if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                start = i + 1
            }
            i++
        }
        val terminated = start >= text.length
        if (!terminated) lines.add(text.substring(start))
        return lines to (terminated || text.isEmpty())
    }

    private fun groupLogicalLines(physical: List<String>): List<Group> {
        val groups = ArrayList<Group>()
        var raw = ArrayList<String>()
        var text = StringBuilder()
        for (line in physical) {
            val continuation = raw.isNotEmpty() && line.isNotEmpty() && (line[0] == ' ' || line[0] == '\t')
            if (continuation) {
                raw.add(line)
                text.append(line, 1, line.length)
            } else {
                if (raw.isNotEmpty()) groups.add(Group(raw, text.toString()))
                raw = arrayListOf(line)
                text = StringBuilder(line)
            }
        }
        if (raw.isNotEmpty()) groups.add(Group(raw, text.toString()))
        return groups
    }

    /** Splits an unfolded line into name, parameters and value; null if it has no valid shape. */
    private fun parseContentLine(group: Group): ContentLine? {
        val line = group.text
        var i = 0
        while (i < line.length && line[i] != ';' && line[i] != ':') i++
        if (i >= line.length || i == 0) return null
        val name = line.substring(0, i).trim().uppercase()
        if (name.isEmpty()) return null

        val params = ArrayList<IcsParameter>()
        while (i < line.length && line[i] == ';') {
            i++
            val nameStart = i
            while (i < line.length && line[i] != '=' && line[i] != ';' && line[i] != ':') i++
            val paramName = line.substring(nameStart, i).trim().uppercase()
            val values = ArrayList<String>()
            if (i < line.length && line[i] == '=') {
                i++
                while (true) {
                    if (i < line.length && line[i] == '"') {
                        val close = line.indexOf('"', i + 1)
                        val end = if (close < 0) line.length else close
                        values.add(line.substring(i + 1, end))
                        i = if (close < 0) line.length else close + 1
                    } else {
                        val valueStart = i
                        while (i < line.length && line[i] != ',' && line[i] != ';' && line[i] != ':') i++
                        values.add(line.substring(valueStart, i))
                    }
                    if (i < line.length && line[i] == ',') i++ else break
                }
            }
            params.add(IcsParameter(paramName, values))
        }
        if (i >= line.length || line[i] != ':') return null
        return ContentLine(name, params, line.substring(i + 1))
    }
}
