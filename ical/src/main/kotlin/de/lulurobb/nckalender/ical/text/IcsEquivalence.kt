package de.lulurobb.nckalender.ical.text

/**
 * Content equality of two iCalendar texts (M5, docs/architektur.md 6.6; used by the sync to recognise a lost
 * response to an own upload and apparent conflicts, 7.5, 7.7).
 *
 * Two versions are the same if their component trees hold the same properties with the same values and
 * parameters, regardless of folding, line ends, the order of properties inside a component, the order of
 * sub-components, and the value of DTSTAMP (a DTSTAMP line is not compared at all, so a server that adds or
 * refreshes it does not matter). Everything else counts, `LAST-MODIFIED` and `SEQUENCE` included, and properties
 * of unknown kinds as well. Lines the parser could not read (blank lines, stray END) are not content.
 *
 * Deviation from the wording of 6.6: the order of sub-components (for example VALARMs, VEVENTs) does not matter
 * either. A server that re-serializes an object may reorder them, and the content is the same.
 */
object IcsEquivalence {

    /** True if both documents have the same content (see the class description). */
    fun sameContent(a: IcsDocument, b: IcsDocument): Boolean = canonical(a.root) == canonical(b.root)

    /** [sameContent] for two texts; texts without any VCALENDAR are equal only if they are identical. */
    fun sameContent(a: String, b: String): Boolean {
        val first = try {
            IcsParser.parse(a)
        } catch (_: IcsParseException) {
            null
        }
        val second = try {
            IcsParser.parse(b)
        } catch (_: IcsParseException) {
            null
        }
        if (first == null || second == null) return first == null && second == null && a == b
        return sameContent(first, second)
    }

    /** [sameContent] for two texts as bytes (what the network delivers). */
    fun sameContent(a: ByteArray, b: ByteArray): Boolean {
        val first = try {
            IcsParser.parse(a)
        } catch (_: IcsParseException) {
            null
        }
        val second = try {
            IcsParser.parse(b)
        } catch (_: IcsParseException) {
            null
        }
        if (first == null || second == null) return first == null && second == null && a.contentEquals(b)
        return sameContent(first, second)
    }

    /** A text that is equal for equal content: sorted property lines, then sorted sub-components. */
    internal fun canonical(component: IcsComponent): String {
        val properties = component.children
            .filterIsInstance<IcsProperty>()
            .filter { it.name != "DTSTAMP" }
            .map { canonical(it) }
            .sorted()
        val children = component.children.filterIsInstance<IcsComponent>().map { canonical(it) }.sorted()
        return buildString {
            append("BEGIN:").append(component.name).append('\n')
            properties.forEach { append(it).append('\n') }
            children.forEach { append(it) }
            append("END:").append(component.name).append('\n')
        }
    }

    private fun canonical(property: IcsProperty): String =
        buildString {
            append(property.name)
            // Parameter order does not matter; the values of one parameter keep their order.
            for (param in property.params.sortedBy { it.name }) {
                append(';').append(param.name).append('=').append(param.values.joinToString(",") { it.replace("\\", "\\\\").replace(",", "\\,") })
            }
            append(':').append(property.value)
        }
}
