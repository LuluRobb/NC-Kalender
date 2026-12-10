package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.bodyText
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.testFactory
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The contact search of the attendee search (TN-01): address book discovery and `addressbook-query` against answers in the form sabre
 * sends them. The request assertions are the reference for the check against a real server.
 */
class ContactSearchTest {

    private fun client(server: TestServer): ContactSearch =
        testFactory(userAgent = TEST_USER_AGENT).contactSearch(server.base(), RemoteCredentials("alice", SECRET), kxmlParsers)

    private val principal = "/remote.php/dav/principals/users/alice/"

    private val home = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:card="urn:ietf:params:xml:ns:carddav">
 <d:response><d:href>$principal</d:href><d:propstat><d:prop>
  <card:addressbook-home-set><d:href>/remote.php/dav/addressbooks/users/alice/</d:href></card:addressbook-home-set>
 </d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
</d:multistatus>"""

    private val books = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:card="urn:ietf:params:xml:ns:carddav">
 <d:response><d:href>/remote.php/dav/addressbooks/users/alice/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
 <d:response><d:href>/remote.php/dav/addressbooks/users/alice/contacts/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/><card:addressbook/></d:resourcetype><d:displayname>Kontakte</d:displayname></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
 <d:response><d:href>/remote.php/dav/addressbooks/users/alice/z-app-generated--contactsinteraction--recent/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/><card:addressbook/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
 <d:response><d:href>/remote.php/dav/addressbooks/users/alice/other/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
</d:multistatus>"""

    private fun card(fn: String?, vararg mails: String): String =
        (listOf("BEGIN:VCARD", "VERSION:3.0") + listOfNotNull(fn?.let { "FN:$it" }) + mails.toList() + "END:VCARD").joinToString("\r\n")

    private fun cards(vararg cards: String): String {
        val entries = cards.mapIndexed { i, text ->
            "<d:response><d:href>/remote.php/dav/addressbooks/users/alice/contacts/$i.vcf</d:href><d:propstat><d:prop><d:getetag>\"$i\"</d:getetag>" +
                "<card:address-data>${text.replace("&", "&amp;").replace("<", "&lt;")}</card:address-data></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
        }
        return """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:" xmlns:card="urn:ietf:params:xml:ns:carddav">${entries.joinToString("")}</d:multistatus>"""
    }

    @Test
    fun `TN-01 address books come from the home set and the listing, only collections that are address books`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(home)
            server.enqueueMultistatus(books)

            val result = client(server).addressBooks(principal)

            assertEquals(
                DavResult.Ok(listOf("/remote.php/dav/addressbooks/users/alice/contacts/", "/remote.php/dav/addressbooks/users/alice/z-app-generated--contactsinteraction--recent/")),
                result,
            )
            val first = server.takeRequest()
            assertEquals("PROPFIND", first.method)
            assertEquals(principal, first.url.encodedPath)
            assertEquals("0", first.headers["Depth"])
            assertTrue("addressbook-home-set" in first.bodyText)
            val second = server.takeRequest()
            assertEquals("/remote.php/dav/addressbooks/users/alice/", second.url.encodedPath)
            assertEquals("1", second.headers["Depth"])
        }
    }

    @Test
    fun `TN-01 a principal without an address book home has no address books`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(home.replace(Regex("<card:addressbook-home-set>.*</card:addressbook-home-set>"), ""))
            assertEquals(DavResult.Ok(emptyList()), client(server).addressBooks(principal))
        }
    }

    @Test
    fun `TN-01 the query matches FN and EMAIL, escapes the text and reads one entry per mail address`() = runBlocking {
        TestServer().use { server ->
            server.enqueueMultistatus(
                cards(
                    card("Lea Beispiel", "EMAIL;TYPE=WORK:lea@example.org", "item1.EMAIL;TYPE=HOME:lea.privat@example.org"),
                    card("Ohne Mail"),
                    card(null, "EMAIL:nur@example.org"),
                    card("Müller\\, Jo", "EMAIL:jo@example.org", "EMAIL:JO@example.org"),
                    card("Gefaltet", "EMAIL:lang.adresse@exa\r\n mple.org"),
                ),
            )

            val result = client(server).searchContacts("/remote.php/dav/addressbooks/users/alice/contacts/", "Le<a & \"x\"", limit = 7)

            assertEquals(
                DavResult.Ok(
                    listOf(
                        DirectoryEntry("lea@example.org", "Lea Beispiel"), DirectoryEntry("lea.privat@example.org", "Lea Beispiel"),
                        DirectoryEntry("nur@example.org", null), DirectoryEntry("jo@example.org", "Müller, Jo"),
                        DirectoryEntry("lang.adresse@example.org", "Gefaltet"),
                    ),
                ),
                result,
            )
            val request = server.takeRequest()
            assertEquals("REPORT", request.method)
            assertEquals("1", request.headers["Depth"])
            val body = request.bodyText
            assertTrue("<card:addressbook-query" in body)
            assertTrue("""<card:filter test="anyof">""" in body)
            assertTrue("""<card:prop-filter name="FN">""" in body && """<card:prop-filter name="EMAIL">""" in body)
            assertTrue("""match-type="contains">Le&lt;a &amp; &quot;x&quot;</card:text-match>""" in body)
            assertTrue("<card:nresults>7</card:nresults>" in body)
        }
    }

    @Test
    fun `TN-01 vCard values - a colon in a quoted parameter and an escaped backslash before n`() {
        val card = listOf(
            "BEGIN:VCARD", "VERSION:4.0", "FN:Back\\\\nslash", "EMAIL;PID=\"1:x\";TYPE=work:lea@example.org", "END:VCARD",
        ).joinToString("\r\n")
        assertEquals(listOf(DirectoryEntry("lea@example.org", "Back\\nslash")), VCardFields.entries(card))
    }

    @Test
    fun `TN-01 failures are classified, nothing is asked for a blank query or a dot segment`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(403)
            server.enqueue(200, "kein xml")
            val search = client(server)
            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), search.searchContacts("/ab/", "lea"))
            assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE)), search.searchContacts("/ab/", "lea"))
            assertEquals(DavResult.Ok(emptyList()), search.searchContacts("/ab/", "  "))
            assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_HREF)), search.addressBooks("/remote.php/../x/"))
            assertEquals(2, server.requestCount)
        }
    }
}
