package de.lulurobb.nckalender.remote.xml

import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParserException
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The multistatus reader on top of the injected pull parser (architektur 4, 7.4, 11). */
class MultistatusReaderTest {

    private fun read(xml: String): Multistatus =
        MultistatusReader.readAll(KXmlParser(), ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))

    private val withPrefix = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:">
 <d:response><d:href>/a/one.ics</d:href>
  <d:propstat><d:prop><d:getetag>"e1"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
  <d:propstat><d:prop><d:displayname/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat>
 </d:response>
 <d:response><d:href>/a/gone.ics</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response>
 <d:sync-token>token-1</d:sync-token>
</d:multistatus>"""

    @Test
    fun `responses propstats and the sync token are read`() {
        val ms = read(withPrefix)
        assertEquals(2, ms.responses.size)
        assertEquals("token-1", ms.syncToken)
        val one = ms.responses[0]
        assertEquals("/a/one.ics", one.href)
        assertEquals(listOf(200, 404), one.propstats.map { it.status })
        assertEquals("\"e1\"", one.property(DavNs.DAV, "getetag")?.trimmedText)
        assertNull(one.property(DavNs.DAV, "displayname"), "a property in a 404 propstat does not count")
        assertTrue(!one.isNotFound)
        val gone = ms.responses[1]
        assertEquals(404, gone.status)
        assertTrue(gone.isNotFound)
    }

    @Test
    fun `prefixes do not matter, only namespaces`() {
        val other = withPrefix.replace("d:", "x:").replace("xmlns:d=", "xmlns:x=")
        val defaultNs = withPrefix.replace("d:", "").replace("xmlns:d=", "xmlns=")
        for (xml in listOf(other, defaultNs)) {
            val ms = read(xml)
            assertEquals(2, ms.responses.size)
            assertEquals("\"e1\"", ms.responses[0].property(DavNs.DAV, "getetag")?.trimmedText)
            assertEquals("token-1", ms.syncToken)
        }
    }

    @Test
    fun `entities character references and CDATA are resolved and a CR written as a reference survives`() {
        val ms = read(
            """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/a</d:href><d:propstat><d:prop>
<d:displayname>A &amp; B &lt;c&gt; &#252;</d:displayname><d:getetag><![CDATA["raw"]]></d:getetag><d:getcontenttype>x&#13;y</d:getcontenttype>
</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>""",
        )
        val response = ms.responses.single()
        assertEquals("A & B <c> \u00fc", response.property(DavNs.DAV, "displayname")?.text)
        assertEquals("\"raw\"", response.property(DavNs.DAV, "getetag")?.text)
        assertEquals("x\ry", response.property(DavNs.DAV, "getcontenttype")?.text)
    }

    @Test
    fun `an unreadable status line gives status zero`() {
        assertEquals(0, MultistatusReader.statusCode("nonsense"))
        assertEquals(207, MultistatusReader.statusCode(" HTTP/1.1 207 Multi-Status "))
    }

    @Test
    fun `server errors are found on the response and the propstat level`() {
        val ms = read(
            """<d:multistatus xmlns:d="DAV:">
<d:response><d:href>/a</d:href><d:status>HTTP/1.1 507 Insufficient Storage</d:status></d:response>
<d:response><d:href>/b</d:href><d:propstat><d:prop/><d:status>HTTP/1.1 500 Internal Server Error</d:status></d:propstat></d:response>
<d:response><d:href>/c</d:href><d:propstat><d:prop/><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
</d:multistatus>""",
        )
        assertEquals(listOf(true, true, false), ms.responses.map { it.hasServerError })
    }

    @Test
    fun `other root elements and broken XML raise the parser exception`() {
        val bad = listOf(
            """<d:error xmlns:d="DAV:"/>""",
            """<multistatus/>""",
            "",
            "plain text",
            """<d:multistatus xmlns:d="DAV:"><d:response>""",
            """<d:multistatus xmlns:d="DAV:"><d:response></d:multistatus>""",
            """<html><body>Welcome</body></html>""",
        )
        for (xml in bad) {
            assertFailsWith<XmlPullParserException>("xml: $xml") { read(xml) }
        }
    }

    @Test
    fun `nesting beyond the limit is refused`() {
        val depth = MultistatusReader.MAX_DEPTH + 10
        val deep = """<d:multistatus xmlns:d="DAV:"><d:response>""" + "<d:x>".repeat(depth) + "</d:x>".repeat(depth) +
            """</d:response></d:multistatus>"""
        assertFailsWith<XmlPullParserException> { read(deep) }
    }

    @Test
    fun `an empty multistatus has no responses and no token`() {
        val ms = read("""<d:multistatus xmlns:d="DAV:"/>""")
        assertTrue(ms.responses.isEmpty())
        assertNull(ms.syncToken)
    }

    @Test
    fun `a response without any href is refused`() {
        assertFailsWith<XmlPullParserException> {
            read("""<d:multistatus xmlns:d="DAV:"><d:response><d:status>HTTP/1.1 404 Not Found</d:status></d:response></d:multistatus>""")
        }
    }

    @Test
    fun `several hrefs of one response share its status and propstats`() {
        val ms = read(
            """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/a</d:href><d:href>/b</d:href><d:href>/c</d:href>
<d:status>HTTP/1.1 404 Not Found</d:status></d:response></d:multistatus>""",
        )
        assertEquals(listOf("/a", "/b", "/c"), ms.responses.map { it.href })
        assertTrue(ms.responses.all { it.isNotFound })
    }

    @Test
    fun `a 404 propstat alone is not a deletion, only a response level 404 is`() {
        val ms = read(
            """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/a</d:href>
<d:propstat><d:prop><d:getetag/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response></d:multistatus>""",
        )
        assertFalse(ms.responses.single().isNotFound)
    }

    // ---- completeness (a cut answer must never look like a short one) ----

    private val cutAfterOneResponse = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:">
 <d:response><d:href>/a/one.ics</d:href>
  <d:propstat><d:prop><d:getetag>"e1"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
 </d:response>"""

    /** A kxml2 parser that keeps the relaxed mode on whatever the reader asks for (a platform parser may do that). */
    private class StubbornRelaxedParser : KXmlParser() {
        init {
            setFeature(RELAXED, true)
        }

        override fun setFeature(name: String, state: Boolean) {
            super.setFeature(name, if (name == RELAXED) true else state)
        }
    }

    @Test
    fun `an answer cut after a complete response with the root unclosed is refused by a strict parser`() {
        assertFailsWith<XmlPullParserException> { read(cutAfterOneResponse) }
    }

    @Test
    fun `the same cut answer is refused when the parser stays relaxed`() {
        assertFailsWith<XmlPullParserException> {
            MultistatusReader.readAll(StubbornRelaxedParser(), ByteArrayInputStream(cutAfterOneResponse.toByteArray()))
        }
        // The complete answer still reads with that parser.
        val complete = cutAfterOneResponse + "\n</d:multistatus>"
        assertEquals(1, MultistatusReader.readAll(StubbornRelaxedParser(), ByteArrayInputStream(complete.toByteArray())).responses.size)
    }

    @Test
    fun `the responses before a cut are handed to the sink but the call still fails`() {
        val seen = ArrayList<String>()
        assertFailsWith<XmlPullParserException> {
            MultistatusReader.read(KXmlParser(), ByteArrayInputStream(cutAfterOneResponse.toByteArray())) { seen += it.href }
        }
        assertEquals(listOf("/a/one.ics"), seen)
    }

    // ---- DTD, entities, limits ----

    @Test
    fun `a document type declaration is refused, plain or with entities`() {
        val plain = """<?xml version="1.0"?><!DOCTYPE d:multistatus><d:multistatus xmlns:d="DAV:"/>"""
        val bomb = """<?xml version="1.0"?><!DOCTYPE lol [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;">
<!ENTITY c "&b;&b;&b;&b;&b;&b;&b;&b;&b;&b;">]><d:multistatus xmlns:d="DAV:"><d:response><d:href>&c;</d:href></d:response></d:multistatus>"""
        for (xml in listOf(plain, bomb)) {
            assertFailsWith<XmlPullParserException>(xml) { read(xml) }
        }
    }

    @Test
    fun `an unknown entity is refused`() {
        assertFailsWith<XmlPullParserException> {
            read("""<d:multistatus xmlns:d="DAV:"><d:response><d:href>&nothere;</d:href></d:response></d:multistatus>""")
        }
    }

    @Test
    fun `more text than the budget is too large`() {
        val big = "x".repeat((MultistatusReader.MAX_TEXT_CHARS + 10).toInt())
        assertFailsWith<TooLargeException> {
            read("""<d:multistatus xmlns:d="DAV:"><d:response><d:href>/a</d:href><d:propstat><d:prop><d:getetag>$big</d:getetag></d:prop></d:propstat></d:response></d:multistatus>""")
        }
    }

    @Test
    fun `the text budget counts the whole answer, not one element`() {
        val chunk = "y".repeat(2_000_000)
        val responses = (1..5).joinToString("") { """<d:response><d:href>/a$it</d:href><d:propstat><d:prop><d:getetag>$chunk</d:getetag></d:prop></d:propstat></d:response>""" }
        assertFailsWith<TooLargeException> { read("""<d:multistatus xmlns:d="DAV:">$responses</d:multistatus>""") }
    }

    @Test
    fun `too many elements inside one response are too large, per response not per answer`() {
        fun response(count: Int) = """<d:response><d:href>/a</d:href><d:propstat><d:prop>""" + "<d:x/>".repeat(count) + """</d:prop></d:propstat></d:response>"""
        val limit = MultistatusReader.MAX_ELEMENTS_PER_RESPONSE
        assertFailsWith<TooLargeException> { read("""<d:multistatus xmlns:d="DAV:">${response(limit + 1)}</d:multistatus>""") }
        // Two responses that are each under the limit are fine although together they are over it.
        val two = read("""<d:multistatus xmlns:d="DAV:">${response(limit - 10)}${response(limit - 10)}</d:multistatus>""")
        assertEquals(2, two.responses.size)
    }

    // ---- encoding ----

    /** Records the encoding the reader passes to the parser. */
    private class RecordingParser : KXmlParser() {
        var encoding: String? = "not set"

        override fun setInput(input: java.io.InputStream?, enc: String?) {
            encoding = enc
            super.setInput(input, enc)
        }
    }

    private fun etagOf(parser: RecordingParser, bytes: ByteArray): String? =
        MultistatusReader.readAll(parser, ByteArrayInputStream(bytes)).responses.single().property(DavNs.DAV, "getetag")?.text

    private fun doc(declaration: String, text: String) =
        """$declaration<d:multistatus xmlns:d="DAV:"><d:response><d:href>/a</d:href><d:propstat><d:prop><d:getetag>$text</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>"""

    @Test
    fun `without a declaration UTF-8 is passed explicitly, also for characters outside the BMP`() {
        val text = "caf\u00e9 \uD83D\uDE00 Gr\u00fc\u00dfe"
        val parser = RecordingParser()
        assertEquals(text, etagOf(parser, doc("", text).toByteArray(Charsets.UTF_8)))
        assertEquals("UTF-8", parser.encoding)
    }

    @Test
    fun `a declared encoding is honoured and left to the parser`() {
        val text = "caf\u00e9 \uD83D\uDE00"
        val utf8 = RecordingParser()
        assertEquals(text, etagOf(utf8, doc("""<?xml version="1.0" encoding="utf-8"?>""", text).toByteArray(Charsets.UTF_8)))
        assertNull(utf8.encoding)

        val latin1 = RecordingParser()
        val latinText = "caf\u00e9"
        assertEquals(latinText, etagOf(latin1, doc("""<?xml version="1.0" encoding="ISO-8859-1"?>""", latinText).toByteArray(Charsets.ISO_8859_1)))
        assertNull(latin1.encoding)
    }

    @Test
    fun `a byte order mark is left to the parser`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val parser = RecordingParser()
        assertEquals("caf\u00e9", etagOf(parser, bom + doc("", "caf\u00e9").toByteArray(Charsets.UTF_8)))
        assertNull(parser.encoding)
    }

    private companion object {
        const val RELAXED = "http" + "://xmlpull.org/v1/doc/features.html#relaxed"
    }
}
