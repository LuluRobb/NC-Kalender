package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.bodyText
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.xml.DavNs
import kotlinx.coroutines.runBlocking
import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Calendar management requests (KA-04, KA-05, KA-08): MKCALENDAR, PROPPATCH and DELETE of a collection, with answers as
 * sabre/Nextcloud sends them (201, 207 multistatus, 204, 403, 405, 409). The request assertions are the reference for the
 * check against a real server.
 */
class DavCalendarAdminTest {

    private val target = "/remote.php/dav/calendars/alice/einkauf/"

    private val sabreError = """<?xml version="1.0" encoding="utf-8"?>
<d:error xmlns:d="DAV:" xmlns:s="http://sabredav.org/ns">
  <s:exception>Sabre\DAV\Exception\MethodNotAllowed</s:exception>
  <s:message>The resource you tried to create already exists</s:message>
</d:error>"""

    private fun proppatchAnswer(href: String, vararg propstats: Pair<String, String>): String {
        val stats = propstats.joinToString("") { (props, status) ->
            "<d:propstat><d:prop>$props</d:prop><d:status>HTTP/1.1 $status</d:status></d:propstat>"
        }
        return """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:s="http://sabredav.org/ns" xmlns:cal="urn:ietf:params:xml:ns:caldav" xmlns:x1="http://apple.com/ns/ical/">
 <d:response><d:href>$href</d:href>$stats</d:response>
</d:multistatus>"""
    }

    /** Parses [xml] and returns (namespace, name) of the root and the texts of all leaf elements by local name. */
    private fun parse(xml: String): Pair<Pair<String, String>, Map<String, String>> {
        val parser = KXmlParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))
        var root: Pair<String, String>? = null
        val texts = LinkedHashMap<String, String>()
        var current: String? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    if (root == null) root = parser.namespace to parser.name
                    current = "${parser.namespace}|${parser.name}"
                    if (parser.name == "comp") texts["comp"] = parser.getAttributeValue(null, "name")
                }
                XmlPullParser.TEXT -> current?.let { if (parser.text.isNotBlank()) texts[it] = parser.text }
                XmlPullParser.END_TAG -> current = null
            }
        }
        return root!! to texts
    }

    // ---- MKCALENDAR ----

    @Test
    fun `KA-04 MKCALENDAR goes to the new collection with name, colour as #RRGGBBFF and VEVENT`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(201)

            val result = davClient(server).createCalendar(target, "Einkauf & Küche <neu>", 0x0082C9)

            assertEquals(DavResult.Ok(MkcalendarOutcome.Created), result)
            val request = server.takeRequest()
            assertEquals("MKCALENDAR", request.method)
            assertEquals(target, request.url.encodedPath)
            assertTrue(request.headers["Content-Type"]!!.lowercase().startsWith("application/xml"))
            val (root, texts) = parse(request.bodyText)
            assertEquals(DavNs.CALDAV to "mkcalendar", root)
            assertEquals("Einkauf & Küche <neu>", texts["${DavNs.DAV}|displayname"])
            assertEquals("#0082C9FF", texts["${DavNs.IC}|calendar-color"])
            assertEquals("VEVENT", texts["comp"])
            assertTrue(request.bodyText.contains("<d:set><d:prop>"), "properties are inside d:set/d:prop (RFC 4791 5.3.1)")
        }
    }

    @Test
    fun `KA-04 MKCALENDAR 405 and 409 mean the name is taken, so the caller can pick another slug`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(405, sabreError, "Content-Type" to "application/xml; charset=utf-8")
            server.enqueue(409)
            val dav = davClient(server)

            assertEquals(DavResult.Ok(MkcalendarOutcome.NameTaken), dav.createCalendar(target, "Einkauf", 0x112233))
            assertEquals(DavResult.Ok(MkcalendarOutcome.NameTaken), dav.createCalendar(target, "Einkauf", 0x112233))
        }
    }

    @Test
    fun `KA-04 MKCALENDAR 403 is Forbidden and 507 is InsufficientStorage`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(403)
            server.enqueue(507)
            val dav = davClient(server)

            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), dav.createCalendar(target, "A", 0))
            assertEquals(DavResult.Failed(RemoteFailure.InsufficientStorage), dav.createCalendar(target, "A", 0))
        }
    }

    @Test
    fun `only a calendar collection below the home is accepted, the home itself and objects are refused without a request`() = runBlocking {
        TestServer().use { server ->
            val dav = davClient(server)
            val invalid = DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_REQUEST))

            assertEquals(invalid, dav.deleteCalendar("/remote.php/dav/calendars/alice/"))
            assertEquals(invalid, dav.deleteCalendar("/remote.php/dav/calendars/alice/personal/event.ics"))
            assertEquals(invalid, dav.deleteCalendar("/remote.php/dav/calendars/alice/personal"))
            assertEquals(invalid, dav.deleteCalendar("/remote.php/dav/principals/users/alice/x/"))
            assertEquals(invalid, dav.createCalendar("/remote.php/dav/calendars/alice/a/b/", "A", 0))
            assertEquals(invalid, dav.updateCalendar(target, null, null))
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `a server installed in a sub path gets the sub path in the request`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(201)
            val href = "/nextcloud/remote.php/dav/calendars/alice/einkauf/"

            davClient(server, "/nextcloud").createCalendar(href, "Einkauf", 0)

            assertEquals(href, server.takeRequest().url.encodedPath)
        }
    }

    // ---- PROPPATCH ----

    @Test
    fun `KA-04 rename sends PROPPATCH with displayname only`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(proppatchAnswer(target, "<d:displayname/>" to "200 OK"))

            val result = davClient(server).updateCalendar(target, "Wocheneinkauf", null)

            assertEquals(DavResult.Ok(Unit), result)
            val request = server.takeRequest()
            assertEquals("PROPPATCH", request.method)
            assertEquals(target, request.url.encodedPath)
            val (root, texts) = parse(request.bodyText)
            assertEquals(DavNs.DAV to "propertyupdate", root)
            assertEquals("Wocheneinkauf", texts["${DavNs.DAV}|displayname"])
            assertFalse(request.bodyText.contains("calendar-color>"), "the colour is left alone")
        }
    }

    @Test
    fun `KA-08 server colour sends PROPPATCH with calendar-color only`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(proppatchAnswer(target, "<x1:calendar-color/>" to "200 OK"))

            assertEquals(DavResult.Ok(Unit), davClient(server).updateCalendar(target, null, 0xC98800))

            val (_, texts) = parse(server.takeRequest().bodyText)
            assertEquals("#C98800FF", texts["${DavNs.IC}|calendar-color"])
            assertNull(texts["${DavNs.DAV}|displayname"])
        }
    }

    @Test
    fun `a 403 propstat is Forbidden, a 424 points to the real cause, a plain 2xx is success`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(proppatchAnswer(target, "<d:displayname/>" to "403 Forbidden"))
            server.enqueueMultistatus(
                proppatchAnswer(target, "<d:displayname/>" to "424 Failed Dependency", "<x1:calendar-color/>" to "409 Conflict"),
            )
            server.enqueueMultistatus(proppatchAnswer(target, "<d:displayname/>" to "424 Failed Dependency"))
            server.enqueue(204)
            val dav = davClient(server)

            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), dav.updateCalendar(target, "X", null))
            assertEquals(DavResult.Failed(RemoteFailure.Rejected(409)), dav.updateCalendar(target, "X", 1))
            assertEquals(DavResult.Failed(RemoteFailure.Rejected(424)), dav.updateCalendar(target, "X", null))
            assertEquals(DavResult.Ok(Unit), dav.updateCalendar(target, "X", null))
        }
    }

    @Test
    fun `PROPPATCH errors by status and unreadable answers`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(403)
            server.enqueue(404)
            server.enqueueMultistatus("<d:multistatus xmlns:d=\"DAV:\"><d:response>")
            server.enqueueMultistatus(proppatchAnswer(target))
            val dav = davClient(server)

            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), dav.updateCalendar(target, "X", null))
            assertEquals(DavResult.Failed(RemoteFailure.NotFound), dav.updateCalendar(target, "X", null))
            assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE)), dav.updateCalendar(target, "X", null))
            assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.MISSING_FIELD)), dav.updateCalendar(target, "X", null))
        }
    }

    // ---- DELETE ----

    @Test
    fun `KA-05 DELETE goes to the collection without a precondition, 204 is Deleted and 404 NotFound`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(204)
            server.enqueue(404)
            val dav = davClient(server)

            assertEquals(DavResult.Ok(DeleteOutcome.Deleted), dav.deleteCalendar(target))
            assertEquals(DavResult.Ok(DeleteOutcome.NotFound), dav.deleteCalendar(target))

            val request = server.takeRequest()
            assertEquals("DELETE", request.method)
            assertEquals(target, request.url.encodedPath)
            assertNull(request.headers["If-Match"])
            assertNull(request.headers["Depth"])
        }
    }

    @Test
    fun `KA-05 DELETE 403 is Forbidden, 401 AuthInvalid, 503 ServerError`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(403)
            server.enqueue(401)
            server.enqueue(503)
            val dav = davClient(server)

            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), dav.deleteCalendar(target))
            assertEquals(DavResult.Failed(RemoteFailure.AuthInvalid), dav.deleteCalendar(target))
            assertTrue((dav.deleteCalendar(target) as DavResult.Failed).failure is RemoteFailure.ServerError)
        }
    }

    @Test
    fun `colour value is upper case with opaque alpha, higher bits ignored`() {
        assertEquals("#0082C9FF", DavRequests.colorValue(0x0082C9))
        assertEquals("#0082C9FF", DavRequests.colorValue(0xFF0082C9.toInt()))
        assertEquals(0x0082C9, CalendarParsing.colorRgb(DavRequests.colorValue(0x0082C9)), "what we write reads back")
    }
}
