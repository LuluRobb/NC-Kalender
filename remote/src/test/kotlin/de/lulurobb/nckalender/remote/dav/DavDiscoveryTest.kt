package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.TestXml
import de.lulurobb.nckalender.remote.bodyText
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.okValue
import de.lulurobb.nckalender.remote.testFactory
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import kotlinx.coroutines.runBlocking
import org.kxml2.io.KXmlParser
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Discovery and calendar list (KA-01, TE-14, architektur 7.3) against synthetic answers in the style of sabre/dav. */
class DavDiscoveryTest {

    private val home = "/remote.php/dav/calendars/alice/"

    private fun failed(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))

    @Test
    fun `the principal request is a PROPFIND at depth 0 with authentication`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("principal-discovery.xml")

            val principal = davClient(server).currentUserPrincipal().okValue()

            assertEquals("/remote.php/dav/principals/users/alice/", principal)
            val request = server.takeRequest()
            assertEquals("PROPFIND", request.method)
            assertEquals("/remote.php/dav/", request.url.encodedPath)
            assertEquals("0", request.headers["Depth"])
            assertTrue(request.headers["Content-Type"]!!.startsWith("application/xml"))
            assertTrue(request.bodyText.contains("current-user-principal"))
            assertEquals(TEST_USER_AGENT, request.headers["User-Agent"])
            val expected = "Basic " + Base64.getEncoder().encodeToString("alice:$SECRET".toByteArray())
            assertEquals(expected, request.headers["Authorization"])
        }
    }

    @Test
    fun `a sub path of the server is kept for the first request and not added again to hrefs`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                TestXml.load("principal-discovery.xml").replace("/remote.php/dav/principals", "/nextcloud/remote.php/dav/principals"),
            )
            val principal = davClient(server, subPath = "/nextcloud").currentUserPrincipal().okValue()
            assertEquals("/nextcloud/remote.php/dav/principals/users/alice/", principal)
            assertEquals("/nextcloud/remote.php/dav/", server.takeRequest().url.encodedPath)

            server.enqueueXml("principal-minimal.xml")
            davClient(server, subPath = "/nextcloud").principal(principal)
            assertEquals("/nextcloud/remote.php/dav/principals/users/alice/", server.takeRequest().url.encodedPath)
        }
    }

    @Test
    fun `a principal answer without the property is a missing field`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(EMPTY_MULTISTATUS)
            assertEquals(failed(ProtocolIssue.MISSING_FIELD), davClient(server).currentUserPrincipal())
        }
    }

    @Test
    fun `the principal gives home name default calendar and lower case mailto addresses`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("principal-info.xml")

            val info = davClient(server).principal("/remote.php/dav/principals/users/alice/").okValue()

            assertEquals(
                PrincipalInfo(
                    homeHref = "/remote.php/dav/calendars/alice/",
                    displayName = "Alice Example",
                    defaultCalendarHref = "/remote.php/dav/calendars/alice/personal/",
                    userAddresses = listOf("mailto:alice@example.org", "mailto:alice.work@example.org"),
                ),
                info,
            )
            val request = server.takeRequest()
            assertEquals("PROPFIND", request.method)
            assertEquals("0", request.headers["Depth"])
            for (property in listOf("calendar-home-set", "displayname", "schedule-default-calendar-URL", "calendar-user-address-set")) {
                assertTrue(request.bodyText.contains(property), property)
            }
        }
    }

    @Test
    fun `missing optional principal properties are null and empty`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("principal-minimal.xml")
            val info = davClient(server).principal("/remote.php/dav/principals/users/alice/").okValue()
            assertEquals(PrincipalInfo("/remote.php/dav/calendars/alice/", null, null, emptyList()), info)
        }
    }

    @Test
    fun `a principal without a calendar home is a missing field`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/p/</d:href><d:propstat><d:prop><d:displayname>x</d:displayname></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>""",
            )
            assertEquals(failed(ProtocolIssue.MISSING_FIELD), davClient(server).principal("/p/"))
        }
    }

    @Test
    fun `the calendar list asks at depth 1 for the planned properties`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-home.xml")
            davClient(server).calendars(home)

            val request = server.takeRequest()
            assertEquals("PROPFIND", request.method)
            assertEquals("1", request.headers["Depth"])
            assertEquals(home, request.url.encodedPath)
            for (property in listOf(
                "resourcetype", "displayname", "getctag", "sync-token", "supported-calendar-component-set", "calendar-color",
                "calendar-order", "current-user-privilege-set", "owner-principal", "owner-displayname", "read-only", "deleted-at",
            )) {
                assertTrue(request.bodyText.contains(property), property)
            }
        }
    }

    @Test
    fun `calendars are told from inbox outbox trash subscriptions and deleted calendars (7_3 step 4)`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-home.xml")
            val listing = davClient(server).calendars(home).okValue()

            assertEquals(
                listOf(
                    "/remote.php/dav/calendars/alice/personal/",
                    "/remote.php/dav/calendars/alice/work_shared_by_bob/",
                    "/remote.php/dav/calendars/alice/team_shared_by_carol/",
                    "/remote.php/dav/calendars/alice/contact_birthdays/",
                    "/remote.php/dav/calendars/alice/app-generated--deck--board-1/",
                ),
                listing.calendars.map { it.href },
            )
            assertTrue(listing.homeIncluded)
            assertFalse(listing.hasServerError)
            assertTrue(listing.isPlausible)
        }
    }

    @Test
    fun `an own calendar has all rights, colour, order, ctag and sync token`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-home.xml")
            val personal = davClient(server).calendars(home).okValue().calendars.first()

            assertEquals("Personal", personal.displayName)
            assertEquals(TestXml.SYNC_PREFIX + "42", personal.ctag)
            assertEquals("42", personal.syncToken)
            assertTrue(personal.supportsSyncCollection)
            assertEquals(setOf("VEVENT", "VTODO"), personal.components)
            assertEquals(0x0082C9, personal.colorRgb)
            assertEquals(0, personal.order)
            assertEquals(RemoteRights.ALL, personal.rights)
            assertEquals("/remote.php/dav/principals/users/alice/", personal.ownerPrincipal)
            assertNull(personal.readOnlyFlag)
        }
    }

    @Test
    fun `a calendar shared read only has no rights, the alpha of the colour is dropped, the owner is another principal`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-home.xml")
            val work = davClient(server).calendars(home).okValue().calendars[1]

            assertEquals("Work (Bob Example)", work.displayName)
            assertEquals(RemoteRights.NONE, work.rights)
            assertEquals(0x795548, work.colorRgb)
            assertEquals(3, work.order)
            assertEquals("/remote.php/dav/principals/users/bob/", work.ownerPrincipal)
            assertEquals("Bob Example", work.ownerDisplayName)
            assertEquals(true, work.readOnlyFlag)
            assertEquals(setOf("VEVENT"), work.components)
        }
    }

    @Test
    fun `a calendar shared with write gets all rights from the write privilege`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-home.xml")
            val team = davClient(server).calendars(home).okValue().calendars[2]
            assertEquals(RemoteRights.ALL, team.rights)
            assertEquals(false, team.readOnlyFlag)
            assertNull(team.colorRgb)
            assertNull(team.order)
        }
    }

    @Test
    fun `the birthday calendar is read only and unreadable colour and order are null`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-home.xml")
            val birthdays = davClient(server).calendars(home).okValue().calendars[3]
            assertEquals(RemoteRights.NONE, birthdays.rights)
            assertNull(birthdays.colorRgb)
            assertNull(birthdays.order)
        }
    }

    @Test
    fun `an app calendar without sync token has none and no ctag`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-home.xml")
            val deck = davClient(server).calendars(home).okValue().calendars[4]
            assertNull(deck.syncToken)
            assertNull(deck.ctag)
            assertFalse(deck.supportsSyncCollection)
            assertEquals(setOf("VTODO"), deck.components)
            assertEquals(RemoteRights.NONE, deck.rights)
        }
    }

    @Test
    fun `a 5xx propstat makes the list implausible (7_3 step 6)`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-home-server-error.xml")
            val listing = davClient(server).calendars(home).okValue()
            assertTrue(listing.hasServerError)
            assertTrue(listing.homeIncluded)
            assertFalse(listing.isPlausible)
        }
    }

    @Test
    fun `an answer without the home itself is implausible`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-no-home.xml")
            val listing = davClient(server).calendars(home).okValue()
            assertFalse(listing.homeIncluded)
            assertFalse(listing.isPlausible)
            assertEquals(1, listing.calendars.size)
        }
    }

    @Test
    fun `an empty home is plausible and has no calendars (the caller decides what that means)`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-empty-home.xml")
            val listing = davClient(server).calendars(home).okValue()
            assertTrue(listing.isPlausible)
            assertTrue(listing.calendars.isEmpty())
        }
    }

    @Test
    fun `the home is found whether or not its href has a trailing slash or other encoding`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-empty-home.xml")
            assertTrue(davClient(server).calendars("/remote.php/dav/calendars/alice").okValue().homeIncluded)
            server.enqueueMultistatus(TestXml.load("calendars-empty-home.xml").replace("/calendars/alice/", "/calendars/%61lice/"))
            assertTrue(davClient(server).calendars(home).okValue().homeIncluded)
        }
    }

    @Test
    fun `unreadable answers are protocol failures without content`() = runBlocking {
        val cases = listOf(
            207 to "<html><body>$SECRET</body></html>",
            207 to "not xml at all $SECRET",
            207 to """<d:multistatus xmlns:d="DAV:"><d:response>""",
            207 to "",
            200 to EMPTY_MULTISTATUS,
            204 to "",
        )
        for ((code, body) in cases) {
            TestServer().use { server ->
                server.enqueue(code, body)
                val result = davClient(server).calendars(home)
                assertEquals(failed(ProtocolIssue.UNREADABLE), result, "status $code body $body")
                assertFalse(result.toString().contains(SECRET))
            }
        }
    }

    @Test
    fun `error statuses of a PROPFIND map to the failure classes`() = runBlocking {
        val cases = mapOf(
            401 to RemoteFailure.AuthInvalid,
            403 to RemoteFailure.Forbidden,
            404 to RemoteFailure.NotFound,
            429 to RemoteFailure.Throttled(null),
            500 to RemoteFailure.ServerError(500),
            503 to RemoteFailure.ServerError(503),
            507 to RemoteFailure.InsufficientStorage,
            400 to RemoteFailure.Rejected(400),
        )
        for ((code, failure) in cases) {
            TestServer().use { server ->
                server.enqueue(code, "<html>$SECRET</html>")
                val result = davClient(server).calendars(home)
                assertEquals(DavResult.Failed(failure), result, "status $code")
                assertFalse(result.toString().contains(SECRET))
            }
        }
    }

    @Test
    fun `calendar rights come from the privilege set (read only share)`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("rights-read-only.xml")
            assertEquals(RemoteRights.NONE, davClient(server).calendarRights(home + "work_shared_by_bob/").okValue())
            val request = server.takeRequest()
            assertEquals("PROPFIND", request.method)
            assertEquals("0", request.headers["Depth"])
            assertEquals(home + "work_shared_by_bob/", request.url.encodedPath)
            assertTrue(request.bodyText.contains("current-user-privilege-set"))
        }
    }

    @Test
    fun `bind alone allows creating only, and the read-only flag is the second source`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("rights-binding-only.xml")
            assertEquals(RemoteRights(canCreate = true, canModify = false, canDelete = false), davClient(server).calendarRights(home + "dropbox/").okValue())
            server.enqueueXml("rights-flag-only.xml")
            assertEquals(RemoteRights.ALL, davClient(server).calendarRights(home + "x/").okValue())
        }
    }

    @Test
    fun `rights of a calendar that is gone are not found`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/x/</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response></d:multistatus>""",
            )
            assertEquals(DavResult.Failed(RemoteFailure.NotFound), davClient(server).calendarRights("/x/"))
            server.enqueue(404, "")
            assertEquals(DavResult.Failed(RemoteFailure.NotFound), davClient(server).calendarRights("/x/"))
        }
    }

    @Test
    fun `an injected parser factory is the one that is used`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-empty-home.xml")
            val created = AtomicInteger()
            val counting = XmlParserFactory {
                created.incrementAndGet()
                KXmlParser()
            }
            davClient(server, parsers = counting).calendars(home).okValue()
            assertEquals(1, created.get())
        }
    }

    @Test
    fun `a parser that throws is a protocol failure, not a crash`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-empty-home.xml")
            val broken = XmlParserFactory { throw IllegalStateException("no parser") }
            // Whatever the platform parser throws, no detail leaves the module.
            assertEquals(failed(ProtocolIssue.UNREADABLE), davClient(server, parsers = broken).calendars(home))
        }
    }

    @Test
    fun `an https base is required`() {
        assertFailsWith<IllegalArgumentException> {
            testFactory().davClient("not-an-address", RemoteCredentials("alice", "pw"), kxmlParsers)
        }
    }

    @Test
    fun `no answer carries secrets in its text output`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("calendars-home.xml")
            val result = davClient(server).calendars(home)
            assertFalse(result.toString().contains(SECRET))
        }
    }

    // ---- review round: plausibility, principals, hrefs, toString ----

    private fun homeWith(vararg children: String) =
        """<d:multistatus xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav" xmlns:oc="${de.lulurobb.nckalender.remote.xml.DavNs.OC}">
<d:response><d:href>$home</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
${children.joinToString("\n")}
</d:multistatus>"""

    private fun calendarEntry(name: String, extra: String = "") =
        """<d:response><d:href>$home$name</d:href><d:propstat><d:prop><d:resourcetype><d:collection/><cal:calendar/></d:resourcetype><d:displayname>Secret name $SECRET</d:displayname>$extra</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"""

    @Test
    fun `a child without a readable resourcetype makes the list implausible`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                homeWith(
                    calendarEntry("personal/"),
                    """<d:response><d:href>${home}mystery/</d:href><d:propstat><d:prop><d:displayname>x</d:displayname></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>""",
                ),
            )
            val listing = davClient(server).calendars(home).okValue()
            assertEquals(1, listing.calendars.size)
            assertTrue(listing.hasUnreadableEntry)
            assertFalse(listing.isPlausible)
        }
    }

    @Test
    fun `a child with a 4xx status is unreadable, a child that is gone (404) is ignored`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                homeWith(
                    calendarEntry("personal/"),
                    """<d:response><d:href>${home}denied/</d:href><d:status>HTTP/1.1 403 Forbidden</d:status></d:response>""",
                ),
            )
            assertFalse(davClient(server).calendars(home).okValue().isPlausible)
            server.enqueueMultistatus(
                homeWith(
                    calendarEntry("personal/"),
                    """<d:response><d:href>${home}gone/</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response>""",
                ),
            )
            val listing = davClient(server).calendars(home).okValue()
            assertTrue(listing.isPlausible)
            assertEquals(1, listing.calendars.size)
        }
    }

    @Test
    fun `calendar hrefs are collection hrefs with a trailing slash`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                homeWith(
                    """<d:response><d:href>${home}personal</d:href><d:propstat><d:prop><d:resourcetype><d:collection/><cal:calendar/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>""",
                ),
            )
            assertEquals(listOf(home + "personal/"), davClient(server).calendars(home).okValue().calendars.map { it.href })
        }
    }

    @Test
    fun `the owner principal is compared in whatever form the server wrote it`() = runBlocking {
        TestServer().use { server ->
            val owner = { href: String -> "<oc:owner-principal>$href</oc:owner-principal>" }
            server.enqueueMultistatus(
                homeWith(
                    calendarEntry("a/", owner("principals/users/alice")),
                    calendarEntry("b/", owner("/remote.php/dav/principals/users/alice/")),
                    calendarEntry("c/", "<oc:owner-principal><d:href>/nextcloud/remote.php/dav/principals/users/alice</d:href></oc:owner-principal>"),
                    calendarEntry("d/", owner("principals/users/bob")),
                    calendarEntry("e/"),
                ),
            )
            val own = "/remote.php/dav/principals/users/alice/"
            val calendars = davClient(server).calendars(home).okValue().calendars
            assertEquals(listOf(true, true, true, false, false), calendars.map { it.isOwnedBy(own) })
            assertNull(calendars[4].ownerPrincipal)
        }
    }

    @Test
    fun `without a privilege set and without a read-only flag a calendar is read only`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                homeWith(
                    calendarEntry("nothing/"),
                    calendarEntry("flag-false/", "<oc:read-only>0</oc:read-only>"),
                    calendarEntry("flag-true/", "<oc:read-only>1</oc:read-only>"),
                    calendarEntry("empty-set/", "<d:current-user-privilege-set/>"),
                ),
            )
            val rights = davClient(server).calendars(home).okValue().calendars.map { it.rights }
            assertEquals(listOf(RemoteRights.NONE, RemoteRights.ALL, RemoteRights.NONE, RemoteRights.NONE), rights)
        }
    }

    @Test
    fun `an href with a dot segment fails the call, in the request and in the answer`() = runBlocking {
        TestServer().use { server ->
            assertEquals(failed(ProtocolIssue.INVALID_HREF), davClient(server).calendars("/remote.php/dav/../calendars/alice/"))
            assertEquals(failed(ProtocolIssue.INVALID_HREF), davClient(server).principal("/a/%2E%2E/b"))
            assertEquals(0, server.requestCount)
            server.enqueueMultistatus(
                homeWith(
                    """<d:response><d:href>${home}%2e%2e/bob/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/><cal:calendar/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>""",
                ),
            )
            assertEquals(failed(ProtocolIssue.INVALID_HREF), davClient(server).calendars(home))
        }
    }

    @Test
    fun `an answer cut off before the root end tag is a failure, not a short list`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(homeWith(calendarEntry("personal/")).removeSuffix("</d:multistatus>"))
            assertEquals(failed(ProtocolIssue.UNREADABLE), davClient(server).calendars(home))
        }
    }

    @Test
    fun `text output of discovery results holds no names, addresses or hrefs`() = runBlocking {
        TestServer().use { server ->
            server.enqueueXml("principal-info.xml")
            val info = davClient(server).principal("/remote.php/dav/principals/users/alice/").okValue()
            assertFalse(info.toString().contains("alice"))
            assertFalse(info.toString().contains("Example"))

            server.enqueueMultistatus(homeWith(calendarEntry("personal/", "<oc:owner-principal>principals/users/alice</oc:owner-principal>")))
            val listing = davClient(server).calendars(home).okValue()
            for (text in listOf(listing.toString(), listing.calendars.single().toString())) {
                assertFalse(text.contains(SECRET), text)
                assertFalse(text.contains("personal"), text)
                assertFalse(text.contains("alice"), text)
            }
            assertEquals("HrefEtag", HrefEtag("/a/secret.ics", "\"x\"").toString())
            assertFalse(SyncDelta(listOf(HrefEtag("/a/secret.ics", "\"x\"")), listOf("/a/gone.ics"), "token-$SECRET").toString().contains("secret"))
            assertFalse(SyncDelta(emptyList(), emptyList(), "token-$SECRET").toString().contains(SECRET))
        }
    }
}
