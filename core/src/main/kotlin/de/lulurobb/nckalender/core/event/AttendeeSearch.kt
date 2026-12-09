package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.core.sync.ConnectivityMonitor
import de.lulurobb.nckalender.core.sync.DavClientFactory
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.AttendeeCandidate
import de.lulurobb.nckalender.model.event.AttendeeSearchResult
import de.lulurobb.nckalender.model.event.AttendeeSource
import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.dav.ContactSearch
import de.lulurobb.nckalender.remote.dav.PrincipalType
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Creates the contact search of one attendee search (TN-01). */
fun interface ContactSearchFactory {
    fun create(baseUrl: String, credentials: Credentials): ContactSearch
}

/** The production [ContactSearchFactory] over the `:remote` factory. */
class RemoteContactSearchFactory(
    private val factory: RemoteApiFactory,
    private val xmlParsers: XmlParserFactory,
) : ContactSearchFactory {
    override fun create(baseUrl: String, credentials: Credentials): ContactSearch =
        factory.contactSearch(baseUrl, RemoteCredentials(credentials.loginName, credentials.appPassword), xmlParsers, HttpTimeouts.INTERACTIVE)
}

/**
 * The attendee search of the event form (TN-01): Nextcloud users (`principal-property-search`, users with a mail address) and contacts of
 * the user's address books (CardDAV), merged; a contact whose address is a user's is shown as the user, the user's own addresses are left
 * out. Online only: offline, without an active account or without credentials the result is [AttendeeSearchResult.OFFLINE] (the form then
 * takes typed mail addresses only). A query shorter than [MIN_QUERY] characters finds nothing without a request. The UI debounces.
 *
 * Read only; it does not wait for a sync run (a search must answer while a sync runs, and it changes nothing). A 401 is not reported to
 * the account here: the next sync run finds it. The address book list is kept in memory per principal until a search fails.
 */
class AttendeeSearch(
    private val accounts: AccountRepository,
    private val auth: AuthRejectionHandler,
    private val davFactory: DavClientFactory,
    private val contactsFactory: ContactSearchFactory,
    private val connectivity: ConnectivityMonitor,
) {
    private val lock = Mutex()
    private var books: Pair<String, List<String>>? = null

    /** Searches users and contacts for [query]; see the class description. Never throws for a remote problem. */
    suspend fun search(query: String): AttendeeSearchResult {
        val text = query.trim()
        if (text.length < MIN_QUERY) return AttendeeSearchResult.EMPTY
        if (!connectivity.online.value) return AttendeeSearchResult.OFFLINE
        val account = accounts.account() ?: return AttendeeSearchResult.OFFLINE
        if (account.state != AccountState.ACTIVE) return AttendeeSearchResult.OFFLINE
        val credentials = try {
            auth.credentialsForRun()
        } catch (_: CredentialsUnavailableException) {
            null
        } ?: return AttendeeSearchResult.OFFLINE
        val (dav, contacts) = try {
            davFactory.create(account.serverUrl, credentials, interactive = true) to contactsFactory.create(account.serverUrl, credentials)
        } catch (_: IllegalArgumentException) {
            return AttendeeSearchResult.OFFLINE
        }
        val own = account.userAddresses.map { Attendee.keyOf(it) }.toSet()

        val failures = ArrayList<RemoteFailure>()
        val users = when (val found = dav.searchPrincipals(text)) {
            is DavResult.Ok -> found.value.filter { it.type == PrincipalType.USER }.mapNotNull { match ->
                match.email?.trim()?.takeIf { Attendee.isMailAddress(it) }?.let { AttendeeCandidate(it, match.displayName, AttendeeSource.USER) }
            }
            is DavResult.Failed -> emptyList<AttendeeCandidate>().also { failures += found.failure }
        }.filter { Attendee.keyOf(it.address) !in own }.distinctBy { Attendee.keyOf(it.address) }

        val userKeys = users.map { Attendee.keyOf(it.address) }.toSet()
        val cards = ArrayList<AttendeeCandidate>()
        when (val list = addressBooks(account.principalHref, contacts)) {
            is DavResult.Failed -> failures += list.failure
            is DavResult.Ok -> for (book in list.value) {
                when (val hits = contacts.searchContacts(book, text)) {
                    is DavResult.Ok -> hits.value.forEach { cards += AttendeeCandidate(it.address.trim(), it.name, AttendeeSource.CONTACT) }
                    is DavResult.Failed -> failures += hits.failure
                }
            }
        }
        val merged = cards.filter { Attendee.isMailAddress(it.address) }
            .filter { Attendee.keyOf(it.address).let { key -> key !in own && key !in userKeys } }
            .distinctBy { Attendee.keyOf(it.address) }
            .take(MAX_CONTACTS)

        if (failures.isNotEmpty()) lock.withLock { books = null }
        if (users.isEmpty() && merged.isEmpty() && failures.isNotEmpty()) {
            return if (failures.all { it == RemoteFailure.Unreachable }) AttendeeSearchResult.OFFLINE else AttendeeSearchResult(failed = true)
        }
        return AttendeeSearchResult(users = users, contacts = merged)
    }

    private suspend fun addressBooks(principal: String, contacts: ContactSearch): DavResult<List<String>> {
        lock.withLock { books?.takeIf { it.first == principal }?.let { return DavResult.Ok(it.second) } }
        val found = contacts.addressBooks(principal)
        if (found is DavResult.Ok) lock.withLock { books = principal to found.value }
        return found
    }

    companion object {
        /** TN-01: the search starts at two characters. */
        const val MIN_QUERY = 2

        /** How many contacts the form shows at most. */
        const val MAX_CONTACTS = 20
    }
}
