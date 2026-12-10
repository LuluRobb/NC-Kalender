package de.lulurobb.nckalender.ical.text

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Tolerant, lossless iCalendar parser (TE-13, docs/architektur.md 6.2).
 *
 * Entry points: [parse] and [parseAll] for raw bytes (what the network layer delivers) and for text that is
 * already decoded.
 *
 * Lines and folding
 * - Line ends are CRLF and LF. A lone CR is a line end only if the input contains no LF at all (old CR-only
 *   files); otherwise it is part of the content.
 * - A line starting with space or tab continues the previous one (one whitespace character is removed).
 *
 * Bytes (the safe path): the bytes are split into physical lines and unfolded as bytes, so a fold inside a
 * multi-byte UTF-8 character (a producer mistake that RFC 5545 3.1 warns about) is repaired. Every logical
 * line is then decoded on its own: strict UTF-8, and per line a fallback to windows-1252 if it is not valid
 * UTF-8. A property whose physical lines are all valid UTF-8 keeps its original lines and is written back
 * identically. A property that needed the repair or the fallback is marked as new, so the writer emits its
 * correct content with proper folding: content-equal to the source, but the fold positions (and for the
 * fallback the byte encoding) differ. This is the accepted normalisation.
 *
 * Tolerance
 * - A missing END at the end of the text is added on write; a mismatching END closes the open components up
 *   to the component of that name.
 * - Everything that cannot be read stays in the tree unchanged as [IcsUnparsed]: blank lines, lines without a
 *   colon, an END without an open component of that name, a BEGIN without a name, and every BEGIN beyond the
 *   nesting limit [MAX_NESTING_DEPTH] (so hostile input cannot overflow the stack).
 * - Unknown properties and components stay unchanged in the tree.
 */
object IcsParser {

    /** Components nested deeper than this (the VCALENDAR counts as level 1) stay unparsed lines. */
    const val MAX_NESTING_DEPTH = 32

    /** Parses the first VCALENDAR; everything after it is kept as trailing lines. Throws if there is none. */
    fun parse(text: String): IcsDocument = build(groupsOfText(text), all = false).first()

    /** Parses every VCALENDAR of the text into its own document (concatenated exports, IM-02). */
    fun parseAll(text: String): List<IcsDocument> = build(groupsOfText(text), all = true)

    /** Like [parse] for raw bytes: unfolds on bytes and decodes line by line (see the class description). */
    fun parse(bytes: ByteArray): IcsDocument = build(groupsOfBytes(bytes), all = false).first()

    /** Like [parseAll] for raw bytes. */
    fun parseAll(bytes: ByteArray): List<IcsDocument> = build(groupsOfBytes(bytes), all = true)

    private const val BOM = "\uFEFF"

    /** A logical line: its physical lines (null = needs re-serialisation) and the unfolded text. */
    private class Group(val raw: List<String>?, val text: String) {
        fun rawOrText(): List<String> = raw ?: listOf(text)
    }

    private class Lines(val groups: List<Group>, val endsWithLineBreak: Boolean)

    private class ContentLine(val name: String, val params: List<IcsParameter>, val value: String)

    // ---- stage 1a: text ----

    private fun groupsOfText(text: String): Lines {
        val source = if (text.startsWith(BOM)) text.substring(1) else text
        val hasLf = source.indexOf('\n') >= 0
        val physical = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < source.length) {
            val c = source[i]
            if (c == '\n' || (c == '\r' && (!hasLf || (i + 1 < source.length && source[i + 1] == '\n')))) {
                physical.add(source.substring(start, i))
                if (c == '\r' && i + 1 < source.length && source[i + 1] == '\n') i++
                start = i + 1
            }
            i++
        }
        val terminated = start >= source.length
        if (!terminated) physical.add(source.substring(start))

        val groups = ArrayList<Group>()
        var current = ArrayList<String>()
        for (line in physical) {
            if (current.isNotEmpty() && line.isNotEmpty() && (line[0] == ' ' || line[0] == '\t')) {
                current.add(line)
            } else {
                if (current.isNotEmpty()) groups.add(textGroup(current))
                current = arrayListOf(line)
            }
        }
        if (current.isNotEmpty()) groups.add(textGroup(current))
        return Lines(groups, terminated || source.isEmpty())
    }

    private fun textGroup(lines: List<String>): Group {
        val text = if (lines.size == 1) lines[0] else buildString {
            append(lines[0])
            for (k in 1 until lines.size) append(lines[k], 1, lines[k].length)
        }
        return Group(lines, text)
    }

    // ---- stage 1b: bytes ----

    private fun groupsOfBytes(input: ByteArray): Lines {
        val bytes = if (input.size >= 3 && input[0] == 0xEF.toByte() && input[1] == 0xBB.toByte() && input[2] == 0xBF.toByte()) {
            input.copyOfRange(3, input.size)
        } else {
            input
        }
        val hasLf = bytes.contains('\n'.code.toByte())
        // Physical lines as [from, to) ranges.
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        var start = 0
        var i = 0
        val lf = '\n'.code.toByte()
        val cr = '\r'.code.toByte()
        while (i < bytes.size) {
            val b = bytes[i]
            val crlf = b == cr && i + 1 < bytes.size && bytes[i + 1] == lf
            if (b == lf || crlf || (b == cr && !hasLf)) {
                starts.add(start)
                ends.add(i)
                if (crlf) i++
                start = i + 1
            }
            i++
        }
        val terminated = start >= bytes.size
        if (!terminated) {
            starts.add(start)
            ends.add(bytes.size)
        }

        val groups = ArrayList<Group>()
        var first = 0
        while (first < starts.size) {
            var last = first + 1
            while (last < starts.size && ends[last] > starts[last] && (bytes[starts[last]] == ' '.code.toByte() || bytes[starts[last]] == '\t'.code.toByte())) last++
            groups.add(byteGroup(bytes, starts, ends, first, last))
            first = last
        }
        return Lines(groups, terminated || bytes.isEmpty())
    }

    /** Lines [first, last) of the byte ranges form one logical line. */
    private fun byteGroup(bytes: ByteArray, starts: List<Int>, ends: List<Int>, first: Int, last: Int): Group {
        val decoded = ArrayList<String>(last - first)
        var allValid = true
        for (k in first until last) {
            val line = decodeStrict(bytes, starts[k], ends[k])
            if (line == null) {
                allValid = false
                break
            }
            decoded.add(line)
        }
        if (allValid) return textGroup(decoded)

        // Unfold on bytes, then decode the whole logical line.
        val logical = ByteArrayOutputStream()
        for (k in first until last) {
            val from = if (k == first) starts[k] else starts[k] + 1
            logical.write(bytes, from, ends[k] - from)
        }
        val joined = logical.toByteArray()
        val text = decodeStrict(joined, 0, joined.size) ?: decodeWindows1252(joined)
        return Group(null, text)
    }

    private fun decodeStrict(bytes: ByteArray, from: Int, to: Int): String? {
        var ascii = true
        for (k in from until to) {
            if (bytes[k] < 0) {
                ascii = false
                break
            }
        }
        if (ascii) return String(bytes, from, to - from, Charsets.ISO_8859_1)
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, from, to - from))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }

    /** windows-1252; the five undefined bytes keep their ISO-8859-1 meaning. */
    private fun decodeWindows1252(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(if (v in 0x80..0x9F) CP1252_HIGH[v - 0x80] else v.toChar())
        }
        return sb.toString()
    }

    private val CP1252_HIGH: CharArray = charArrayOf(
        '\u20AC', '\u0081', '\u201A', '\u0192', '\u201E', '\u2026', '\u2020', '\u2021',
        '\u02C6', '\u2030', '\u0160', '\u2039', '\u0152', '\u008D', '\u017D', '\u008F',
        '\u0090', '\u2018', '\u2019', '\u201C', '\u201D', '\u2022', '\u2013', '\u2014',
        '\u02DC', '\u2122', '\u0161', '\u203A', '\u0153', '\u009D', '\u017E', '\u0178',
    )

    // ---- stage 2: the tree ----

    /** A calendar under construction. */
    private class Open(val root: IcsComponent, val preamble: List<String>) {
        val stack = ArrayList<IcsComponent>().also { it.add(root) }

        /** Names of BEGIN lines beyond the nesting limit that are still open. */
        val overflow = ArrayList<String>()
    }

    private fun build(lines: Lines, all: Boolean): List<IcsDocument> {
        val documents = ArrayList<IcsDocument>()
        var open: Open? = null
        var outside = ArrayList<String>()

        fun finish(current: Open) {
            val document = IcsDocument(current.root)
            document.preamble = current.preamble
            documents.add(document)
        }

        for (group in lines.groups) {
            val line = parseContentLine(group.text)
            val current = open
            if (current == null) {
                val startsCalendar = (all || documents.isEmpty()) && line != null && line.name == "BEGIN" &&
                    line.value.trim().equals("VCALENDAR", ignoreCase = true)
                if (startsCalendar) {
                    val root = IcsComponent(line.value.trim())
                    root.beginLines = group.raw
                    open = Open(root, outside)
                    outside = ArrayList()
                } else {
                    outside.addAll(group.rawOrText())
                }
                continue
            }
            val top = current.stack.last()
            val name = line?.value?.trim().orEmpty()
            when {
                line != null && line.name == "BEGIN" && name.isNotEmpty() -> {
                    if (current.stack.size >= MAX_NESTING_DEPTH) {
                        current.overflow.add(name)
                        top.children.add(IcsUnparsed(group.rawOrText()))
                    } else {
                        val component = IcsComponent(name)
                        component.beginLines = group.raw
                        top.children.add(component)
                        current.stack.add(component)
                    }
                }
                line != null && line.name == "END" && name.isNotEmpty() -> {
                    val lastOverflow = current.overflow.lastOrNull()
                    val index = current.stack.indexOfLast { it.name.equals(name, ignoreCase = true) }
                    if (lastOverflow != null && lastOverflow.equals(name, ignoreCase = true)) {
                        current.overflow.removeAt(current.overflow.size - 1)
                        top.children.add(IcsUnparsed(group.rawOrText()))
                    } else if (index >= 0) {
                        // Components above the match were never closed: their END is added on write.
                        current.overflow.clear()
                        while (current.stack.size > index + 1) current.stack.removeAt(current.stack.size - 1)
                        current.stack.removeAt(index).endLines = group.raw
                        if (index == 0) {
                            finish(current)
                            open = null
                        }
                    } else {
                        top.children.add(IcsUnparsed(group.rawOrText()))
                    }
                }
                line != null && line.name != "BEGIN" && line.name != "END" ->
                    top.children.add(IcsProperty(line.name, line.params, line.value, group.raw))
                else -> top.children.add(IcsUnparsed(group.rawOrText()))
            }
        }

        open?.let { finish(it) }
        if (documents.isEmpty()) throw IcsParseException("No VCALENDAR component found")
        // Trailing text belongs to the last document; the missing final line break too.
        documents.last().epilogue = outside
        documents.last().endsWithLineBreak = lines.endsWithLineBreak
        return documents
    }

    // ---- content lines ----

    /** Splits an unfolded line into name, parameters and value; null if it has no valid shape. */
    private fun parseContentLine(line: String): ContentLine? {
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
            val paramName = line.substring(nameStart, i).trim()
            val values = ArrayList<String>()
            if (i < line.length && line[i] == '=') {
                i++
                while (true) {
                    // A value is a sequence of quoted and unquoted pieces (lenient: text after a closing
                    // quote belongs to the value, an unclosed quote is an ordinary character).
                    val sb = StringBuilder()
                    while (i < line.length && line[i] != ',' && line[i] != ';' && line[i] != ':') {
                        if (line[i] == '"') {
                            val close = line.indexOf('"', i + 1)
                            if (close >= 0) {
                                sb.append(line, i + 1, close)
                                i = close + 1
                                continue
                            }
                        }
                        sb.append(line[i])
                        i++
                    }
                    values.add(decodeParamValue(sb.toString()))
                    if (i < line.length && line[i] == ',') i++ else break
                }
            }
            params.add(IcsParameter(paramName, values))
        }
        if (i >= line.length || line[i] != ':') return null
        return ContentLine(name, params, line.substring(i + 1))
    }

    /** RFC 6868: `^n` is a line break, `^'` a double quote, `^^` a caret; other carets stay. */
    private fun decodeParamValue(raw: String): String {
        if (raw.indexOf('^') < 0) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '^' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    'n', 'N' -> sb.append('\n')
                    '\'' -> sb.append('"')
                    '^' -> sb.append('^')
                    else -> sb.append(c).append(raw[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
