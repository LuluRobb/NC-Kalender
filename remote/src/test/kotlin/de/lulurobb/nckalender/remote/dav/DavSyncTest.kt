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
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.ForwardingSource
import okio.buffer
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.util.zip.GZIPOutputStream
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
    fun `only a response level 404 is a deletion, any other entry without a 2xx etag fails the call`() = runBlocking {
        val broken = mapOf(
            "404 propstat only (property not found, the resource exists)" to
                """<d:response><d:href>${CALENDAR}x.ics</d:href><d:propstat><d:prop><d:getetag/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response>""",
            "403 propstat" to
                """<d:response><d:href>${CALENDAR}x.ics</d:href><d:propstat><d:prop><d:getetag/></d:prop><d:status>HTTP/1.1 403 Forbidden</d:status></d:propstat></d:response>""",
            "unreadable status" to
                """<d:response><d:href>${CALENDAR}x.ics</d:href><d:propstat><d:prop><d:getetag>"e"</d:getetag></d:prop><d:status>garbage</d:status></d:propstat></d:response>""",
            "response level 403" to """<d:response><d:href>${CALENDAR}x.ics</d:href><d:status>HTTP/1.1 403 Forbidden</d:status></d:response>""",
            "response level 410" to """<d:response><d:href>${CALENDAR}x.ics</d:href><d:status>HTTP/1.1 410 Gone</d:status></d:response>""",
            "no status at all" to """<d:response><d:href>${CALENDAR}x.ics</d:href></d:response>""",
        )
        for ((name, entry) in broken) {
            TestServer().use { server ->
                val xml = """<d:multistatus xmlns:d="DAV:">$entry<d:sync-token>${sync}9</d:sync-token></d:multistatus>"""
                server.enqueueMultistatus(xml)
                assertEquals(failed(ProtocolIssue.MISSING_FIELD), davClient(server).syncCollection(CALENDAR, null), name)
                server.enqueueMultistatus(xml)
                assertEquals(failed(ProtocolIssue.MISSING_FIELD), davClient(server).objectEtags(CALENDAR), name)
            }
        }
    }

    @Test
    fun `a response level 404 is a deletion in sync-collection and skipped in the full list`() = runBlocking {
        TestServer().use { server ->
            val xml = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>${CALENDAR}gone.ics</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response><d:sync-token>${sync}9</d:sync-token></d:multistatus>"""
            server.enqueueMultistatus(xml)
            assertEquals(listOf(CALENDAR + "gone.ics"), davClient(server).syncCollection(CALENDAR, null).okValue().deleted)
            server.enqueueMultistatus(xml)
            assertEquals(emptyList(), davClient(server).objectEtags(CALENDAR).okValue())
        }
    }

    @Test
    fun `entries outside the collection fail the call`() = runBlocking {
        TestServer().use { server ->
            val xml = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/remote.php/dav/calendars/mallory/personal/x.ics</d:href><d:propstat><d:prop><d:getetag>"e"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response><d:sync-token>${sync}9</d:sync-token></d:multistatus>"""
            server.enqueueMultistatus(xml)
            assertEquals(failed(ProtocolIssue.FOREIGN_HREF), davClient(server).syncCollection(CALENDAR, null))
            server.enqueueMultistatus(xml)
            assertEquals(failed(ProtocolIssue.FOREIGN_HREF), davClient(server).objectEtags(CALENDAR))
        }
    }

    @Test
    fun `an answer cut off before the root end tag never gives a delta or a list`() = runBlocking {
        TestServer().use { server ->
            val full = TestXml.load("query-etags.xml")
            val cut = full.trimEnd().removeSuffix("</d:multistatus>")
            server.enqueueMultistatus(cut)
            assertEquals(failed(ProtocolIssue.UNREADABLE), davClient(server).objectEtags(CALENDAR))
            server.enqueueMultistatus(TestXml.load("sync-initial.xml").trimEnd().removeSuffix("</d:multistatus>"))
            assertEquals(failed(ProtocolIssue.UNREADABLE), davClient(server).syncCollection(CALENDAR, null))
        }
    }

    @Test
    fun `an answer with a DOCTYPE is refused`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY a "b">]><d:multistatus xmlns:d="DAV:"><d:sync-token>t</d:sync-token></d:multistatus>""",
            )
            assertEquals(failed(ProtocolIssue.UNREADABLE), davClient(server).syncCollection(CALENDAR, null))
        }
    }

    @Test
    fun `an answer over the limits is too large`() = runBlocking {
        TestServer().use { server ->
            val items = "<d:x/>".repeat(6_000)
            server.enqueueMultistatus(
                """<d:multistatus xmlns:d="DAV:"><d:response><d:href>${CALENDAR}x.ics</d:href><d:propstat><d:prop>$items</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>""",
            )
            assertEquals(failed(ProtocolIssue.TOO_LARGE), davClient(server).objectEtags(CALENDAR))
        }
    }

    @Test
    fun `a response with several hrefs is every one of them`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                """<d:multistatus xmlns:d="DAV:"><d:response><d:href>${CALENDAR}a.ics</d:href><d:href>${CALENDAR}b.ics</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response><d:sync-token>${sync}9</d:sync-token></d:multistatus>""",
            )
            assertEquals(listOf(CALENDAR + "a.ics", CALENDAR + "b.ics"), davClient(server).syncCollection(CALENDAR, null).okValue().deleted)
        }
    }

    @Test
    fun `a href with a dot segment in an answer fails the call`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                """<d:multistatus xmlns:d="DAV:"><d:response><d:href>${CALENDAR}%2E%2E/x.ics</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response><d:sync-token>${sync}9</d:sync-token></d:multistatus>""",
            )
            assertEquals(failed(ProtocolIssue.INVALID_HREF), davClient(server).syncCollection(CALENDAR, null))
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

    private val standupText = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Example//Test//EN\r\nBEGIN:VEVENT\r\n" +
        "UID:standup-1@example.org\r\nSUMMARY:Stand-up & coffee <daily> Gr\u00fc\u00dfe\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"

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
    fun `GET asks for identity encoding so that the etag header is the real one`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, standupText, "ETag" to standup.etag)
            val fetched = davClient(server).get(standup.href).okValue()!!
            assertEquals("identity", server.takeRequest().headers["Accept-Encoding"])
            assertEquals(standup.etag, fetched.etag)
        }
    }

    @Test
    fun `GET still takes a gzip answer from a server that ignores identity`() = runBlocking {
        TestServer().use { server ->
            val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(standupText.toByteArray(Charsets.UTF_8)) } }
            server.enqueue(
                MockResponse.Builder().code(200).addHeader("Content-Encoding", "gzip").addHeader("ETag", standup.etag)
                    .body(Buffer().write(packed.toByteArray())).build(),
            )
            val fetched = davClient(server).get(standup.href).okValue()!!
            assertContentEquals(standupText.toByteArray(Charsets.UTF_8), fetched.ics)
            assertEquals(standup.etag, fetched.etag)
        }
    }

    private fun gzipBytes(data: ByteArray) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(data) } }.toByteArray()

    private fun gzipResponse(bytes: ByteArray, encoding: String = "gzip") =
        MockResponse.Builder().code(200).addHeader("Content-Encoding", encoding).body(Buffer().write(bytes)).build()

    @Test
    fun `GET takes x-gzip and any case or spacing of gzip`() = runBlocking {
        for (encoding in listOf("x-gzip", "X-GZIP", " GZip ")) {
            TestServer().use { server ->
                server.enqueue(gzipResponse(gzipBytes(standupText.toByteArray(Charsets.UTF_8)), encoding))
                assertContentEquals(standupText.toByteArray(Charsets.UTF_8), davClient(server).get(standup.href).okValue()!!.ics, encoding)
            }
        }
    }

    @Test
    fun `GET refuses several codings and takes identity`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(gzipResponse(gzipBytes("x".toByteArray()), "gzip, br"))
            assertEquals(failed(ProtocolIssue.ENCODING), davClient(server).get(standup.href))
        }
        TestServer().use { server ->
            server.enqueue(200, standupText, "Content-Encoding" to "identity")
            assertContentEquals(standupText.toByteArray(Charsets.UTF_8), davClient(server).get(standup.href).okValue()!!.ics)
        }
    }

    @Test
    fun `GET of a gzip body that inflates beyond the size limit is too large`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(gzipResponse(gzipBytes(ByteArray((DavClient.MAX_OBJECT_BYTES + 1024).toInt()))))
            assertEquals(failed(ProtocolIssue.TOO_LARGE), davClient(server).get(standup.href))
        }
    }

    @Test
    fun `GET of a corrupt or truncated gzip body is a classified failure, not an exception`() = runBlocking {
        val packed = gzipBytes(standupText.toByteArray(Charsets.UTF_8))
        for (bad in listOf("not gzip at all".toByteArray(), packed.copyOf(packed.size / 2))) {
            TestServer().use { server ->
                server.enqueue(gzipResponse(bad))
                assertEquals(failed(ProtocolIssue.ENCODING), davClient(server).get(standup.href))
            }
        }
    }

    /** Incompressible bytes, so that the packed body is long and a cut-off falls inside it. */
    private fun longGzipResponse() = gzipResponse(gzipBytes(java.util.Random(7).let { random -> ByteArray(20_000).also { random.nextBytes(it) } }))

    @Test
    fun `GET of a gzip body whose connection ends mid-body with an EOFException is a network failure, not an encoding problem`() = runBlocking {
        // Okio throws an EOFException when the connection ends inside the body: the same exception the gzip decoder uses.
        val dropping = Interceptor { chain ->
            val response = chain.proceed(chain.request())
            val real = response.body.source()
            val cut = object : ForwardingSource(real) {
                var seen = 0L
                override fun read(sink: Buffer, byteCount: Long): Long {
                    if (seen >= 1_000) throw EOFException("connection ended")
                    val n = super.read(sink, minOf(byteCount, 1_000 - seen))
                    if (n > 0) seen += n
                    return n
                }
            }
            response.newBuilder().body(cut.buffer().asResponseBody(response.body.contentType(), -1)).build()
        }
        TestServer(tls = false).use { server ->
            server.enqueue(longGzipResponse())
            val client = OkHttpDavClient(OkHttpClient.Builder().addInterceptor(dropping).build(), server.url("/"), kxmlParsers)
            assertEquals(DavResult.Failed(RemoteFailure.Unreachable), client.get(standup.href))
        }
    }

    @Test
    fun `GET of a gzip body cut off by the connection keeps OkHttp's own classification, not an encoding problem`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                MockResponse.Builder().code(200).addHeader("Content-Encoding", "gzip").body(Buffer().write(gzipBytes(ByteArray(20_000) { (it * 31).toByte() })))
                    .onResponseBody(mockwebserver3.SocketEffect.CloseSocket()).build(),
            )
            // OkHttp ends such a body with a ProtocolException: a malformed exchange, never an encoding problem.
            assertEquals(failed(ProtocolIssue.MALFORMED_EXCHANGE), davClient(server).get(standup.href))
        }
    }

    @Test
    fun `GET of an empty 200 with Content-Encoding gzip is a classified failure`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(gzipResponse(ByteArray(0)))
            assertEquals(failed(ProtocolIssue.ENCODING), davClient(server).get(standup.href))
        }
    }

    @Test
    fun `GET refuses an encoding it cannot read`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, "x", "Content-Encoding" to "zstd")
            assertEquals(failed(ProtocolIssue.ENCODING), davClient(server).get(standup.href))
        }
    }

    @Test
    fun `a suffixed etag header stays unusable and no second request is made`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, standupText, "ETag" to "\"0123456789abcdef0123456789abcdef-zstd\"")
            assertNull(davClient(server).get(standup.href).okValue()!!.etag)
            assertEquals(1, server.requestCount)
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

    @Test
    fun `a top level 507 on a REPORT means answer too large and is treated like a truncated answer`() = runBlocking {
        TestServer().use { server ->
            val client = davClient(server)
            server.enqueue(507, "")
            assertEquals(failed(ProtocolIssue.TRUNCATED), client.syncCollection(CALENDAR, null))
            server.enqueue(507, "")
            assertEquals(failed(ProtocolIssue.TRUNCATED), client.objectEtags(CALENDAR))
        }
    }

    @Test
    fun `503 keeps Retry-After, a huge value is capped, 408 is transient`() = runBlocking {
        TestServer().use { server ->
            val client = davClient(server)
            server.enqueue(503, "", "Retry-After" to "120")
            assertEquals(DavResult.Failed(RemoteFailure.ServerError(503, 120)), client.syncCollection(CALENDAR, null))
            server.enqueue(503, "", "Retry-After" to "99999999")
            assertEquals(DavResult.Failed(RemoteFailure.ServerError(503, 3600)), client.objectEtags(CALENDAR))
            server.enqueue(429, "", "Retry-After" to "99999999")
            assertEquals(DavResult.Failed(RemoteFailure.Throttled(3600)), client.calendars(CALENDAR))
            server.enqueue(408, "")
            server.enqueue(408, "") // OkHttp itself repeats a request once after a 408
            assertEquals(DavResult.Failed(RemoteFailure.ServerError(408)), client.syncCollection(CALENDAR, null))
        }
    }

    @Test
    fun `supported-report in the body of any error answer to a REPORT means unsupported`() = runBlocking {
        for (code in listOf(400, 403, 404, 409, 415, 500, 503)) {
            TestServer().use { server ->
                server.enqueue(code, TestXml.load("error-supported-report.xml"))
                assertEquals(failed(ProtocolIssue.UNSUPPORTED_REPORT), davClient(server).syncCollection(CALENDAR, null), "status $code")
                server.enqueue(code, TestXml.load("error-supported-report.xml"))
                assertEquals(failed(ProtocolIssue.UNSUPPORTED_REPORT), davClient(server).objectEtags(CALENDAR), "status $code")
            }
        }
    }
}
