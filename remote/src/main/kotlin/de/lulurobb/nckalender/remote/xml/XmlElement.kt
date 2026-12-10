package de.lulurobb.nckalender.remote.xml

/**
 * A small read-only XML element, built from the pull parser for one response element at a time.
 *
 * @property namespace namespace URI, empty if none.
 * @property text the text directly inside this element (concatenated, not trimmed).
 */
internal class XmlElement(
    val namespace: String,
    val name: String,
    val attributes: Map<String, String>,
    val children: List<XmlElement>,
    val text: String,
) {
    fun child(namespace: String, name: String): XmlElement? =
        children.firstOrNull { it.namespace == namespace && it.name == name }

    fun children(namespace: String, name: String): List<XmlElement> =
        children.filter { it.namespace == namespace && it.name == name }

    fun has(namespace: String, name: String): Boolean = child(namespace, name) != null

    /** Trimmed text, or null if blank. */
    val trimmedText: String? get() = text.trim().takeIf { it.isNotEmpty() }

    /** All descendants (depth first) with the given local name, in any namespace. */
    fun descendants(localName: String): List<XmlElement> =
        children.flatMap { child -> (if (child.name == localName) listOf(child) else emptyList()) + child.descendants(localName) }

    /** Text of the first `DAV:href` child, trimmed. */
    val hrefText: String? get() = child(DavNs.DAV, "href")?.trimmedText
}
