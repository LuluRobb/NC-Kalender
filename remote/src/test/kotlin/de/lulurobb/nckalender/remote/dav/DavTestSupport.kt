package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.TestXml
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.testFactory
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
