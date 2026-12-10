package de.lulurobb.nckalender.core.calendar

import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.sync.ConnectivityMonitor
import de.lulurobb.nckalender.core.sync.DavClientFactory
import de.lulurobb.nckalender.core.sync.NoSyncGate
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarShare
import de.lulurobb.nckalender.model.ShareeCandidate
import de.lulurobb.nckalender.model.SharePrincipals
import de.lulurobb.nckalender.model.ShareeSearchResult
import de.lulurobb.nckalender.model.ShareeType
import de.lulurobb.nckalender.model.SharesResult
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.PrincipalType
import de.lulurobb.nckalender.remote.dav.RemoteShare
import de.lulurobb.nckalender.remote.dav.SharePrincipal
import de.lulurobb.nckalender.remote.dav.ShareSet
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.store.db.Calendar

/**
 * Sharing of own calendars with Nextcloud users and groups (FR-01, FR-02), online only (KA-06), over the CalDAV sharing
 * extension (prototyp-ergebnisse 7).
 *
 * - [shares] reads `oc:invite` of the calendar.
 * - [search] runs the principal search (`principal-property-search`, the way of the Nextcloud web calendar) for texts of at
 *   least [ShareeSearchResult.MIN_LENGTH] characters; the user's own principal is left out.
 * - [share] adds a share read only (DESIGN 12.3), [setAccess] changes it, [unshare] removes it. After every change `oc:invite`
 *   is read again and returned; because the server answers 200 even when it silently skipped an unknown user or group, the
 *   result says [SharesResult.notApplied] when the re-read list does not show the change. If the re-read itself fails, the
 *   result is the failure of that read (the change may have happened; the screen reloads the list).
 *
 * Only own calendars that the user may manage can be shared ([CalendarAdminService.isManageable]: kind OWN and not read
 * only, so no birthday or app calendars; only the owner has `write-acl`); others give NO_PERMISSION without a request. Nothing here changes the local database, so these calls do not wait for a sync run.
 */
class CalendarSharingService internal constructor(
    private val store: LocalStore,
    private val online: OnlineActions,
) {
    constructor(
        store: LocalStore,
        accounts: AccountRepository,
        auth: AuthRejectionHandler,
        davFactory: DavClientFactory,
        connectivity: ConnectivityMonitor,
        scheduler: SyncScheduler,
    ) : this(store, OnlineActions(store, accounts, auth, davFactory, connectivity, scheduler, NoSyncGate))

    private val calendars get() = store.database.calendarQueries

    private fun ownRow(id: CalendarId): Calendar {
        val row = calendars.selectCalendarById(id.value).executeAsOneOrNull() ?: throw OnlineActions.Stop(CalendarActionResult.NOT_FOUND)
        if (!CalendarAdminService.isManageable(row)) throw OnlineActions.Stop(CalendarActionResult.NO_PERMISSION)
        return row
    }

    private suspend fun sharesAction(action: suspend () -> SharesResult): SharesResult =
        online.run(exclusive = false, onStop = { SharesResult(it) }, action = action)

    /** FR-02: the shares of an own calendar as the server reports them. */
    suspend fun shares(id: CalendarId): SharesResult = sharesAction {
        val row = ownRow(id)
        val dav = online.connect().second
        read(dav, row.href) { SharesResult(CalendarActionResult.DONE, it) } ?: SharesResult(CalendarActionResult.FAILED)
    }

    /** FR-01: users and groups whose name or e-mail address matches [term]; a shorter text gives DONE with no hits, without a request. */
    suspend fun search(id: CalendarId, term: String): ShareeSearchResult =
        online.run(exclusive = false, onStop = { ShareeSearchResult(it) }) {
            ownRow(id)
            val text = term.filter { !it.isISOControl() }.trim()
            if (text.length < ShareeSearchResult.MIN_LENGTH) return@run ShareeSearchResult(CalendarActionResult.DONE)
            val (account, dav) = online.connect()
            val own = SharePrincipal.ofHref(account.principalHref)
            when (val result = dav.searchPrincipals(text.take(MAX_TERM_LENGTH))) {
                is DavResult.Failed -> ShareeSearchResult(online.failureResult(result.failure))
                is DavResult.Ok -> ShareeSearchResult(
                    CalendarActionResult.DONE,
                    result.value
                        .filterNot { own != null && samePrincipal(it.principal, own) }
                        .map { ShareeCandidate(it.principal, it.displayName ?: nameOf(it.principal), it.type.toSharee(), it.email) },
                )
            }
        }

    /**
     * FR-01: shares the calendar with [candidate], read only. `oc:invite` is read first: if [candidate] already has a share,
     * nothing is sent and the list is returned as it is (a second `set` would turn read and write into read only, S2-5 M1).
     */
    suspend fun share(id: CalendarId, candidate: ShareeCandidate): SharesResult = sharesAction {
        val row = ownRow(id)
        val dav = online.connect().second
        read(dav, row.href) { list ->
            if (list.any { samePrincipal(it.principal, candidate.principal) }) SharesResult(CalendarActionResult.DONE, list) else null
        } ?: send(listOf(ShareSet(candidate.principal, readWrite = false)), emptyList(), row, dav) { list ->
            list.any { samePrincipal(it.principal, candidate.principal) }
        }
    }

    /** FR-02: changes the share of [principal] to read and write ([readWrite]) or read only. */
    suspend fun setAccess(id: CalendarId, principal: String, readWrite: Boolean): SharesResult =
        change(id, listOf(ShareSet(principal, readWrite)), emptyList()) { list ->
            list.any { samePrincipal(it.principal, principal) && it.readWrite == readWrite }
        }

    /** FR-02: removes the share of [principal]. */
    suspend fun unshare(id: CalendarId, principal: String): SharesResult =
        change(id, emptyList(), listOf(principal)) { list -> list.none { samePrincipal(it.principal, principal) } }

    private suspend fun change(
        id: CalendarId,
        set: List<ShareSet>,
        remove: List<String>,
        applied: (List<CalendarShare>) -> Boolean,
    ): SharesResult = sharesAction {
        val row = ownRow(id)
        send(set, remove, row, online.connect().second, applied)
    }

    private suspend fun send(
        set: List<ShareSet>,
        remove: List<String>,
        row: Calendar,
        dav: DavClient,
        applied: (List<CalendarShare>) -> Boolean,
    ): SharesResult =
        when (val result = dav.updateShares(row.href, set, remove)) {
            is DavResult.Failed -> SharesResult(online.failureResult(result.failure))
            is DavResult.Ok -> read(dav, row.href) { list -> SharesResult(CalendarActionResult.DONE, list, notApplied = !applied(list)) }
                ?: SharesResult(CalendarActionResult.FAILED)
        }

    /** Reads `oc:invite`; a failure is a result, otherwise [onOk] decides (null: go on with something else). */
    private suspend fun read(dav: DavClient, href: String, onOk: (List<CalendarShare>) -> SharesResult?): SharesResult? =
        when (val result = dav.shares(href)) {
            is DavResult.Failed -> SharesResult(online.failureResult(result.failure))
            is DavResult.Ok -> onOk(result.value.map { it.toShare() })
        }

    /** Users and groups as such; any other share (team, e-mail, remote user) as [ShareeType.OTHER] (S2-5 review m5). */
    private fun RemoteShare.toShare(): CalendarShare =
        CalendarShare(principal, commonName ?: nameOf(principal), type?.toSharee() ?: ShareeType.OTHER, readWrite)

    private fun PrincipalType.toSharee(): ShareeType = if (this == PrincipalType.GROUP) ShareeType.GROUP else ShareeType.USER

    companion object {
        /** Longest search text that is sent. */
        const val MAX_TERM_LENGTH = 100

        /** The id of a principal, decoded, as a name when the server sends none ([SharePrincipals.nameOf]). */
        fun nameOf(principal: String): String = SharePrincipals.nameOf(principal)

        /** Compares share principals whatever escaping the server used ([SharePrincipals.same], `+` and `%20` are a space). */
        fun samePrincipal(a: String, b: String): Boolean = SharePrincipals.same(a, b)
    }
}
