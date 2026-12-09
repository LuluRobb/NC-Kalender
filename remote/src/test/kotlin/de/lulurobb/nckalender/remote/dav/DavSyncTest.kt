package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.TestXml
import de.lulurobb.nckalender.remote.bodyText
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.okValue
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** sync-collection, full ETag list, multiget and GET (architektur 7.5, prototyp-ergebnisse 2) against synthetic answers. */
class DavSyncTest {

    private val sync = TestXml.SYNC_PREFIX
    private val standup = HrefEtag(CALENDAR + "standup.ics", "\"0123456789abcdef0123456789abcdef\"")
    private val lunch = HrefEtag(CALENDAR + "lunch%20with%20bob.ics", "\"fedcba9876543210fedcba9876543210\"")

    private fun failed(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))

    // ---- sync-collection ----

    @Test
    fun `the first sync sends an empty token, depth 0 and no limit`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("sync-initial.xml")

            val delta = davClient(server).syncCollection(CALENDAR, null).okValue()

            assertEquals(SyncDelta(listOf(standup, lunch), emptyList(), sync + "42"), delta)
            val request = server.takeRequest()
            assertEquals("REPORT", request.method)
            assertEquals(CALENDAR, request.url.encodedPath)
            assertEquals("0", request.headers["Depth"])
            assertTrue(request.bodyText.contains("sync-collection"))
            assertTrue(request.bodyText.contains("<d:sync-token/>"), request.bodyText)
            assertTrue(request.bodyText.contains("<d:sync-level>1</d:sync-level>"))
            assertTrue(request.bodyText.contains("getetag"))
            assertFalse(request.bodyText.contains("limit"), "a limit gives 507 on the first sync")
        }
    }

    @Test
    fun `an empty string counts as no token and a token is sent unchanged`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("sync-empty.xml")
            server.enqueueXml("sync-empty.xml")
            val client = davClient(server)
            client.syncCollection(CALENDAR, "").okValue()
            client.syncCollection(CALENDAR, sync + "42").okValue()

            assertTrue(server.takeRequest().bodyText.contains("<d:sync-token/>"))
            assertTrue(server.takeRequest().bodyText.contains("<d:sync-token>" + sync + "42</d:sync-token>"))
        }
    }

    @Test
    fun `a delta has changed and deleted objects and the new token unchanged`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("sync-delta.xml")

            val delta = davClient(server).syncCollection(CALENDAR, sync + "42").okValue()

            assertEquals(
                listOf(
                    HrefEtag(CALENDAR + "standup.ics", "\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\""),
                    HrefEtag(CALENDAR + "new-event.ics", "\"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb\""),
                ),
                delta.changed,
            )
            // Deleted entries are 404 responses without properties; the hrefs are in the canonical form.
            assertEquals(listOf(CALENDAR + "cancelled.ics", CALENDAR + "Gr%C3%BC%C3%9Fe%40example.ics"), delta.deleted)
            assertEquals(sync + "45", delta.newToken)
        }
    }

    @Test
    fun `an empty delta is fine`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("sync-empty.xml")
            assertEquals(SyncDelta(emptyList(), emptyList(), sync + "45"), davClient(server).syncCollection(CALENDAR, sync + "45").okValue())
        }
    }

    @Test
    fun `a deletion reported through a 404 propstat is a deletion`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("sync-propstat-404-style.xml")
            val delta = davClient(server).syncCollection(CALENDAR, sync + "45").okValue()
            assertEquals(listOf(CALENDAR + "cancelled.ics"), delta.deleted)
            assertTrue(delta.changed.isEmpty())
        }
    }

    @Test
    fun `differently encoded hrefs in the answer give the same canonical form as the request`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                TestXml.load("sync-initial.xml").replace("lunch%20with%20bob.ics", "lunch with bob.ics"),
            )
            val delta = davClient(server).syncCollection(CALENDAR, null).okValue()
            assertEquals(lunch.href, delta.changed[1].href)
        }
    }

    @Test
    fun `a collection entry in the answer is not an object`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                TestXml.load("sync-initial.xml").replace(
                    "<d:sync-token>",
                    "<d:response><d:href>${CALENDAR.trimEnd('/')}</d:href><d:propstat><d:prop><d:getetag>\"c\"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response><d:sync-token>",
                ),
            )
            assertEquals(listOf(standup, lunch), davClient(server).syncCollection(CALENDAR, null).okValue().changed)
        }
    }

    @Test
    fun `a truncated answer (507 entry for the collection) is not applied`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("sync-truncated.xml")
            assertEquals(failed(ProtocolIssue.TRUNCATED), davClient(server).syncCollection(CALENDAR, sync + "40"))
        }
    }

    @Test
    fun `an answer without a token or without an etag is a missing field`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("sync-no-token.xml")
            assertEquals(failed(ProtocolIssue.MISSING_FIELD), davClient(server).syncCollection(CALENDAR, null))
            server.enqueueXml("sync-no-etag.xml")
            assertEquals(failed(ProtocolIssue.MISSING_FIELD), davClient(server).syncCollection(CALENDAR, null))
        }
    }

    @Test
    fun `403 with valid-sync-token is an invalid sync token`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(403, TestXml.load("error-invalid-sync-token.xml"), "Content-Type" to "application/xml; charset=utf-8")
            assertEquals(DavResult.Failed(RemoteFailure.InvalidSyncToken), davClient(server).syncCollection(CALENDAR, "abc"))
        }
    }

    @Test
    fun `other 403 answers are forbidden, with or without a body`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(403, "")
            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), davClient(server).syncCollection(CALENDAR, "abc"))
            server.enqueue(403, "<html>$SECRET</html>")
            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), davClient(server).syncCollection(CALENDAR, "abc"))
            server.enqueue(403, TestXml.load("error-conflict-other.xml"))
            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), davClient(server).syncCollection(CALENDAR, "abc"))
        }
    }

    @Test
    fun `a collection that cannot do sync-collection is reported as unsupported`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(501, "")
            server.enqueue(405, "")
            server.enqueue(403, TestXml.load("error-supported-report.xml"))
            server.enqueue(409, TestXml.load("error-supported-report.xml"))
            repeat(4) {
                assertEquals(failed(ProtocolIssue.UNSUPPORTED_REPORT), davClient(server).syncCollection(CALENDAR, null), "case $it")
            }
        }
    }

    @Test
    fun `error statuses of the sync report map to the failure classes`() = runBlocking {
        val cases = mapOf(
            401 to RemoteFailure.AuthInvalid,
            404 to RemoteFailure.NotFound,
            429 to RemoteFailure.Throttled(null),
            500 to RemoteFailure.ServerError(500),
            503 to RemoteFailure.ServerError(503),
            507 to RemoteFailure.InsufficientStorage,
        )
        for ((code, failure) in cases) {
            TestServer().use { server ->
                server.enqueue(code, "<html>$SECRET</html>")
                val result = davClient(server).syncCollection(CALENDAR, null)
                assertEquals(DavResult.Failed(failure), result, "status $code")
                assertFalse(result.toString().contains(SECRET))
            }
        }
    }

    @Test
    fun `a 5xx status inside the answer is a server error and not a delta`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                """<d:multistatus xmlns:d="DAV:"><d:response><d:href>${CALENDAR}x.ics</d:href><d:status>HTTP/1.1 500 Internal Server Error</d:status></d:response><d:sync-token>t</d:sync-token></d:multistatus>""",
            )
            assertEquals(DavResult.Failed(RemoteFailure.ServerError(500)), davClient(server).syncCollection(CALENDAR, null))
        }
    }

    // ---- full list ----

    @Test
    fun `the full list asks calendar-query for all components and skips the collection`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("query-etags.xml")

            val list = davClient(server).objectEtags(CALENDAR).okValue()

            assertEquals(
                listOf(standup, HrefEtag(CALENDAR + "Task%20One.ics", "\"fedcba9876543210fedcba9876543210\"")),
                list,
            )
            val request = server.takeRequest()
            assertEquals("REPORT", request.method)
            assertEquals("1", request.headers["Depth"])
            assertTrue(request.bodyText.contains("calendar-query"))
            assertTrue(request.bodyText.contains("getetag"))
            assertTrue(request.bodyText.contains("VCALENDAR"))
            assertFalse(request.bodyText.contains("VEVENT"), "all components, not only events")
        }
    }

    @Test
    fun `the full list fails on an object without an etag and on error statuses`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("sync-no-etag.xml")
            assertEquals(failed(ProtocolIssue.MISSING_FIELD), davClient(server).objectEtags(CALENDAR))
            server.enqueue(404, "")
            assertEquals(DavResult.Failed(RemoteFailure.NotFound), davClient(server).objectEtags(CALENDAR))
            server.enqueue(503, "")
            assertEquals(DavResult.Failed(RemoteFailure.ServerError(503)), davClient(server).objectEtags(CALENDAR))
        }
    }

    // ---- multiget ----

    private val standupText = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Example//Test//EN\r\nBEGIN:VEVENT\r\n" +
        "UID:standup-1@example.org\r\nSUMMARY:Stand-up & coffee <daily> Gr\u00fc\u00dfe\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
    private val lunchText = "BEGIN:VCALENDAR\nVERSION:2.0\nBEGIN:VEVENT\nUID:lunch-1@example.org\nSUMMARY:Lunch\nEND:VEVENT\nEND:VCALENDAR\n"

    @Test
    fun `multiget returns the raw data as UTF-8 bytes, one entry per href in request order`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("multiget.xml")
            val wanted = listOf(CALENDAR + "lunch with bob.ics", CALENDAR + "secret.ics", CALENDAR + "standup.ics", CALENDAR + "never-answered.ics")

            val objects = davClient(server).multiget(CALENDAR, wanted).okValue()

            assertEquals(listOf(lunch.href, CALENDAR + "secret.ics", standup.href, CALENDAR + "never-answered.ics"), objects.map { it.href })
            assertEquals(lunch.etag, objects[0].etag)
            assertContentEquals(lunchText.toByteArray(Charsets.UTF_8), objects[0].ics)
            // A 404 inside multiget and a missing answer both mean "not there": ics is null.
            assertNull(objects[1].ics)
            assertNull(objects[3].ics)
            assertEquals(standup.etag, objects[2].etag)
            // CRLF written as character references survives the XML parser, the entities are resolved.
            assertContentEquals(standupText.toByteArray(Charsets.UTF_8), objects[2].ics)

            val request = server.takeRequest()
            assertEquals("REPORT", request.method)
            assertEquals("1", request.headers["Depth"])
            assertTrue(request.bodyText.contains("calendar-multiget"))
            assertTrue(request.bodyText.contains("calendar-data"))
            assertTrue(request.bodyText.contains("<d:href>${CALENDAR}lunch%20with%20bob.ics</d:href>"), request.bodyText)
        }
    }

    @Test
    fun `fetched objects compare by content and print no content`() {
        val a = FetchedObject("/x.ics", "\"e\"", "SUMMARY:$SECRET".toByteArray())
        val b = FetchedObject("/x.ics", "\"e\"", "SUMMARY:$SECRET".toByteArray())
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertFalse(a == FetchedObject("/x.ics", "\"e\"", "other".toByteArray()))
        assertFalse(a == FetchedObject("/x.ics", "\"e\"", null))
        assertEquals(FetchedObject("/x.ics", null, null), FetchedObject("/x.ics", null, null))
        assertFalse(a.toString().contains(SECRET))
        assertTrue(a.toString().contains("bytes"))
    }

    @Test
    fun `more than 50 hrefs go out in batches of 50 and duplicates are asked once`() = runBlocking {
        TestServer().use { server ->
            repeat(3) { server.enqueueMultistatus(EMPTY_MULTISTATUS) }
            val hrefs = List(120) { CALENDAR + "event-$it.ics" } + listOf(CALENDAR + "event-0.ics", "https://cloud.example.org", CALENDAR + "event-1.ics")

            val objects = davClient(server).multiget(CALENDAR, hrefs).okValue()

            assertEquals(121, objects.size) // 120 unique events plus the bare host, which normalizes to "/"
            assertTrue(objects.all { it.ics == null })
            val counts = List(3) { Regex("<d:href>").findAll(server.takeRequest().bodyText).count() }
            assertEquals(listOf(50, 50, 21), counts)
        }
    }

    @Test
    fun `an empty multiget asks nothing`() = runBlocking {
        TestServer().use { server ->
            assertEquals(emptyList(), davClient(server).multiget(CALENDAR, emptyList()).okValue())
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `a failing batch fails the whole call`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(EMPTY_MULTISTATUS)
            server.enqueue(500, "")
            val result = davClient(server).multiget(CALENDAR, List(60) { CALENDAR + "e$it.ics" })
            assertEquals(DavResult.Failed(RemoteFailure.ServerError(500)), result)
        }
    }

    @Test
    fun `a successful answer without calendar data is a missing field and not a deletion`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("multiget-no-data.xml")
            assertEquals(failed(ProtocolIssue.MISSING_FIELD), davClient(server).multiget(CALENDAR, listOf(standup.href)))
        }
    }

    // ---- GET ----

    @Test
    fun `GET returns the raw bytes and a usable etag header`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, standupText, "ETag" to standup.etag, "Content-Type" to "text/calendar; charset=utf-8")

            val fetched = davClient(server).get(CALENDAR + "lunch with bob.ics").okValue()!!

            assertEquals(lunch.href, fetched.href)
            assertEquals(standup.etag, fetched.etag)
            assertContentEquals(standupText.toByteArray(Charsets.UTF_8), fetched.ics)
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals(CALENDAR + "lunch%20with%20bob.ics", request.url.encodedPath)
        }
    }

    @Test
    fun `GET does not touch the bytes, also not a multi byte character that is cut in two`() = runBlocking {
        TestServer().use { server ->
            // A lone UTF-8 lead byte and a lone continuation byte: not valid text, must come back byte for byte.
            val bytes = "SUMMARY:A".toByteArray() + byteArrayOf(0xC3.toByte(), 0x0D, 0x0A, 0xA4.toByte()) + "\r\n".toByteArray()
            server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(bytes)).build())
            assertContentEquals(bytes, davClient(server).get(standup.href).okValue()!!.ics)
        }
    }

    @Test
    fun `an etag header that cannot be trusted is dropped`() = runBlocking {
        val cases = listOf(
            "W/\"0123456789abcdef0123456789abcdef\"" to null,
            "0123456789abcdef0123456789abcdef" to null,
            "\"0123456789abcdef0123456789abcdef-gzip\"" to null,
            "\"0123456789abcdef0123456789abcdef-BR\"" to null,
            "\"\"" to null,
            "\"a\"b\"" to null,
            "\"0123456789abcdef0123456789abcdef\"" to "\"0123456789abcdef0123456789abcdef\"",
        )
        for ((header, expected) in cases) {
            TestServer().use { server ->
                server.enqueue(200, "x", "ETag" to header)
                assertEquals(expected, davClient(server).get(standup.href).okValue()!!.etag, header)
            }
        }
        TestServer().use { server ->
            server.enqueue(200, "x")
            assertNull(davClient(server).get(standup.href).okValue()!!.etag)
        }
    }

    @Test
    fun `GET maps 404 to null and other statuses to failure classes`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(404, "")
            assertNull(davClient(server).get(standup.href).okValue())
        }
        val cases = mapOf(
            401 to RemoteFailure.AuthInvalid,
            403 to RemoteFailure.Forbidden,
            429 to RemoteFailure.Throttled(null),
            500 to RemoteFailure.ServerError(500),
            503 to RemoteFailure.ServerError(503),
        )
        for ((code, failure) in cases) {
            TestServer().use { server ->
                server.enqueue(code, "<html>$SECRET</html>")
                val result = davClient(server).get(standup.href)
                assertEquals(DavResult.Failed(failure), result, "status $code")
                assertFalse(result.toString().contains(SECRET))
            }
        }
    }

    @Test
    fun `GET with a status 204 is unexpected`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(204, "")
            assertEquals(failed(ProtocolIssue.UNREADABLE), davClient(server).get(standup.href))
        }
    }

    @Test
    fun `an address for another host is sent to the account server only (SE-03)`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(404, "")
            davClient(server).get("https://evil.example.org/remote.php/dav/calendars/alice/personal/x.ics")
            val request = server.takeRequest()
            assertEquals("/remote.php/dav/calendars/alice/personal/x.ics", request.url.encodedPath)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `the requests of one sync run carry the same User-Agent and authentication`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("sync-empty.xml")
            server.enqueue(404, "")
            val client = davClient(server)
            client.syncCollection(CALENDAR, null)
            client.get(standup.href)
            repeat(2) {
                val request = server.takeRequest()
                assertEquals(TEST_USER_AGENT, request.headers["User-Agent"])
                assertTrue(request.headers["Authorization"]!!.startsWith("Basic "))
            }
        }
    }
}
