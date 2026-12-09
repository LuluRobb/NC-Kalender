package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.http.DavResult

/**
 * The CalDAV calls the sync engine needs (architektur 7.3, 7.4, 7.5). Interface plus OkHttp implementation in this
 * module; `:core` depends on the interface only and tests replace it by a fake.
 *
 * All hrefs that go in and out are paths in the canonical form of [HrefNormalizer]; they include a sub path of the
 * server (for example `/nextcloud/remote.php/dav/...`). Requests always go to the account's server, whatever a
 * returned href says about the host. Errors are [de.lulurobb.nckalender.remote.http.RemoteFailure] classes only (SE-02).
 */
interface DavClient {

    /** `PROPFIND {base}/remote.php/dav/` (Depth 0) for `d:current-user-principal`. */
    suspend fun currentUserPrincipal(): DavResult<String>

    /** `PROPFIND <principal>` (Depth 0): calendar home, display name, default calendar, user addresses (7.3 step 2). */
    suspend fun principal(principalHref: String): DavResult<PrincipalInfo>

    /** `PROPFIND <home>` (Depth 1): the calendars with their properties and the plausibility facts (7.3 steps 3 to 6). */
    suspend fun calendars(homeHref: String): DavResult<CalendarListing>

    /** `PROPFIND <calendar>` (Depth 0) for the privileges, used after a 403 on a write (7.5 step 3.7). */
    suspend fun calendarRights(calendarHref: String): DavResult<RemoteRights>

    /**
     * `REPORT sync-collection` without a limit (a limit on the first sync gives 507 at Nextcloud).
     * [syncToken] null or empty asks for everything. A stale token is `RemoteFailure.InvalidSyncToken`
     * (403 with `DAV:valid-sync-token`). A server that cannot do sync-collection for the calendar gives
     * `RemoteFailure.Protocol(ProtocolIssue.UNSUPPORTED_REPORT)`; a truncated answer (507 entry for the collection)
     * gives `Protocol(ProtocolIssue.TRUNCATED)` and must not be applied.
     */
    suspend fun syncCollection(calendarHref: String, syncToken: String?): DavResult<SyncDelta>

    /** `REPORT calendar-query` with `getetag` for all objects (full comparison, calendars without sync-token). */
    suspend fun objectEtags(calendarHref: String): DavResult<List<HrefEtag>>

    /**
     * `REPORT calendar-multiget` with `getetag` and `calendar-data`, in batches of [MULTIGET_BATCH] hrefs one request
     * after the other. The result has one entry per requested href (duplicates removed) in request order; an href that
     * the server reports as 404 or leaves out has `ics == null`.
     */
    suspend fun multiget(calendarHref: String, hrefs: List<String>): DavResult<List<FetchedObject>>

    /** `GET`. `Ok(null)` is a 404. The ETag is the header value if it is usable (strong, quoted, not altered by a proxy), else null. */
    suspend fun get(href: String): DavResult<FetchedObject?>

    /**
     * `PUT` of [ics] (sent as UTF-8, `Content-Type: text/calendar; charset=utf-8`) with `If-None-Match: *` or
     * `If-Match: <etag>` (sent exactly as given). [suppressScheduling] adds `x-nc-scheduling: false`.
     */
    suspend fun put(href: String, ics: String, precondition: Precondition, suppressScheduling: Boolean): DavResult<PutOutcome>

    /** `DELETE` with `If-Match: <etag>` (sent exactly as given). */
    suspend fun delete(href: String, etag: String): DavResult<DeleteOutcome>

    companion object {
        /** Hrefs per calendar-multiget request (prototyp-ergebnisse 2, assumption to be measured at the server). */
        const val MULTIGET_BATCH = 50
    }
}

/**
 * Principal data (7.3 step 2).
 *
 * @property userAddresses the `mailto:` addresses of `calendar-user-address-set`, lower case, without duplicates;
 *   other kinds of addresses are left out.
 */
data class PrincipalInfo(
    val homeHref: String,
    val displayName: String?,
    val defaultCalendarHref: String?,
    val userAddresses: List<String>,
)

/**
 * What the current user may do in a calendar, from `current-user-privilege-set` (7.3 step 5):
 * create = `bind`, `write` or `all`; modify = `write-content`, `write` or `all`; delete = `unbind`, `write` or `all`.
 * Without a privilege set `oc:read-only` decides (true gives no rights, false all); without both nothing is allowed.
 */
data class RemoteRights(val canCreate: Boolean, val canModify: Boolean, val canDelete: Boolean) {
    companion object {
        val NONE = RemoteRights(canCreate = false, canModify = false, canDelete = false)
        val ALL = RemoteRights(canCreate = true, canModify = true, canDelete = true)
    }
}

/**
 * One calendar of the home listing. The mapping to `:model` types (own or shared, colour with alpha, palette
 * fallback) is the job of `:core`.
 *
 * @property href canonical href of the collection, with trailing slash as the server sends it.
 * @property ctag `cs:getctag` as sent, null if missing.
 * @property syncToken the sabre `sync-token` property as sent (a plain number at Nextcloud), null if the calendar has
 *   none: such a calendar cannot do sync-collection (7.5 step 4.2).
 * @property components upper-case component names (`VEVENT`, `VTODO`, ...). Empty means everything is allowed.
 * @property colorRgb `0xRRGGBB` from `#RRGGBB` or `#RRGGBBAA` (alpha dropped), null if missing or unreadable.
 * @property order `ic:calendar-order`, null if missing or not a number.
 * @property ownerPrincipal canonical href of `oc:owner-principal`; unequal to the user's own principal means shared with me.
 * @property readOnlyFlag the `oc:read-only` flag if present (second source after the privileges).
 */
data class RemoteCalendar(
    val href: String,
    val displayName: String?,
    val ctag: String?,
    val syncToken: String?,
    val components: Set<String>,
    val colorRgb: Int?,
    val order: Int?,
    val rights: RemoteRights,
    val ownerPrincipal: String?,
    val ownerDisplayName: String?,
    val readOnlyFlag: Boolean?,
) {
    val supportsSyncCollection: Boolean get() = syncToken != null
}

/**
 * The calendar list and the facts for the plausibility check (7.3 step 6).
 *
 * @property homeIncluded the home collection itself came back with a successful status.
 * @property hasServerError some status in the answer was 5xx.
 */
data class CalendarListing(val calendars: List<RemoteCalendar>, val homeIncluded: Boolean, val hasServerError: Boolean) {
    /**
     * A readable multistatus (otherwise the call fails) that contains the home with status 200 and no 5xx status.
     * The remaining rule of 7.3 (at least one calendar if some exist locally) is checked by the caller.
     */
    val isPlausible: Boolean get() = homeIncluded && !hasServerError
}

/** An object address with its ETag exactly as the server sent it (with quotes). */
data class HrefEtag(val href: String, val etag: String)

/** Result of sync-collection: changed or new objects, deleted hrefs, the new token (stored unchanged). */
data class SyncDelta(val changed: List<HrefEtag>, val deleted: List<String>, val newToken: String)

/**
 * A downloaded calendar object.
 *
 * [ics] holds the raw bytes of the iCalendar text and nothing in this module interprets or re-encodes them (the
 * unfolding of lines must work on bytes, TE-13). For multiget these are the UTF-8 bytes of the XML-decoded
 * `calendar-data` content. null means the object is not there (404 inside multiget). Equality compares the bytes;
 * [toString] does not print the content (SE-02).
 */
class FetchedObject(val href: String, val etag: String?, val ics: ByteArray?) {

    override fun equals(other: Any?): Boolean =
        other is FetchedObject && other.href == href && other.etag == etag &&
            (if (ics == null) other.ics == null else other.ics != null && ics.contentEquals(other.ics))

    override fun hashCode(): Int = (href.hashCode() * 31 + (etag?.hashCode() ?: 0)) * 31 + (ics?.contentHashCode() ?: 0)

    override fun toString(): String = "FetchedObject(href=$href, etag=$etag, ics=${ics?.let { "${it.size} bytes" }})"
}

/** Write precondition of a PUT. */
sealed interface Precondition {
    /** `If-None-Match: *`: create only. */
    data object CreateOnly : Precondition

    /** `If-Match: <etag>`: change only that version. The ETag is sent exactly as stored. */
    data class IfMatch(val etag: String) : Precondition
}

sealed interface PutOutcome {
    /** 2xx. [etag] is the ETag header if usable, null if the server sent none or changed the data: reload then. */
    data class Stored(val etag: String?) : PutOutcome

    /** 412. */
    data object PreconditionFailed : PutOutcome

    /** 409 with `no-uid-conflict`; [existingHref] is the address of the object that has the UID, if the server named it. */
    data class UidConflict(val existingHref: String?) : PutOutcome
}

sealed interface DeleteOutcome {
    data object Deleted : DeleteOutcome
    data object NotFound : DeleteOutcome
    data object PreconditionFailed : DeleteOutcome
}
