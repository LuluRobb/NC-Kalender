package de.lulurobb.nckalender.remote.xml

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.InputStream

/** One `DAV:propstat`: the status code (0 if unreadable) and its `DAV:prop` element. */
internal class Propstat(val status: Int, val prop: XmlElement?) {
    val ok: Boolean get() = status in 200..299
}

/**
 * One `DAV:response` of a multistatus.
 *
 * @property href the raw href as sent (not normalized).
 * @property status the response-level status (sync-collection reports deleted resources like this), or null.
 */
internal class DavResponse(val href: String, val status: Int?, val propstats: List<Propstat>) {
    /** First property with this name inside a successful propstat, or null (missing, or only in a 404 propstat). */
    fun property(namespace: String, name: String): XmlElement? =
        propstats.firstNotNullOfOrNull { if (it.ok) it.prop?.child(namespace, name) else null }

    /** True if any status of this response (response level or propstat) is a 5xx. */
    val hasServerError: Boolean get() = (status ?: 0) >= 500 || propstats.any { it.status >= 500 }

    /** True if the response says "gone": 404 on the response level, or a 404 propstat and no successful one. */
    val isNotFound: Boolean get() = status == 404 || (propstats.isNotEmpty() && propstats.none { it.ok } && propstats.all { it.status == 404 })
}

/** A parsed `DAV:multistatus`. [syncToken] is the `DAV:sync-token` of a sync-collection answer. */
internal class Multistatus(val responses: List<DavResponse>, val syncToken: String?)

/**
 * Reads a `DAV:multistatus` with the injected pull parser (architektur 4, 7.4).
 *
 * Every `DAV:response` becomes a [DavResponse] with its propstats. Namespace prefixes do not matter, only the
 * namespace URIs. Malformed XML, a different root element and nesting deeper than [MAX_DEPTH] raise
 * [XmlPullParserException]; the caller turns that into a protocol failure (no content is kept).
 */
internal object MultistatusReader {

    /** Nesting limit, protects against stack exhaustion by hostile answers. */
    const val MAX_DEPTH = 64

    fun read(parser: XmlPullParser, input: InputStream): Multistatus {
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(input, null)
        var event = parser.next()
        while (event != XmlPullParser.START_TAG) {
            if (event == XmlPullParser.END_DOCUMENT) throw XmlPullParserException("no root element")
            event = parser.next()
        }
        if (parser.namespace != DavNs.DAV || parser.name != "multistatus") throw XmlPullParserException("not a multistatus")

        val responses = ArrayList<DavResponse>()
        var syncToken: String? = null
        while (true) {
            event = parser.next()
            if (event == XmlPullParser.END_TAG || event == XmlPullParser.END_DOCUMENT) break
            if (event != XmlPullParser.START_TAG) continue
            val element = readElement(parser, 2)
            when {
                element.namespace == DavNs.DAV && element.name == "response" -> responses += toResponse(element)
                element.namespace == DavNs.DAV && element.name == "sync-token" -> syncToken = element.trimmedText
            }
        }
        return Multistatus(responses, syncToken)
    }

    /** Reads the element the parser stands on (a START_TAG) up to and including its END_TAG. */
    fun readElement(parser: XmlPullParser, depth: Int): XmlElement {
        if (depth > MAX_DEPTH) throw XmlPullParserException("nesting too deep")
        val namespace = parser.namespace.orEmpty()
        val name = parser.name
        val attributes = if (parser.attributeCount == 0) {
            emptyMap()
        } else {
            (0 until parser.attributeCount).associate { parser.getAttributeName(it) to parser.getAttributeValue(it) }
        }
        val children = ArrayList<XmlElement>()
        val text = StringBuilder()
        while (true) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> children += readElement(parser, depth + 1)
                XmlPullParser.TEXT -> text.append(parser.text)
                XmlPullParser.END_TAG -> return XmlElement(namespace, name, attributes, children, text.toString())
                XmlPullParser.END_DOCUMENT -> throw XmlPullParserException("unexpected end of document")
                else -> Unit
            }
        }
    }

    private fun toResponse(element: XmlElement): DavResponse {
        val href = element.hrefText.orEmpty()
        val status = element.child(DavNs.DAV, "status")?.trimmedText?.let(::statusCode)
        val propstats = element.children(DavNs.DAV, "propstat").map { propstat ->
            Propstat(
                status = propstat.child(DavNs.DAV, "status")?.trimmedText?.let(::statusCode) ?: 0,
                prop = propstat.child(DavNs.DAV, "prop"),
            )
        }
        return DavResponse(href, status, propstats)
    }

    /** `HTTP/1.1 404 Not Found` gives 404; anything unreadable gives 0. */
    fun statusCode(statusLine: String): Int =
        statusLine.trim().split(' ', limit = 3).getOrNull(1)?.toIntOrNull() ?: 0
}

/** Reads a small XML document (for example a DAV error body) into one element tree. */
internal fun readRootElement(parser: XmlPullParser, input: InputStream): XmlElement {
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    parser.setInput(input, null)
    var event = parser.next()
    while (event != XmlPullParser.START_TAG) {
        if (event == XmlPullParser.END_DOCUMENT) throw XmlPullParserException("no root element")
        event = parser.next()
    }
    return MultistatusReader.readElement(parser, 1)
}
