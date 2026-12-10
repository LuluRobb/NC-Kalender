package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.TestXml
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.okValue
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** PUT and DELETE with preconditions, outcomes and error classes (architektur 7.5 step 3, 7.8, prototyp-ergebnisse 2). */
class DavWriteTest {

    private val href = CALENDAR + "standup.ics"
    private val etag = "\"0123456789abcdef0123456789abcdef\""
    private val ics = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:standup-1@example.org\r\nSUMMARY:Gr\u00fc\u00dfe $SECRET\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"

    private fun failed(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))

    private suspend fun put(server: TestServer, precondition: Precondition = Precondition.CreateOnly, suppress: Boolean = false) =
        davClient(server).put(href, ics, precondition, suppress)

    // ---- PUT request ----

    @Test
    fun `create only sends If-None-Match star, the exact text as UTF-8 and the calendar content type`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(201, "", "ETag" to etag)

            put(server)

            val request = server.takeRequest()
            assertEquals("PUT", request.method)
            assertEquals(href, request.url.encodedPath)
            assertEquals("*", request.headers["If-None-Match"])
            assertNull(request.headers["If-Match"])
            assertTrue(request.headers["Content-Type"]!!.lowercase().startsWith("text/calendar"))
            assertTrue(request.headers["Content-Type"]!!.lowercase().contains("charset=utf-8"))
            assertNull(request.headers["x-nc-scheduling"])
            assertContentEquals(ics.toByteArray(Charsets.UTF_8), request.body?.toByteArray())
        }
    }

    @Test
    fun `If-Match is sent exactly as stored, quotes included`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(204)
            server.enqueue(204)
            put(server, Precondition.IfMatch(etag))
            put(server, Precondition.IfMatch("\"abc-123\""))

            val first = server.takeRequest()
            assertEquals(etag, first.headers["If-Match"])
            assertNull(first.headers["If-None-Match"])
            assertEquals("\"abc-123\"", server.takeRequest().headers["If-Match"])
        }
    }

    @Test
    fun `scheduling is suppressed on request only`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(201)
            server.enqueue(201)
            put(server, suppress = true)
            put(server, suppress = false)
            assertEquals("false", server.takeRequest().headers["x-nc-scheduling"])
            assertNull(server.takeRequest().headers["x-nc-scheduling"])
        }
    }

    @Test
    fun `a PUT address on another host goes to the account server only`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(201)
            davClient(server).put("https://evil.example.org$href", ics, Precondition.CreateOnly, false)
            assertEquals(href, server.takeRequest().url.encodedPath)
        }
    }

    // ---- PUT outcomes ----

    @Test
    fun `200, 201 and 204 are stored with the usable etag`() = runBlocking {
        for (code in listOf(200, 201, 204)) {
            TestServer().use { server ->
                server.enqueue(code, "", "ETag" to etag)
                assertEquals(PutOutcome.Stored(etag), put(server).okValue(), "status $code")
            }
        }
    }

    @Test
    fun `no etag header means the server changed the data and the caller must reload`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(204)
            assertEquals(PutOutcome.Stored(null), put(server, Precondition.IfMatch(etag)).okValue())
        }
    }

    @Test
    fun `a weak, unquoted or proxy altered etag header is not taken over`() = runBlocking {
        val headers = listOf("W/$etag", "0123456789abcdef0123456789abcdef", "\"0123456789abcdef0123456789abcdef-gzip\"", "\"\"")
        for (header in headers) {
            TestServer().use { server ->
                server.enqueue(204, "", "ETag" to header)
                assertEquals(PutOutcome.Stored(null), put(server).okValue(), header)
            }
        }
    }

    @Test
    fun `412 is a failed precondition for create only and for if-match`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(412, "<html>$SECRET</html>")
            server.enqueue(412, "")
            assertEquals(PutOutcome.PreconditionFailed, put(server, Precondition.CreateOnly).okValue())
            assertEquals(PutOutcome.PreconditionFailed, put(server, Precondition.IfMatch(etag)).okValue())
        }
    }

    @Test
    fun `409 with no-uid-conflict names the existing object`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(409, TestXml.load("error-uid-conflict.xml"), "Content-Type" to "application/xml; charset=utf-8")
            val outcome = put(server).okValue()
            assertEquals(PutOutcome.UidConflict(CALENDAR + "Existing%20Event.ics"), outcome)
        }
    }

    @Test
    fun `409 without the uid element is rejected, not a uid conflict`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(409, TestXml.load("error-conflict-other.xml"))
            server.enqueue(409, "")
            server.enqueue(409, "not xml $SECRET")
            repeat(3) {
                assertEquals(DavResult.Failed(RemoteFailure.Rejected(409)), put(server), "case $it")
            }
        }
    }

    @Test
    fun `a uid conflict without an address still is a uid conflict`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                409,
                """<d:error xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav"><c:no-uid-conflict/></d:error>""",
            )
            assertEquals(PutOutcome.UidConflict(null), put(server).okValue())
        }
    }

    @Test
    fun `client errors on PUT are rejected with their status`() = runBlocking {
        for (code in listOf(400, 405, 413, 415, 422)) {
            TestServer().use { server ->
                server.enqueue(code, "<html>$SECRET</html>")
                val result = put(server)
                assertEquals(DavResult.Failed(RemoteFailure.Rejected(code)), result, "status $code")
                assertFalse(result.toString().contains(SECRET))
            }
        }
    }

    @Test
    fun `other statuses on PUT map to the failure classes`() = runBlocking {
        val cases = mapOf(
            401 to RemoteFailure.AuthInvalid,
            403 to RemoteFailure.Forbidden,
            404 to RemoteFailure.NotFound,
            500 to RemoteFailure.ServerError(500),
            502 to RemoteFailure.ServerError(502),
            503 to RemoteFailure.ServerError(503),
            504 to RemoteFailure.ServerError(504),
            507 to RemoteFailure.InsufficientStorage,
        )
        for ((code, failure) in cases) {
            TestServer().use { server ->
                server.enqueue(code, "")
                assertEquals(DavResult.Failed(failure), put(server), "status $code")
            }
        }
    }

    @Test
    fun `throttling carries Retry-After`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(429, "", "Retry-After" to "30")
            assertEquals(DavResult.Failed(RemoteFailure.Throttled(30)), put(server))
        }
    }

    @Test
    fun `any 2xx answer counts as stored`() = runBlocking {
        for (code in listOf(202, 203, 205, 206)) {
            TestServer().use { server ->
                server.enqueue(code, "")
                assertEquals(PutOutcome.Stored(null), put(server).okValue(), "status $code")
            }
        }
    }

    @Test
    fun `an etag that cannot be sent is a per-object rejection and no request is made`() = runBlocking {
        val rejected = DavResult.Failed(RemoteFailure.Rejected(400))
        TestServer().use { server ->
            assertEquals(rejected, put(server, Precondition.IfMatch("\"Grüße\"")))
            assertEquals(rejected, put(server, Precondition.IfMatch("")))
            assertEquals(rejected, put(server, Precondition.IfMatch("\"a\r\nX: 1\"")))
            assertEquals(rejected, davClient(server).delete(href, "\"ä\""))
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `a 503 on PUT keeps Retry-After and a dot segment in the address is refused`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(503, "", "Retry-After" to "90")
            assertEquals(DavResult.Failed(RemoteFailure.ServerError(503, 90)), put(server))
            assertEquals(failed(ProtocolIssue.INVALID_HREF), davClient(server).put(CALENDAR + "../x.ics", ics, Precondition.CreateOnly, false))
            assertEquals(1, server.requestCount)
        }
    }


    @Test
    fun `a redirect on PUT is not followed`() = runBlocking {
        TestServer().use { server ->
            TestServer().use { elsewhere ->
                server.enqueue(307, "", "Location" to elsewhere.url(href).toString())
                assertEquals(failed(ProtocolIssue.UNEXPECTED_REDIRECT), put(server))
                assertEquals(0, elsewhere.requestCount)
            }
        }
    }

    @Test
    fun `an unreachable server is unreachable`() = runBlocking {
        val closedPort = TestServer().use { server -> davClient(server) }
        assertEquals(DavResult.Failed(RemoteFailure.Unreachable), closedPort.put(href, ics, Precondition.CreateOnly, false))
        assertEquals(DavResult.Failed(RemoteFailure.Unreachable), closedPort.delete(href, etag))
    }

    @Test
    fun `no failure of a write carries event content or a response body`() = runBlocking {
        for (code in listOf(400, 403, 409, 500, 507)) {
            TestServer().use { server ->
                server.enqueue(code, "<html>echo of the event: $SECRET</html>")
                val result = put(server)
                assertFalse(result.toString().contains(SECRET), "status $code: $result")
            }
        }
    }

    // ---- DELETE ----

    @Test
    fun `delete sends If-Match exactly and maps the outcomes`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(204)
            server.enqueue(200)
            server.enqueue(404)
            server.enqueue(412)
            val client = davClient(server)

            assertEquals(DeleteOutcome.Deleted, client.delete(href, etag).okValue())
            assertEquals(DeleteOutcome.Deleted, client.delete(href, etag).okValue())
            assertEquals(DeleteOutcome.NotFound, client.delete(href, etag).okValue())
            assertEquals(DeleteOutcome.PreconditionFailed, client.delete(href, etag).okValue())

            val request = server.takeRequest()
            assertEquals("DELETE", request.method)
            assertEquals(href, request.url.encodedPath)
            assertEquals(etag, request.headers["If-Match"])
        }
    }

    @Test
    fun `other statuses on DELETE map to the failure classes`() = runBlocking {
        val cases = mapOf(
            401 to RemoteFailure.AuthInvalid,
            403 to RemoteFailure.Forbidden,
            405 to RemoteFailure.Rejected(405),
            409 to RemoteFailure.Rejected(409),
            429 to RemoteFailure.Throttled(null),
            500 to RemoteFailure.ServerError(500),
            503 to RemoteFailure.ServerError(503),
        )
        for ((code, failure) in cases) {
            TestServer().use { server ->
                server.enqueue(code, "")
                assertEquals(DavResult.Failed(failure), davClient(server).delete(href, etag), "status $code")
            }
        }
    }

    @Test
    fun `the write calls use a sub path and the same hrefs as the reads`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(201)
            val sub = "/nextcloud/remote.php/dav/calendars/alice/personal/standup.ics"
            davClient(server, subPath = "/nextcloud").put(sub, ics, Precondition.CreateOnly, false)
            assertEquals(sub, server.takeRequest().url.encodedPath)
        }
    }
}
