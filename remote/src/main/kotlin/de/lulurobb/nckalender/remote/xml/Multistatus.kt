package de.lulurobb.nckalender.remote.xml

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.BufferedInputStream
import java.io.InputStream

/** One `DAV:propstat`: the status code (0 if unreadable) and its `DAV:prop` element. */
internal class Propstat(val status: Int, val prop: XmlElement?) {
    val ok: Boolean get() = status in 200..299
}

/**
 * One href of a `DAV:response`. RFC 4918 allows several hrefs with one status; each of them becomes its own
 * [DavResponse] that shares the status and the propstats.
 *
 * @property href the raw href as sent (not normalized).
 * @property status the response-level status, or null. A deletion in sync-collection is a response-level 404, nothing else.
 */
internal class DavResponse(val href: String, val status: Int?, val propstats: List<Propstat>) {
    /** First property with this name inside a successful propstat, or null (missing, or only in a non-2xx propstat). */
    fun property(namespace: String, name: String): XmlElement? =
        propstats.firstNotNullOfOrNull { if (it.ok) it.prop?.child(namespace, name) else null }

    /** True if any status of this response (response level or propstat) is a 5xx. */
    val hasServerError: Boolean get() = (status ?: 0) >= 500 || propstats.any { it.status >= 500 }

    /** True only for a response-level 404. A 404 propstat means "property not found", the resource exists (RFC 4918). */
    val isNotFound: Boolean get() = status == 404
}

/** A parsed `DAV:multistatus` (all responses in memory; for small answers only). [syncToken] is the `DAV:sync-token`. */
internal class Multistatus(val responses: List<DavResponse>, val syncToken: String?)

/** The answer is bigger than the limits allow (text characters or elements). */
internal class TooLargeException : XmlPullParserException("answer too large")

/**
 * Reads a `DAV:multistatus` with the injected pull parser (architektur 4, 7.4), one `DAV:response` at a time.
 *
 * - **Complete or failed.** The answer counts only if the root end tag was read; end of document before that is an
 *   [XmlPullParserException] (a cut answer must never look like a short one).
 * - **No DTD.** The parser's document declaration processing and relaxed mode are switched off (each in its own
 *   try, because parsers differ), and any DOCTYPE token is refused outright, so no entity can be defined.
 * - **Bounded.** At most [MAX_TEXT_CHARS] characters of text in the whole answer, at most [MAX_ELEMENTS_PER_RESPONSE]
 *   elements inside one response and nesting of at most [MAX_DEPTH]; beyond that [TooLargeException] or a plain
 *   [XmlPullParserException]. Worst case in memory: the text budget twice (UTF-16 tree of one response plus the bytes
 *   the caller keeps), about 40 MB with [MAX_TEXT_CHARS] of 8 million, plus the elements of one response.
 * - **Encoding.** A body with a BOM or an XML declaration with an encoding is decoded as declared; otherwise UTF-8 is
 *   passed to the parser explicitly, never the platform charset.
 * - Namespace prefixes do not matter, only the namespace URIs. A response without any href is refused.
 * - Literal CR LF inside text arrives as LF (XML line end normalisation). Only a character reference (`&#13;`) keeps a CR.
 */
internal object MultistatusReader {

    /** Nesting limit, protects against stack exhaustion by hostile answers. */
    const val MAX_DEPTH = 64

    /** Characters of text (element content, CDATA, references) accepted in one answer. */
    const val MAX_TEXT_CHARS = 8L * 1024 * 1024

    /** Elements accepted inside one response. */
    const val MAX_ELEMENTS_PER_RESPONSE = 5_000

    private const val RELAXED = "http" + "://xmlpull.org/v1/doc/features.html#relaxed"
    private val declaredEncoding = Regex("^<[?]xml[^>]*?encoding[ \t\r\n]*=[ \t\r\n]*[\"']([A-Za-z][A-Za-z0-9._-]*)[\"']")

    /** Collects all responses. For small answers (PROPFIND). */
    fun readAll(parser: XmlPullParser, input: InputStream): Multistatus {
        val responses = ArrayList<DavResponse>()
        val token = read(parser, input) { responses += it }
        return Multistatus(responses, token)
    }

    /** Hands every response to [sink] as soon as it is read and returns the `DAV:sync-token`, if any. */
    fun read(parser: XmlPullParser, input: InputStream, sink: (DavResponse) -> Unit): String? {
        configure(parser)
        val budget = Budget()
        val recorder = TailRecorder(input)
        openInput(parser, recorder)
        var event = parser.nextToken()
        while (event != XmlPullParser.START_TAG) {
            if (event == XmlPullParser.END_DOCUMENT) throw XmlPullParserException("no root element")
            if (event == XmlPullParser.DOCDECL) throw XmlPullParserException("document type declaration refused")
            event = parser.nextToken()
        }
        if (parser.namespace != DavNs.DAV || parser.name != "multistatus") throw XmlPullParserException("not a multistatus")

        var syncToken: String? = null
        while (true) {
            when (parser.nextToken()) {
                XmlPullParser.START_TAG -> {
                    budget.elements = 0
                    val element = readElement(parser, 2, budget)
                    when {
                        element.namespace == DavNs.DAV && element.name == "response" -> toResponses(element).forEach(sink)
                        element.namespace == DavNs.DAV && element.name == "sync-token" -> syncToken = element.trimmedText
                    }
                }
                XmlPullParser.END_TAG -> {
                    // The root element is closed. A relaxed parser closes open elements at the end of the data by itself, so the
                    // bytes themselves must end with the root end tag, too.
                    verifyRootEndTag(recorder)
                    return syncToken
                }
                XmlPullParser.END_DOCUMENT -> throw XmlPullParserException("root element not closed")
                XmlPullParser.DOCDECL -> throw XmlPullParserException("document type declaration refused")
                XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> budget.text(parser.text?.length ?: 0)
                else -> Unit
            }
        }
    }

    private class Budget {
        var textChars = 0L
        var elements = 0

        fun text(count: Int) {
            textChars += count
            if (textChars > MAX_TEXT_CHARS) throw TooLargeException()
        }

        fun element() {
            if (++elements > MAX_ELEMENTS_PER_RESPONSE) throw TooLargeException()
        }
    }

    private fun configure(parser: XmlPullParser) {
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        } catch (_: XmlPullParserException) {
            // This parser has no such switch; any DOCDECL token is refused below.
        }
        try {
            parser.setFeature(RELAXED, false)
        } catch (_: XmlPullParserException) {
            // Same: the completeness check does not depend on it.
        }
    }

    /** Looks at the first bytes: BOM or declared encoding leaves the choice to the parser, else UTF-8 is set explicitly. */
    private fun openInput(parser: XmlPullParser, input: InputStream) {
        val stream = BufferedInputStream(input, 512)
        stream.mark(300)
        val head = ByteArray(256)
        var n = 0
        while (n < head.size) {
            val r = stream.read(head, n, head.size - n)
            if (r < 0) break
            n += r
        }
        stream.reset()
        val bom = n >= 2 && ((head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte()) || (head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte())) ||
            n >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte() ||
            n >= 2 && (head[0] == 0.toByte() || head[1] == 0.toByte()) // UTF-16 without BOM
        val declared = declaredEncoding.containsMatchIn(String(head, 0, n, Charsets.ISO_8859_1))
        parser.setInput(stream, if (bom || declared) null else "UTF-8")
    }

    /** Reads the element the parser stands on (a START_TAG) up to and including its END_TAG. */
    private fun readElement(parser: XmlPullParser, depth: Int, budget: Budget): XmlElement {
        if (depth > MAX_DEPTH) throw XmlPullParserException("nesting too deep")
        budget.element()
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
            when (parser.nextToken()) {
                XmlPullParser.START_TAG -> children += readElement(parser, depth + 1, budget)
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    val part = parser.text.orEmpty()
                    budget.text(part.length)
                    text.append(part)
                }
                XmlPullParser.ENTITY_REF -> {
                    // Predefined entities and character references have a replacement text; anything else is unknown.
                    val part = parser.text ?: throw XmlPullParserException("unknown entity")
                    budget.text(part.length)
                    text.append(part)
                }
                XmlPullParser.END_TAG -> return XmlElement(namespace, name, attributes, children, text.toString())
                XmlPullParser.END_DOCUMENT -> throw XmlPullParserException("unexpected end of document")
                XmlPullParser.DOCDECL -> throw XmlPullParserException("document type declaration refused")
                else -> Unit
            }
        }
    }

    private fun toResponses(element: XmlElement): List<DavResponse> {
        val hrefs = element.children(DavNs.DAV, "href").mapNotNull { it.trimmedText }
        if (hrefs.isEmpty()) throw XmlPullParserException("response without href")
        val status = element.child(DavNs.DAV, "status")?.trimmedText?.let(::statusCode)
        val propstats = element.children(DavNs.DAV, "propstat").map { propstat ->
            Propstat(
                status = propstat.child(DavNs.DAV, "status")?.trimmedText?.let(::statusCode) ?: 0,
                prop = propstat.child(DavNs.DAV, "prop"),
            )
        }
        return hrefs.map { DavResponse(it, status, propstats) }
    }

    /** `HTTP/1.1 404 Not Found` gives 404; anything unreadable gives 0. */
    fun statusCode(statusLine: String): Int =
        statusLine.trim().split(' ', limit = 3).getOrNull(1)?.toIntOrNull() ?: 0

    /** Reads a small XML document (for example a DAV error body) into one element tree. */
    fun readRoot(parser: XmlPullParser, input: InputStream): XmlElement {
        configure(parser)
        openInput(parser, input)
        var event = parser.nextToken()
        while (event != XmlPullParser.START_TAG) {
            if (event == XmlPullParser.END_DOCUMENT) throw XmlPullParserException("no root element")
            if (event == XmlPullParser.DOCDECL) throw XmlPullParserException("document type declaration refused")
            event = parser.nextToken()
        }
        return readElement(parser, 1, Budget())
    }
}

/** Remembers the last bytes that passed through, to check how the document ended. */
private class TailRecorder(input: InputStream) : java.io.FilterInputStream(input) {
    private val tail = ByteArray(TAIL_SIZE)
    private var filled = 0
    private var next = 0

    override fun read(): Int {
        val value = super.read()
        if (value >= 0) record(value.toByte())
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val n = super.read(buffer, offset, length)
        for (i in 0 until maxOf(n, 0)) record(buffer[offset + i])
        return n
    }

    private fun record(b: Byte) {
        tail[next] = b
        next = (next + 1) % TAIL_SIZE
        if (filled < TAIL_SIZE) filled++
    }

    /** The recorded bytes in order, as ISO-8859-1 text without NUL bytes (UTF-16 documents have them between characters). */
    fun text(): String {
        val start = if (filled < TAIL_SIZE) 0 else next
        val bytes = ByteArray(filled) { tail[(start + it) % TAIL_SIZE] }
        return String(bytes.filter { it != 0.toByte() }.toByteArray(), Charsets.ISO_8859_1)
    }

    private companion object {
        const val TAIL_SIZE = 96
    }
}

/** The document ends with `</..multistatus>` or, for an empty answer, with a self-closing `<..multistatus .../>`. */
private val rootEndTag = Regex(
    "(</([A-Za-z_][A-Za-z0-9_.-]*:)?multistatus[ \t\r\n]*>|<([A-Za-z_][A-Za-z0-9_.-]*:)?multistatus[^<>]*/>)[ \t\r\n]*$",
)

/** Reads the rest of the document and checks that it ends with the closing tag of the multistatus. */
private fun verifyRootEndTag(recorder: TailRecorder) {
    val scratch = ByteArray(1024)
    while (recorder.read(scratch) >= 0) {
        // only the tail matters
    }
    if (!rootEndTag.containsMatchIn(recorder.text())) throw XmlPullParserException("root end tag missing")
}
