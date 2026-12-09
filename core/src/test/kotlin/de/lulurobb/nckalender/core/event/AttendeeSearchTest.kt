package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.sync.DavClientFactory
import de.lulurobb.nckalender.core.sync.FakeAuth
import de.lulurobb.nckalender.core.sync.FakeConnectivity
import de.lulurobb.nckalender.model.event.AttendeeSearchResult
import de.lulurobb.nckalender.model.event.AttendeeSource
import de.lulurobb.nckalender.remote.dav.ContactSearch
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.DirectoryEntry
import de.lulurobb.nckalender.remote.dav.PrincipalMatch
import de.lulurobb.nckalender.remote.dav.PrincipalType
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.test.runTest
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** TN-01: the attendee search over fakes of the principal search and the contact search (no server). */
class AttendeeSearchTest {

    private val unused: DavClient = Proxy.newProxyInstance(DavClient::class.java.classLoader, arrayOf(DavClient::class.java)) { _, _, _ ->
        error("not used by the attendee search")
    } as DavClient

    private inner class Principals(var answer: DavResult<List<PrincipalMatch>>) : DavClient by unused {
        val terms = mutableListOf<String>()
        override suspend fun searchPrincipals(term: String): DavResult<List<PrincipalMatch>> {
            terms += term
            return answer
        }
    }

    private class Contacts(
        var books: DavResult<List<String>> = DavResult.Ok(listOf("/remote.php/dav/addressbooks/users/me/contacts/")),
        var hits: DavResult<List<DirectoryEntry>> = DavResult.Ok(emptyList()),
    ) : ContactSearch {
        var bookCalls = 0
        val queries = mutableListOf<Pair<String, String>>()
        override suspend fun addressBooks(principalHref: String): DavResult<List<String>> {
            bookCalls++
            return books
        }

        override suspend fun searchContacts(addressBookHref: String, query: String, limit: Int): DavResult<List<DirectoryEntry>> {
            queries += addressBookHref to query
            return hits
        }
    }

    private fun user(mail: String?, name: String, type: PrincipalType = PrincipalType.USER) =
        PrincipalMatch("principal:principals/users/${name.lowercase()}", name, type, mail)

    private fun search(e: EventEnv, dav: DavClient, contacts: ContactSearch, online: Boolean = true, auth: FakeAuth = FakeAuth()) =
        AttendeeSearch(AccountRepository(e.store), auth, DavClientFactory { _, _, _ -> dav }, { _, _ -> contacts }, FakeConnectivity(online))

    @Test
    fun `TN-01 users and contacts are merged, groups, own address, doubles and invalid addresses are left out`() = runTest {
        withEvents { e ->
            val dav = Principals(
                DavResult.Ok(
                    listOf(
                        user("jan@example.org", "Jan"), user(null, "Ohne Mail"), user("team@example.org", "Team", PrincipalType.GROUP),
                        user("ME@example.org", "Ich"),
                    ),
                ),
            )
            val contacts = Contacts(
                hits = DavResult.Ok(
                    listOf(
                        DirectoryEntry("JAN@example.org", "Jan privat"), DirectoryEntry("lea@example.org", "Lea"), DirectoryEntry("kaputt", "X"),
                        DirectoryEntry("me@example.org", "Ich"), DirectoryEntry("lea@example.org", "Lea doppelt"),
                    ),
                ),
            )
            val result = search(e, dav, contacts).search(" an ")
            assertEquals(listOf("jan@example.org"), result.users.map { it.address })
            assertTrue(result.users.all { it.source == AttendeeSource.USER })
            assertEquals(listOf("lea@example.org" to "Lea"), result.contacts.map { it.address to it.name })
            assertEquals(listOf("an"), dav.terms)
            assertEquals(listOf("/remote.php/dav/addressbooks/users/me/contacts/" to "an"), contacts.queries)
        }
    }

    @Test
    fun `TN-01 fewer than two characters and offline give no request`() = runTest {
        withEvents { e ->
            val dav = Principals(DavResult.Ok(emptyList()))
            val contacts = Contacts()
            assertEquals(AttendeeSearchResult.EMPTY, search(e, dav, contacts).search(" a "))
            assertEquals(AttendeeSearchResult.OFFLINE, search(e, dav, contacts, online = false).search("anna"))
            assertEquals(AttendeeSearchResult.OFFLINE, search(e, dav, contacts, auth = FakeAuth().apply { credentials = null }).search("anna"))
            assertTrue(dav.terms.isEmpty())
            assertEquals(0, contacts.bookCalls)
        }
    }

    @Test
    fun `TN-01 the address books are looked up once, a failure drops them`() = runTest {
        withEvents { e ->
            val dav = Principals(DavResult.Ok(emptyList()))
            val contacts = Contacts()
            val attendees = search(e, dav, contacts)
            attendees.search("lea")
            attendees.search("leo")
            assertEquals(1, contacts.bookCalls)
            contacts.hits = DavResult.Failed(RemoteFailure.ServerError(500))
            attendees.search("lex")
            attendees.search("lex")
            assertEquals(2, contacts.bookCalls)
        }
    }

    @Test
    fun `TN-01 failures - unreachable counts as offline, others as failed, a partial answer is shown`() = runTest {
        withEvents { e ->
            val dav = Principals(DavResult.Failed(RemoteFailure.Unreachable))
            val contacts = Contacts(books = DavResult.Failed(RemoteFailure.Unreachable))
            assertEquals(AttendeeSearchResult.OFFLINE, search(e, dav, contacts).search("anna"))

            dav.answer = DavResult.Failed(RemoteFailure.Forbidden)
            assertEquals(AttendeeSearchResult(failed = true), search(e, dav, contacts).search("anna"))

            contacts.books = DavResult.Ok(listOf("/ab/"))
            contacts.hits = DavResult.Ok(listOf(DirectoryEntry("lea@example.org", null)))
            val partial = search(e, dav, contacts).search("lea")
            assertEquals(listOf("lea@example.org"), partial.contacts.map { it.address })
            assertEquals(false, partial.failed)
        }
    }
}
