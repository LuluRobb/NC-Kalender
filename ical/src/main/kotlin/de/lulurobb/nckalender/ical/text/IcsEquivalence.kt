package de.lulurobb.nckalender.ical.text

import java.util.Locale

/**
 * Content equality of two iCalendar texts (M5, SY-08, docs/architektur.md 6.6; used by the sync to recognise a
 * lost response to an own upload and apparent conflicts, 7.5, 7.7).
 *
 * Two versions are the same if their component trees hold the same properties with the same values and
 * parameters, regardless of
 *
 * - folding and line ends
 * - the order of properties inside a component and the order of sub-components (VALARMs, VEVENTs)
 * - the order and the splitting of list properties (EXDATE, RDATE, CATEGORIES in one line or in several lines)
 * - the order of parameters and the case of enumerated parameter values (`PARTSTAT`, `ROLE`, `VALUE`, ...) and of
 *   the enumerated properties `ACTION`, `STATUS`, `CLASS`, `TRANSP`
 * - properties and parameters a server or another client adds or refreshes without a change of the event:
 *   `DTSTAMP`, `LAST-MODIFIED`, `SEQUENCE` and `PRODID` are not compared at all, and the parameter
 *   `SCHEDULE-STATUS` is ignored
 *
 * Everything else counts, `VALARM` content and every other parameter included. Lines the parser could not read
 * (blank lines, stray END) are not content, but text that is not part of a calendar is: all VCALENDARs of a
 * text are compared, and so is non-blank text before, between and after them.
 *
 * Deviations from the wording of 6.6 (review AP-10a): `SEQUENCE`, `LAST-MODIFIED` and `PRODID` are ignored too,
 * because a touch-only save by another client must not become a conflict.
 */
object IcsEquivalence {

    /** Properties that are not compared. */
    private val ignoredProperties = setOf("DTSTAMP", "LAST-MODIFIED", "SEQUENCE", "PRODID")

    /** Parameters that are not compared. */
    private val ignoredParameters = setOf("SCHEDULE-STATUS")

    /** Properties whose value is a comma separated list: split and sorted, merged over lines with equal parameters. */
    private val listProperties = setOf("EXDATE", "RDATE", "CATEGORIES", "RESOURCES", "FREEBUSY")

    /** Parameters with an enumerated value: compared in upper case. */
    private val enumeratedParameters = setOf(
        "VALUE", "PARTSTAT", "ROLE", "CUTYPE", "RSVP", "RELATED", "RELTYPE", "ENCODING", "FBTYPE", "RANGE", "SCHEDULE-AGENT",
    )

    /** Properties with an enumerated value: compared in upper case. */
    private val enumeratedProperties = setOf("ACTION", "STATUS", "CLASS", "TRANSP", "CALSCALE", "METHOD", "VERSION")

    /** True if both documents have the same content (see the class description). */
    fun sameContent(a: IcsDocument, b: IcsDocument): Boolean = canonical(a) == canonical(b)

    /** [sameContent] for two texts; texts without any VCALENDAR are equal only if they are identical. */
    fun sameContent(a: String, b: String): Boolean {
        if (a == b) return true
        return compareAll(parseAllOrNull(a), parseAllOrNull(b)) { false }
    }

    /** [sameContent] for two texts as bytes (what the network delivers). */
    fun sameContent(a: ByteArray, b: ByteArray): Boolean {
        if (a.contentEquals(b)) return true
        return compareAll(parseAllOrNull(a), parseAllOrNull(b)) { false }
    }

    private fun parseAllOrNull(text: String): List<IcsDocument>? =
        try {
            IcsParser.parseAll(text)
        } catch (_: IcsParseException) {
            null
        }

    private fun parseAllOrNull(bytes: ByteArray): List<IcsDocument>? =
        try {
            IcsParser.parseAll(bytes)
        } catch (_: IcsParseException) {
            null
        }

    /** No calendar on one side: equal only if both have none (and then the texts differ, [onBothUnreadable]). */
    private fun compareAll(a: List<IcsDocument>?, b: List<IcsDocument>?, onBothUnreadable: () -> Boolean): Boolean {
        if (a == null || b == null) return a == null && b == null && onBothUnreadable()
        if (a.size != b.size) return false
        return a.indices.all { canonical(a[it]) == canonical(b[it]) }
    }

    private fun canonical(document: IcsDocument): String =
        buildString {
            append(token(textLines(document.preamble))).append(canonical(document.root)).append(token(textLines(document.epilogue)))
        }

    /** The non-blank text lines outside of a calendar. */
    private fun textLines(lines: List<String>): String = lines.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /** A text that is equal for equal content: sorted property entries, then sorted sub-components. */
    internal fun canonical(component: IcsComponent): String {
        val properties = ArrayList<String>()
        val lists = LinkedHashMap<String, MutableList<String>>()
        for (property in component.children.filterIsInstance<IcsProperty>()) {
            if (property.name in ignoredProperties) continue
            val params = property.params.filter { it.name !in ignoredParameters }.sortedBy { it.name }
            val header = token(property.name) + params.joinToString("") { token(it.name) + tokens(parameterValues(it)) } + "|"
            if (property.name in listProperties) {
                lists.getOrPut(header) { ArrayList() }.addAll(splitList(property.value))
            } else {
                val value = if (property.name in enumeratedProperties) property.value.uppercase(Locale.ROOT) else property.value
                properties.add(header + token(value))
            }
        }
        for ((header, items) in lists) properties.add(header + tokens(items.sorted()))
        properties.sort()
        val children = component.children.filterIsInstance<IcsComponent>().map { canonical(it) }.sorted()
        return "B" + token(component.name) + properties.joinToString("") + children.joinToString("") + "E"
    }

    private fun parameterValues(param: IcsParameter): List<String> =
        if (param.name in enumeratedParameters) param.values.map { it.uppercase(Locale.ROOT) } else param.values

    /** Splits a list value at commas that are not escaped; a plain value without commas is one item. */
    private fun splitList(value: String): List<String> {
        val items = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < value.length) {
            when (value[i]) {
                '\\' -> i++
                ',' -> {
                    items.add(value.substring(start, i).trim())
                    start = i + 1
                }
            }
            i++
        }
        items.add(value.substring(start).trim())
        return items.filter { it.isNotEmpty() }
    }

    /** Length-prefixed, so no content can look like a delimiter. */
    private fun token(text: String): String = "${text.length}:$text;"

    private fun tokens(values: List<String>): String = "[" + values.joinToString("") { token(it) } + "]"
}
