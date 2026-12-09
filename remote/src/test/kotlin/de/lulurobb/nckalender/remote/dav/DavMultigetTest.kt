package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.TestXml
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.okValue
import de.lulurobb.nckalender.remote.xml.MultistatusReader
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** calendar-multiget: three states, fallbacks, halving and per-object failures (review round, architektur 7.5 step 4.4). */
class DavMultigetTest {

    private val standupText = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Example//Test//EN\r\nBEGIN:VEVENT\r\n" +
        "UID:standup-1@example.org\r\nSUMMARY:Stand-up & coffee <daily> Gr\u00fc\u00dfe\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
    private val lunchText = "BEGIN:VCALENDAR\nVERSION:2.0\nBEGIN:VEVENT\nUID:lunch-1@example.org\nSUMMARY:Lunch\nEND:VEVENT\nEND:VCALENDAR\n"

    private fun href(name: String) = CALENDAR + name
    private fun failed(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))
    private fun found(entry: MultigetEntry) = assertIs<MultigetEntry.Found>(entry).value

    @Test
    fun `found, reported 404 and no entry are three different states, in request order`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("multiget.xml")
            server.enqueue(404, "") // the single GET for the href without an entry in the answer
            val wanted = listOf(href("lunch with bob.ics"), href("secret.ics"), href("standup.ics"), href("never-answered.ics"))

            val entries = davClient(server).multiget(CALENDAR, wanted).okValue()

            assertEquals(listOf(href("lunch%20with%20bob.ics"), href("secret.ics"), href("standup.ics"), href("never-answered.ics")), entries.map { it.href })
            assertContentEquals(lunchText.toByteArray(Charsets.UTF_8), found(entries[0]).ics)
            assertEquals("\"fedcba9876543210fedcba9876543210\"", found(entries[0]).etag)
            assertEquals(MultigetEntry.NotFound(href("secret.ics")), entries[1])
            // CRLF written as character references survives the XML parser, the entities are resolved.
            assertContentEquals(standupText.toByteArray(Charsets.UTF_8), found(entries[2]).ics)
            // "No entry" was settled by an own GET: the server said 404 for that one.
            assertEquals(MultigetEntry.NotFound(href("never-answered.ics")), entries[3])

            val report = server.takeRequest()
            assertEquals("REPORT", report.method)
            assertEquals("GET", server.takeRequest().method)
        }
    }

    @Test
    fun `an href without an entry is fetched alone and found`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(multistatusOf())
            server.enqueue(200, standupText, "ETag" to "\"0123456789abcdef0123456789abcdef\"")
            val entries = davClient(server).multiget(CALENDAR, listOf(href("standup.ics"))).okValue()
            assertContentEquals(standupText.toByteArray(Charsets.UTF_8), found(entries.single()).ics)
            assertEquals("\"0123456789abcdef0123456789abcdef\"", found(entries.single()).etag)
        }
    }

    @Test
    fun `no entry stays unknown, never not found, when the single fetches are used up`() = runBlocking {
        TestServer().use { server ->
            val dispatcher = MultigetDispatcher(report = { multistatusOf() })
            server.server.dispatcher = dispatcher
            val wanted = List(30) { href("e$it.ics") }

            val entries = davClient(server).multiget(CALENDAR, wanted).okValue()

            assertEquals(25, dispatcher.gets.size)
            assertEquals(List(25) { MultigetEntry.NotFound(wanted[it]) }, entries.take(25))
            assertEquals(List(5) { MultigetEntry.Unknown(wanted[25 + it]) }, entries.drop(25))
        }
    }

    @Test
    fun `more than 50 hrefs go out in batches of 50 and duplicates are asked once`() = runBlocking {
        TestServer().use { server ->
            val dispatcher = MultigetDispatcher(report = { hrefs -> multistatusOf(hrefs.map { dataEntry(it, "x") }) })
            server.server.dispatcher = dispatcher
            val hrefs = List(70) { href("event-$it.ics") } + List(50) { href("event-$it.ics") } + href("event-5.ics")

            val entries = davClient(server).multiget(CALENDAR, hrefs).okValue()

            assertEquals(70, entries.size)
            assertTrue(entries.all { it is MultigetEntry.Found })
            assertEquals(listOf(50, 20), dispatcher.reportSizes)
            assertTrue(dispatcher.gets.isEmpty())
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
    fun `requested hrefs must lie under the collection and be objects`() = runBlocking {
        TestServer().use { server ->
            val client = davClient(server)
            val invalid = listOf(
                listOf("/remote.php/dav/calendars/mallory/personal/x.ics"),
                listOf(CALENDAR),
                listOf(CALENDAR + "sub/"),
                listOf("/"),
            )
            for (hrefs in invalid) {
                assertEquals(failed(ProtocolIssue.INVALID_REQUEST), client.multiget(CALENDAR, hrefs), hrefs.toString())
            }
            assertEquals(failed(ProtocolIssue.INVALID_HREF), client.multiget(CALENDAR, listOf(CALENDAR + "%2E%2E/x.ics")))
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `a foreign href in the answer fails the batch and the objects are fetched one by one`() = runBlocking {
        TestServer().use { server ->
            val dispatcher = MultigetDispatcher(
                report = { multistatusOf(dataEntry("/remote.php/dav/calendars/mallory/personal/x.ics", "evil")) },
                get = { path -> okBody("text of $path") },
            )
            server.server.dispatcher = dispatcher
            val entries = davClient(server).multiget(CALENDAR, listOf(href("a.ics"), href("b.ics"))).okValue()

            assertEquals(listOf(2, 1, 1), dispatcher.reportSizes)
            assertEquals(listOf(href("a.ics"), href("b.ics")), dispatcher.gets)
            assertEquals("text of ${href("a.ics")}", String(found(entries[0]).ics, Charsets.UTF_8))
            assertEquals("text of ${href("b.ics")}", String(found(entries[1]).ics, Charsets.UTF_8))
        }
    }

    @Test
    fun `an answer that is cut off, or has an entry without data, is halved down to single fetches`() = runBlocking {
        val cut = { _: List<String> -> multistatusOf(dataEntry(href("a.ics"), "x")).removeSuffix("</d:multistatus>") }
        val noData = { hrefs: List<String> ->
            multistatusOf(hrefs.map { """<d:response><d:href>$it</d:href><d:propstat><d:prop><d:getetag>"e"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>""" })
        }
        for (report in listOf(cut, noData)) {
            TestServer().use { server ->
                val dispatcher = MultigetDispatcher(report = report, get = { okBody("body") })
                server.server.dispatcher = dispatcher
                val entries = davClient(server).multiget(CALENDAR, listOf(href("a.ics"), href("b.ics"))).okValue()
                assertTrue(entries.all { it is MultigetEntry.Found })
                assertEquals(2, dispatcher.gets.size)
            }
        }
    }

    @Test
    fun `one object that is too large only fails itself, its neighbours are fetched`() = runBlocking {
        TestServer().use { server ->
            val huge = "y".repeat((MultistatusReader.MAX_TEXT_CHARS + 100).toInt())
            val dispatcher = MultigetDispatcher(
                report = { hrefs ->
                    if (hrefs.any { it.endsWith("poison.ics") }) {
                        multistatusOf(dataEntry(hrefs.first(), huge))
                    } else {
                        multistatusOf(hrefs.map { dataEntry(it, "ok") })
                    }
                },
                get = { path -> if (path.endsWith("poison.ics")) MockResponse.Builder().code(204).build() else okBody("single") },
            )
            server.server.dispatcher = dispatcher
            val wanted = listOf(href("good1.ics"), href("poison.ics"), href("good2.ics"), href("good3.ics"))

            val entries = davClient(server).multiget(CALENDAR, wanted).okValue()

            assertEquals(listOf(4, 2, 1, 1, 2), dispatcher.reportSizes)
            assertEquals(listOf(href("poison.ics")), dispatcher.gets)
            assertIs<MultigetEntry.Found>(entries[0])
            assertEquals(MultigetEntry.Failed(href("poison.ics"), RemoteFailure.Protocol(ProtocolIssue.UNREADABLE)), entries[1])
            assertIs<MultigetEntry.Found>(entries[2])
            assertIs<MultigetEntry.Found>(entries[3])
        }
    }

    @Test
    fun `one huge event never stalls its calendar, a single GET still delivers it`() = runBlocking {
        TestServer().use { server ->
            val huge = "y".repeat((MultistatusReader.MAX_TEXT_CHARS + 100).toInt())
            val dispatcher = MultigetDispatcher(report = { hrefs -> multistatusOf(dataEntry(hrefs.first(), huge)) }, get = { okBody("small") })
            server.server.dispatcher = dispatcher
            val entries = davClient(server).multiget(CALENDAR, listOf(href("a.ics"), href("b.ics"))).okValue()
            assertTrue(entries.all { it is MultigetEntry.Found })
        }
    }

    @Test
    fun `a single object over the GET limit is a per-object failure`() = runBlocking {
        TestServer().use { server ->
            val tooBig = DavClient.MAX_OBJECT_BYTES.toInt() + 1
            server.enqueueMultistatus(multistatusOf())
            server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(ByteArray(tooBig))).build())
            val entries = davClient(server).multiget(CALENDAR, listOf(href("a.ics"))).okValue()
            assertEquals(MultigetEntry.Failed(href("a.ics"), RemoteFailure.Protocol(ProtocolIssue.TOO_LARGE)), entries.single())
        }
    }

    @Test
    fun `a corrupt gzip single fetch is a per-object failure, not an offline abort of the call`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(multistatusOf())
            server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Encoding", "gzip").body(Buffer().write(ByteArray(0))).build())
            server.enqueueMultistatus(multistatusOf())
            server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Encoding", "gzip").body("not gzip at all").build())
            val first = davClient(server).multiget(CALENDAR, listOf(href("a.ics"))).okValue()
            assertEquals(MultigetEntry.Failed(href("a.ics"), RemoteFailure.Protocol(ProtocolIssue.ENCODING)), first.single())
            val second = davClient(server).multiget(CALENDAR, listOf(href("b.ics"))).okValue()
            assertEquals(MultigetEntry.Failed(href("b.ics"), RemoteFailure.Protocol(ProtocolIssue.ENCODING)), second.single())
        }
    }

    @Test
    fun `run level failures fail the whole call and are not halved`() = runBlocking {
        val cases = mapOf(
            503 to RemoteFailure.ServerError(503),
            500 to RemoteFailure.ServerError(500),
            401 to RemoteFailure.AuthInvalid,
            429 to RemoteFailure.Throttled(null),
            403 to RemoteFailure.Forbidden,
        )
        for ((code, failure) in cases) {
            TestServer().use { server ->
                server.enqueue(code, "")
                val result = davClient(server).multiget(CALENDAR, listOf(href("a.ics"), href("b.ics")))
                assertEquals(DavResult.Failed(failure), result, "status $code")
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test
    fun `a failing single fetch fails the whole call`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(multistatusOf())
            server.enqueue(503, "")
            assertEquals(DavResult.Failed(RemoteFailure.ServerError(503)), davClient(server).multiget(CALENDAR, listOf(href("a.ics"))))
        }
    }

    @Test
    fun `decoded data with U+FFFD is fetched again as raw bytes`() = runBlocking {
        TestServer().use { server ->
            // A multi-byte character that a fold cut in two: the XML decoder can only give U+FFFD, GET has the bytes.
            val raw = "SUMMARY:A".toByteArray() + byteArrayOf(0xC3.toByte(), 0x0D, 0x0A, 0xA4.toByte()) + "\r\n".toByteArray()
            val dispatcher = MultigetDispatcher(
                report = { hrefs -> multistatusOf(hrefs.map { dataEntry(it, "SUMMARY:A&#65533;") }) },
                get = { MockResponse.Builder().code(200).body(Buffer().write(raw)).addHeader("ETag", "\"0123456789abcdef0123456789abcdef\"").build() },
            )
            server.server.dispatcher = dispatcher
            val entries = davClient(server).multiget(CALENDAR, listOf(href("a.ics"))).okValue()
            assertContentEquals(raw, found(entries.single()).ics)
            assertEquals(1, dispatcher.gets.size)
        }
    }

    @Test
    fun `damaged data beyond the single fetch limit is a per-object failure with the encoding code`() = runBlocking {
        TestServer().use { server ->
            val dispatcher = MultigetDispatcher(
                report = { hrefs -> multistatusOf(hrefs.map { dataEntry(it, "A&#65533;") }) },
                get = { okBody("raw") },
            )
            server.server.dispatcher = dispatcher
            val wanted = List(30) { href("e$it.ics") }
            val entries = davClient(server).multiget(CALENDAR, wanted).okValue()
            assertEquals(25, entries.count { it is MultigetEntry.Found })
            assertEquals(
                List(5) { MultigetEntry.Failed(wanted[25 + it], RemoteFailure.Protocol(ProtocolIssue.ENCODING)) },
                entries.drop(25),
            )
        }
    }

    @Test
    fun `literal non ASCII characters, also outside the BMP, arrive as UTF-8 bytes with and without a declaration`() = runBlocking {
        val text = "SUMMARY:caf\u00e9 \uD83D\uDE00 Gr\u00fc\u00dfe"
        for (declaration in listOf("", """<?xml version="1.0" encoding="utf-8"?>""")) {
            TestServer().use { server ->
                val body = multistatusOf(dataEntry(href("a.ics"), text)).replace("""<?xml version="1.0"?>""", declaration)
                server.enqueue(MockResponse.Builder().code(207).body(Buffer().write(body.toByteArray(Charsets.UTF_8))).build())
                val entries = davClient(server).multiget(CALENDAR, listOf(href("a.ics"))).okValue()
                assertContentEquals(text.toByteArray(Charsets.UTF_8), found(entries.single()).ics, "declaration: $declaration")
            }
        }
    }

    @Test
    fun `a literal CR LF inside calendar data arrives as LF, a character reference keeps the CR`() = runBlocking {
        TestServer().use { server ->
            val literal = multistatusOf(dataEntry(href("a.ics"), "A\r\nB&#13;\nC"))
            server.enqueue(MockResponse.Builder().code(207).body(literal).build())
            val entries = davClient(server).multiget(CALENDAR, listOf(href("a.ics"))).okValue()
            assertEquals("A\nB\r\nC", String(found(entries.single()).ics, Charsets.UTF_8))
        }
    }

    @Test
    fun `an answer with a DOCTYPE is not trusted, the object is fetched alone`() = runBlocking {
        TestServer().use { server ->
            val dispatcher = MultigetDispatcher(
                report = { """<?xml version="1.0"?><!DOCTYPE d [<!ENTITY a "b">]>""" + multistatusOf().substringAfter("?>") },
                get = { okBody("single") },
            )
            server.server.dispatcher = dispatcher
            val entries = davClient(server).multiget(CALENDAR, listOf(href("a.ics"))).okValue()
            assertEquals("single", String(found(entries.single()).ics, Charsets.UTF_8))
        }
    }

    @Test
    fun `entries, fetched objects and failures print no content (SE-02)`() {
        val object1 = FetchedObject("/x/secret-name.ics", "\"e\"", "SUMMARY:$SECRET".toByteArray())
        val object2 = FetchedObject("/x/secret-name.ics", "\"e\"", "SUMMARY:$SECRET".toByteArray())
        assertEquals(object1, object2)
        assertEquals(object1.hashCode(), object2.hashCode())
        assertFalse(object1 == FetchedObject("/x/secret-name.ics", "\"e\"", "other".toByteArray()))
        assertEquals(MultigetEntry.Found(object1), MultigetEntry.Found(object2))
        val texts = listOf(
            object1.toString(),
            MultigetEntry.Found(object1).toString(),
            MultigetEntry.NotFound("/x/secret-name.ics").toString(),
            MultigetEntry.Unknown("/x/secret-name.ics").toString(),
            MultigetEntry.Failed("/x/secret-name.ics", RemoteFailure.Protocol(ProtocolIssue.TOO_LARGE)).toString(),
        )
        texts.forEach {
            assertFalse(it.contains(SECRET), it)
            assertFalse(it.contains("secret-name"), it)
        }
        assertTrue(object1.toString().contains("bytes"))
    }
}
