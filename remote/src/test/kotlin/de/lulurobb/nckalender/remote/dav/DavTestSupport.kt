package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.TestXml
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.bodyText
import de.lulurobb.nckalender.remote.testFactory
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import java.util.concurrent.CopyOnWriteArrayList
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import org.kxml2.io.KXmlParser

/** kxml2 as the pull parser, as in all JVM tests (Android uses the platform parser). */
internal val kxmlParsers = XmlParserFactory { KXmlParser() }

internal const val TEST_USER_AGENT = "NC Kalender/0.1.0 (Android 15; Test)"

internal fun davClient(
    server: TestServer,
    subPath: String = "",
    parsers: XmlParserFactory = kxmlParsers,
    timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE,
): DavClient =
    testFactory(userAgent = TEST_USER_AGENT).davClient(server.base(subPath), RemoteCredentials("alice", SECRET), parsers, timeouts)

/** Queues a 207 answer from a test resource. */
internal fun TestServer.enqueueXml(resource: String, status: Int = 207) =
    enqueue(status, TestXml.load(resource), "Content-Type" to "application/xml; charset=utf-8")

internal fun TestServer.enqueueMultistatus(xml: String) =
    enqueue(207, xml, "Content-Type" to "application/xml; charset=utf-8")

internal const val CALENDAR = "/remote.php/dav/calendars/alice/personal/"
internal const val EMPTY_MULTISTATUS = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:"></d:multistatus>"""

/**
 * Answers multiget REPORTs from a function and GETs from another, and records what was asked. [report] gets the hrefs of
 * the request (canonical form, as sent) and returns the whole multistatus body.
 */
internal class MultigetDispatcher(
    private val report: (List<String>) -> String,
    private val get: (String) -> MockResponse = { MockResponse.Builder().code(404).build() },
) : Dispatcher() {
    val reportSizes = CopyOnWriteArrayList<Int>()
    val gets = CopyOnWriteArrayList<String>()

    override fun dispatch(request: RecordedRequest): MockResponse = when (request.method) {
        "REPORT" -> {
            val hrefs = Regex("<d:href>([^<]*)</d:href>").findAll(request.bodyText).map { it.groupValues[1] }.toList()
            reportSizes += hrefs.size
            MockResponse.Builder().code(207).body(report(hrefs)).build()
        }
        "GET" -> {
            gets += request.url.encodedPath
            get(request.url.encodedPath)
        }
        else -> MockResponse.Builder().code(405).build()
    }
}

/** One multistatus response with data. [text] must be XML-safe. */
internal fun dataEntry(href: String, text: String, etag: String = "\"e\""): String =
    """<d:response><d:href>$href</d:href><d:propstat><d:prop><d:getetag>$etag</d:getetag><cal:calendar-data>$text</cal:calendar-data></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"""

internal fun multistatusOf(vararg entries: String): String = multistatusOf(entries.toList())

internal fun multistatusOf(entries: List<String>): String =
    """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav">${entries.joinToString("")}</d:multistatus>"""

internal fun okBody(text: String, etag: String? = null): MockResponse {
    val builder = MockResponse.Builder().code(200).body(text)
    if (etag != null) builder.addHeader("ETag", etag)
    return builder.build()
}
