package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.bodyText
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Sharing (FR-01, FR-02) and subscriptions (FR-04, FR-05) against answers shaped like sabre/Nextcloud ones
 * (`Invite::xmlSerialize`, `principal-property-search`, `Subscription` and `CachedSubscription` nodes). The request
 * assertions are the reference for the server check (servercheck b11 to b14).
 */
class DavSharingTest {

    private val home = "/remote.php/dav/calendars/alice/"
    private val sub = "/remote.php/dav/calendars/alice/ferien/"
    private val badPath = "/remote.php/dav/calendars/alice/personal/x.ics"

    private fun ms(body: String) = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav" xmlns:cs="http://calendarserver.org/ns/" xmlns:oc="http://owncloud.org/ns" xmlns:s="http://sabredav.org/ns" xmlns:x1="http://apple.com/ns/ical/">$body</d:multistatus>"""

    private fun ok(href: String, props: String) =
        "<d:response><d:href>$href</d:href><d:propstat><d:prop>$props</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"

    // ---- FR-04: listing and cached subscription ----

    @Test
    fun `FR-04 the home listing reports subscriptions apart from calendars and goes without the caching header`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                ms(
                    ok(home, "<d:resourcetype><d:collection/></d:resourcetype>") +
                        ok("${home}personal/", "<d:resourcetype><d:collection/><cal:calendar/></d:resourcetype><d:displayname>Persönlich</d:displayname><s:sync-token>5</s:sync-token>") +
                        ok(sub, "<d:resourcetype><d:collection/><cs:subscribed/></d:resourcetype><d:displayname>Schulferien</d:displayname>" +
                            "<cs:source><d:href>https://ics.example.org/ferien.ics</d:href></cs:source><x1:calendar-color>#44AA66FF</x1:calendar-color>" +
                            "<x1:refreshrate>P1D</x1:refreshrate><x1:calendar-order>3</x1:calendar-order>"),
                ),
            )

            val listing = (davClient(server).calendars(home) as DavResult.Ok).value

            assertEquals(listOf("${home}personal/"), listing.calendars.map { it.href })
            assertEquals(listOf(RemoteSubscription(sub, "Schulferien", "https://ics.example.org/ferien.ics", 0x44AA66, 3, "P1D")), listing.subscriptions)
            assertTrue(listing.isPlausible)
            val request = server.takeRequest()
            assertNull(request.headers[DavClient.WEBCAL_CACHING_HEADER])
            assertTrue("<cs:source/>" in request.bodyText && "<ic:refreshrate/>" in request.bodyText)
            assertEquals("RemoteSubscription(source=true)", listing.subscriptions.single().toString())
        }
    }

    @Test
    fun `FR-04 a cached subscription is read with the caching header and comes back as a read-only calendar`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                ms(
                    ok(sub, "<d:resourcetype><d:collection/><cal:calendar/></d:resourcetype><d:displayname>Schulferien</d:displayname>" +
                        "<cs:getctag>http://sabre.io/ns/sync/7</cs:getctag><s:sync-token>7</s:sync-token>" +
                        "<cal:supported-calendar-component-set><cal:comp name=\"VEVENT\"/><cal:comp name=\"VTODO\"/></cal:supported-calendar-component-set>" +
                        "<d:current-user-privilege-set><d:privilege><d:read/></d:privilege><d:privilege><d:write-properties/></d:privilege></d:current-user-privilege-set>"),
                ),
            )

            val calendar = (davClient(server).subscriptionCalendar(sub) as DavResult.Ok).value!!

            assertEquals(sub, calendar.href)
            assertEquals("7", calendar.syncToken)
            assertEquals(RemoteRights.NONE, calendar.rights)
            val request = server.takeRequest()
            assertEquals("PROPFIND", request.method)
            assertEquals(sub, request.url.encodedPath)
            assertEquals("0", request.headers["Depth"])
            assertEquals("On", request.headers[DavClient.WEBCAL_CACHING_HEADER])
        }
    }

    @Test
    fun `FR-04 a plain subscription answer (header without effect) is null and 404 is NotFound`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(ms(ok(sub, "<d:resourcetype><d:collection/><cs:subscribed/></d:resourcetype>")))
            server.enqueue(404)
            val dav = davClient(server)

            assertEquals(DavResult.Ok(null), dav.subscriptionCalendar(sub))
            assertEquals(DavResult.Failed(RemoteFailure.NotFound), dav.subscriptionCalendar(sub))
            assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_REQUEST)), dav.subscriptionCalendar(home))
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun `FR-04 sync-collection, calendar-query and GET carry the caching header so a subscription delivers its events`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(EMPTY_MULTISTATUS.replace("</d:multistatus>", "<d:sync-token>http://sabre.io/ns/sync/7</d:sync-token></d:multistatus>"))
            server.enqueueMultistatus(EMPTY_MULTISTATUS)
            server.enqueue(404)
            val dav = davClient(server)

            dav.syncCollection(sub, null)
            dav.objectEtags(sub)
            dav.get("${sub}a.ics")

            repeat(3) { assertEquals("On", server.takeRequest().headers[DavClient.WEBCAL_CACHING_HEADER]) }
        }
    }

    @Test
    fun `FR-04 the ETag listing, multiget and its single GET fallback of a subscription all carry the caching header`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(ms(ok("${sub}a.ics", "<d:getetag>\"e1\"</d:getetag>")))
            server.enqueueMultistatus(EMPTY_MULTISTATUS)
            server.enqueue(404)
            val dav = davClient(server)

            val listed = (dav.objectEtags(sub) as DavResult.Ok).value
            dav.multiget(sub, listOf("${sub}a.ics"))

            assertEquals(listOf(HrefEtag("${sub}a.ics", "\"e1\"")), listed)
            val listing = server.takeRequest()
            assertEquals("REPORT", listing.method)
            assertEquals("1", listing.headers["Depth"])
            assertEquals("On", listing.headers[DavClient.WEBCAL_CACHING_HEADER])
            val multiget = server.takeRequest()
            assertEquals("REPORT", multiget.method)
            assertEquals("On", multiget.headers[DavClient.WEBCAL_CACHING_HEADER])
            val single = server.takeRequest()
            assertEquals("GET", single.method)
            assertEquals("On", single.headers[DavClient.WEBCAL_CACHING_HEADER])
            assertEquals(3, server.requestCount)
        }
    }

    // ---- FR-05: create subscription ----

    @Test
    fun `FR-05 MKCOL creates the subscription with resourcetype, name, colour, enabled flag and source`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(201)

            val result = davClient(server).createSubscription(sub, "Ferien & Feiertage", 0x44AA66, "https://ics.example.org/f.ics?a=1&b=2")

            assertEquals(DavResult.Ok(MkcalendarOutcome.Created), result)
            val request = server.takeRequest()
            assertEquals("MKCOL", request.method)
            assertEquals(sub, request.url.encodedPath)
            val body = request.bodyText
            assertTrue("<d:resourcetype><d:collection/><cs:subscribed/></d:resourcetype>" in body)
            assertTrue("<d:displayname>Ferien &amp; Feiertage</d:displayname>" in body)
            assertTrue("<ic:calendar-color>#44AA66FF</ic:calendar-color>" in body)
            assertTrue("<oc:calendar-enabled>1</oc:calendar-enabled>" in body)
            assertTrue("<cs:source><d:href>https://ics.example.org/f.ics?a=1&amp;b=2</d:href></cs:source>" in body)
            assertTrue("xmlns:cs=\"http://calendarserver.org/ns/\"" in body)
            assertTrue("<cs:subscribed-strip-alarms>1</cs:subscribed-strip-alarms>" in body, "ER-12: the server strips alarms")
        }
    }

    @Test
    fun `FR-05 MKCOL answers - 405 is NameTaken, 403 Forbidden, 429 Throttled, bad input is refused without a request`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(405)
            server.enqueue(403)
            server.enqueue(429)
            val dav = davClient(server)

            assertEquals(DavResult.Ok(MkcalendarOutcome.NameTaken), dav.createSubscription(sub, "A", 1, "https://ics.example.org/a.ics"))
            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), dav.createSubscription(sub, "A", 1, "https://ics.example.org/a.ics"))
            assertTrue((dav.createSubscription(sub, "A", 1, "https://ics.example.org/a.ics") as DavResult.Failed).failure is RemoteFailure.Throttled)
            val invalid = DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_REQUEST))
            assertEquals(invalid, dav.createSubscription(sub, "A", 1, " "))
            assertEquals(invalid, dav.createSubscription(sub, "A", 1, "https://ics.example.org/\na"))
            assertEquals(invalid, dav.createSubscription(badPath, "A", 1, "https://ics.example.org/a.ics"))
            assertEquals(3, server.requestCount)
        }
    }

    // ---- FR-02: oc:invite ----

    private val calendar = "/remote.php/dav/calendars/alice/personal/"

    @Test
    fun `FR-02 oc invite lists users and groups with their access`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                ms(
                    ok(
                        calendar,
                        "<oc:invite>" +
                            "<oc:user><d:href>principal:principals/users/bob</d:href><oc:common-name>Ben Beispiel</oc:common-name><oc:invite-accepted/><oc:access><oc:read-write/></oc:access></oc:user>" +
                            "<oc:user><d:href>principal:principals/groups/Familie%20M</d:href><oc:invite-accepted/><oc:access><oc:read/></oc:access></oc:user>" +
                            "<oc:user><oc:common-name>ohne Adresse</oc:common-name></oc:user>" +
                            "</oc:invite>",
                    ),
                ),
            )

            val shares = (davClient(server).shares(calendar) as DavResult.Ok).value

            assertEquals(
                listOf(
                    RemoteShare("principal:principals/users/bob", "Ben Beispiel", readWrite = true),
                    RemoteShare("principal:principals/groups/Familie%20M", null, readWrite = false),
                ),
                shares,
            )
            assertEquals(listOf(PrincipalType.USER, PrincipalType.GROUP), shares.map { it.type })
            val request = server.takeRequest()
            assertEquals("PROPFIND", request.method)
            assertEquals("0", request.headers["Depth"])
            assertTrue("<oc:invite/>" in request.bodyText)
        }
    }

    @Test
    fun `FR-02 an empty or missing invite is an empty list, 404 NotFound`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(ms(ok(calendar, "<oc:invite/>")))
            server.enqueueMultistatus(ms("<d:response><d:href>$calendar</d:href><d:propstat><d:prop><oc:invite/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response>"))
            server.enqueue(404)
            val dav = davClient(server)

            assertEquals(DavResult.Ok(emptyList()), dav.shares(calendar))
            assertEquals(DavResult.Ok(emptyList()), dav.shares(calendar))
            assertEquals(DavResult.Failed(RemoteFailure.NotFound), dav.shares(calendar))
        }
    }

    // ---- FR-01, FR-02: sharing POST ----

    @Test
    fun `FR-01 FR-02 the sharing POST sets read-write, read-only and removes with the principal unchanged`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, "", "X-Sabre-Status" to "everything-went-well")

            val result = davClient(server).updateShares(
                calendar,
                set = listOf(ShareSet("principal:principals/users/bob", true), ShareSet("principal:principals/groups/Familie%20M", false)),
                remove = listOf("principal:principals/users/carl"),
            )

            assertEquals(DavResult.Ok(Unit), result)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals(calendar, request.url.encodedPath)
            assertTrue(request.headers["Content-Type"]!!.lowercase().startsWith("application/xml"))
            val body = request.bodyText
            assertTrue("<oc:share " in body && "xmlns:oc=\"http://owncloud.org/ns\"" in body)
            assertTrue("<oc:set><d:href>principal:principals/users/bob</d:href><oc:read-write/></oc:set>" in body)
            assertTrue("<oc:set><d:href>principal:principals/groups/Familie%20M</d:href></oc:set>" in body)
            assertTrue("<oc:remove><d:href>principal:principals/users/carl</d:href></oc:remove>" in body)
        }
    }

    @Test
    fun `FR-01 the sharing POST - 403 Forbidden, and invalid requests are refused without a request`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(403)
            val dav = davClient(server)
            val bob = "principal:principals/users/bob"

            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), dav.updateShares(calendar, listOf(ShareSet(bob, false)), emptyList()))
            val invalid = DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_REQUEST))
            assertEquals(invalid, dav.updateShares(calendar, emptyList(), emptyList()))
            assertEquals(invalid, dav.updateShares(calendar, List(11) { ShareSet("$bob$it", false) }, emptyList()))
            assertEquals(invalid, dav.updateShares(calendar, emptyList(), listOf("mailto:bob@example.org")))
            assertEquals(invalid, dav.updateShares(badPath, emptyList(), listOf(bob)))
            assertEquals(1, server.requestCount)
        }
    }

    // ---- FR-01: principal search ----

    @Test
    fun `FR-01 principal-property-search finds users and groups by name or e-mail, other principals are left out`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                ms(
                    ok("/remote.php/dav/principals/users/bob/", "<d:displayname>Ben Beispiel</d:displayname><cal:calendar-user-type>INDIVIDUAL</cal:calendar-user-type><s:email-address>ben@example.org</s:email-address>") +
                        ok("/remote.php/dav/principals/groups/Familie%20M/", "<d:displayname>Familie M</d:displayname><cal:calendar-user-type>GROUP</cal:calendar-user-type>") +
                        ok("/remote.php/dav/principals/calendar-rooms/r1/", "<d:displayname>Besprechungsraum</d:displayname><cal:calendar-user-type>ROOM</cal:calendar-user-type>") +
                        ok("/remote.php/dav/principals/users/bob/", "<d:displayname>Ben doppelt</d:displayname>") +
                        "<d:response><d:href>/remote.php/dav/principals/users/x/</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response>",
                ),
            )

            val hits = (davClient(server).searchPrincipals(" Be<n ") as DavResult.Ok).value

            assertEquals(
                listOf(
                    PrincipalMatch("principal:principals/users/bob", "Ben Beispiel", PrincipalType.USER, "ben@example.org"),
                    PrincipalMatch("principal:principals/groups/Familie%20M", "Familie M", PrincipalType.GROUP, null),
                ),
                hits,
            )
            val request = server.takeRequest()
            assertEquals("REPORT", request.method)
            assertEquals("/remote.php/dav/", request.url.encodedPath)
            assertEquals("0", request.headers["Depth"])
            val body = request.bodyText
            assertTrue("<d:principal-property-search " in body && "test=\"anyof\"" in body)
            assertTrue("<d:prop><d:displayname/></d:prop><d:match>Be&lt;n</d:match>" in body)
            assertTrue("<d:prop><sb:email-address/></d:prop><d:match>Be&lt;n</d:match>" in body)
            assertTrue("<d:apply-to-principal-collection-set/>" in body)
            assertEquals("PrincipalMatch(type=USER)", hits.first().toString())
        }
    }

    @Test
    fun `FR-01 principal search with a sub path keeps the share principal relative, blank terms are refused`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(ms(ok("/cloud/remote.php/dav/principals/users/bob/", "<d:displayname>Ben</d:displayname>")))
            server.enqueue(501)
            val dav = davClient(server, subPath = "/cloud")

            assertEquals(listOf("principal:principals/users/bob"), (dav.searchPrincipals("Ben") as DavResult.Ok).value.map { it.principal })
            assertEquals("/cloud/remote.php/dav/", server.takeRequest().url.encodedPath)
            assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNSUPPORTED_REPORT)), dav.searchPrincipals("Ben"))
            assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_REQUEST)), dav.searchPrincipals("  "))
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun `share principal helpers`() {
        assertEquals("principal:principals/users/bob", SharePrincipal.ofHref("/remote.php/dav/principals/users/bob/"))
        assertNull(SharePrincipal.ofHref("/remote.php/dav/principals/users/"))
        assertNull(SharePrincipal.ofHref("/remote.php/dav/principals/users/bob/calendar-proxy-read/"))
        assertNull(SharePrincipal.typeOf("principal:principals/circles/abc"))
        assertEquals("Familie%20M", SharePrincipal.idOf("principal:principals/groups/Familie%20M"))
    }
}
