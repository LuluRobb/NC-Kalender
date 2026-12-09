package de.lulurobb.nckalender.remote.xml

import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParserException
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The multistatus reader on top of the injected pull parser (architektur 4, 7.4, 11). */
class MultistatusReaderTest {

    private fun read(xml: String): Multistatus =
        MultistatusReader.read(KXmlParser(), ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))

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
    fun `a response without href gets an empty href`() {
        val ms = read("""<d:multistatus xmlns:d="DAV:"><d:response><d:status>HTTP/1.1 404 Not Found</d:status></d:response></d:multistatus>""")
        assertEquals("", ms.responses.single().href)
    }
}
