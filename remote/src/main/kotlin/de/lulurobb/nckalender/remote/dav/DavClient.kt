package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure

/**
 * The CalDAV calls the sync engine needs (architektur 7.3, 7.4, 7.5). Interface plus OkHttp implementation in this
 * module; `:core` depends on the interface only and tests replace it by a fake.
 *
 * All hrefs that go in and out are paths in the canonical form of [HrefNormalizer]; they include a sub path of the
 * server (for example `/nextcloud/remote.php/dav/...`). Collection hrefs (principal, home, calendars) end with a slash.
 * Requests always go to the account's server, whatever a returned href says about the host. An href with a `.` or `..`
 * segment, in a request or in an answer, fails the call with `Protocol(INVALID_HREF)`. Errors are
 * [RemoteFailure] classes only (SE-02).
 *
 * `toString()` of the result types prints counts and flags, never names, hrefs or content (SE-02).
 */
interface DavClient {

    /** `PROPFIND {base}/remote.php/dav/` (Depth 0) for `d:current-user-principal`. The result is a collection href. */
    suspend fun currentUserPrincipal(): DavResult<String>

    /** `PROPFIND <principal>` (Depth 0): calendar home, display name, default calendar, user addresses (7.3 step 2). */
    suspend fun principal(principalHref: String): DavResult<PrincipalInfo>

    /** `PROPFIND <home>` (Depth 1): the calendars with their properties and the plausibility facts (7.3 steps 3 to 6). */
    suspend fun calendars(homeHref: String): DavResult<CalendarListing>

    /** `PROPFIND <calendar>` (Depth 0) for the privileges, used after a 403 on a write (7.5 step 3.7). */
    suspend fun calendarRights(calendarHref: String): DavResult<RemoteRights>

    /**
     * `REPORT sync-collection` without a limit (a limit on the first sync gives 507 at Nextcloud).
     * [syncToken] null or empty asks for everything.
     *
     * A deletion is a response-level 404 and nothing else. Every other entry must be a 2xx propstat with an ETag; an entry
     * without one fails the call with `Protocol(MISSING_FIELD)` (so the new token is never returned over a gap).
     *
     * Failures: stale token `InvalidSyncToken` (403 with `DAV:valid-sync-token`); `Protocol(UNSUPPORTED_REPORT)` (501, 405,
     * or `supported-report` in the body of any 4xx/5xx answer); `Protocol(TRUNCATED)` (a 507 entry for the collection, or a
     * top-level 507, which means "answer too large"); `Protocol(TOO_LARGE)` (our own limits). None of these may be applied.
     */
    suspend fun syncCollection(calendarHref: String, syncToken: String?): DavResult<SyncDelta>

    /**
     * `REPORT calendar-query` with `getetag` for all objects (full comparison, calendars without sync-token). Same entry
     * rules as [syncCollection]: a response-level 404 is skipped, any other entry without a 2xx propstat with an ETag fails
     * the call, so a gap can never make objects look deleted. Same failures for REPORT answers.
     */
    suspend fun objectEtags(calendarHref: String): DavResult<List<HrefEtag>>

    /**
     * `REPORT calendar-multiget` with `getetag` and `calendar-data`, in batches of [MULTIGET_BATCH] hrefs one request
     * after the other. Every requested href must lie under [calendarHref]. The result has one [MultigetEntry] per
     * requested href (duplicates removed) in request order, in three real states plus a per-object failure:
     * [MultigetEntry.Found], [MultigetEntry.NotFound] (the server said 404) and [MultigetEntry.Unknown] (no answer for the
     * href); the engine deletes only on NotFound, never on Unknown.
     *
     * Hrefs without an entry in the answer, and objects whose decoded data holds U+FFFD (a character split by a fold would
     * be destroyed), are fetched one by one with [get], at most [MAX_SINGLE_FETCHES] per call; the rest stays Unknown (no
     * entry) or becomes Failed (damaged data). A batch that is too large, truncated, unreadable, has an entry without data
     * or names a foreign href is halved down to single [get] calls, so one poison object only fails itself
     * ([MultigetEntry.Failed]). Run-level failures (offline, 401, certificate, 429, 5xx, ...) fail the call.
     */
    suspend fun multiget(calendarHref: String, hrefs: List<String>): DavResult<List<MultigetEntry>>

    /**
     * `GET`. `Ok(null)` is a 404. The ETag is the header value if it is usable (strong, quoted, not altered by a proxy),
     * else null. Bodies over [MAX_OBJECT_BYTES] fail with `Protocol(TOO_LARGE)`.
     */
    suspend fun get(href: String): DavResult<FetchedObject?>

    /**
     * `PUT` of [ics] (sent as UTF-8, `Content-Type: text/calendar; charset=utf-8`) with `If-None-Match: *` or
     * `If-Match: <etag>` (sent exactly as given). [suppressScheduling] adds `x-nc-scheduling: false`.
     *
     * Any 2xx answer is stored; without a usable ETag header the caller re-fetches. OkHttp's own retry after a connection
     * failure stays on: a PUT can arrive twice, and the engine's handling of a 412 on a create with the same content
     * covers that. An ETag that cannot be sent (non-ASCII, line breaks) is `Rejected(400)`, a per-object failure.
     */
    suspend fun put(href: String, ics: String, precondition: Precondition, suppressScheduling: Boolean): DavResult<PutOutcome>

    /** `DELETE` with `If-Match: <etag>` (sent exactly as given). An unsendable ETag is `Rejected(400)`. */
    suspend fun delete(href: String, etag: String): DavResult<DeleteOutcome>

    // ---- calendar management (KA-04, KA-05, KA-08; stage 2) ----
    // Default bodies keep test fakes compiling; they fail with Protocol(INVALID_REQUEST) and never touch a server.

    /**
     * `MKCALENDAR <calendarHref>` (KA-04) with `d:displayname`, `ic:calendar-color` (`#RRGGBBFF`, see
     * [DavRequests.colorValue]) and `c:supported-calendar-component-set` = VEVENT. [calendarHref] is the new collection
     * (home plus slug, trailing slash). 201 (any 2xx) is [MkcalendarOutcome.Created]; 405 (sabre: "already exists") and 409
     * are [MkcalendarOutcome.NameTaken], the caller may retry with another slug. Other answers are failures (403
     * `Forbidden`, 507 `InsufficientStorage`, ...).
     */
    suspend fun createCalendar(calendarHref: String, displayName: String, colorRgb: Int): DavResult<MkcalendarOutcome> =
        DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_REQUEST))

    /**
     * `PROPPATCH <calendarHref>` (KA-04 rename, KA-08 server colour): sets [displayName] and/or [colorRgb] (null = leave
     * unchanged; both null is `Protocol(INVALID_REQUEST)` without a request). Success needs a 207 whose propstats are all
     * 2xx (or a plain 2xx without body). A propstat 403 is `Forbidden`; any other failed propstat (424 included) is
     * `Rejected(status)`: sabre applies PROPPATCH atomically, so nothing was changed then.
     */
    suspend fun updateCalendar(calendarHref: String, displayName: String?, colorRgb: Int?): DavResult<Unit> =
        DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_REQUEST))

    /**
     * `DELETE <calendarHref>` of a whole calendar collection (KA-05), without a precondition. 2xx (204) is
     * [DeleteOutcome.Deleted], 404 [DeleteOutcome.NotFound] (already gone); 403 `Forbidden`, others by status. The href
     * must be a collection (trailing slash) below the principal's home: an object href is `Protocol(INVALID_REQUEST)`.
     */
    suspend fun deleteCalendar(calendarHref: String): DavResult<DeleteOutcome> =
        DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_REQUEST))

    companion object {
        /** Hrefs per calendar-multiget request (prototyp-ergebnisse 2, assumption to be measured at the server). */
        const val MULTIGET_BATCH = 50

        /** Single [get] calls one multiget call may make as a fallback. */
        const val MAX_SINGLE_FETCHES = 25

        /** Largest object body that [get] accepts (16 MiB). */
        const val MAX_OBJECT_BYTES = 16L * 1024 * 1024
    }
}

/**
 * Principal data (7.3 step 2).
 *
 * @property homeHref canonical collection href, with trailing slash.
 * @property defaultCalendarHref canonical collection href, with trailing slash, or null.
 * @property userAddresses the `mailto:` addresses of `calendar-user-address-set`, lower case, without duplicates;
 *   other kinds of addresses are left out.
 */
data class PrincipalInfo(
    val homeHref: String,
    val displayName: String?,
    val defaultCalendarHref: String?,
    val userAddresses: List<String>,
) {
    override fun toString(): String = "PrincipalInfo(addresses=${userAddresses.size})"
}

/**
 * What the current user may do in a calendar, from `current-user-privilege-set` (7.3 step 5):
 * create = `bind`, `write` or `all`; modify = `write-content`, `write` or `all`; delete = `unbind`, `write` or `all`.
 * Without a privilege set `oc:read-only=false` gives all rights; without that explicit flag nothing is allowed ("no
 * information" is never "writable").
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
 * @property href canonical href of the collection, with trailing slash.
 * @property ctag `cs:getctag` as sent, null if missing.
 * @property syncToken the sabre `sync-token` property as sent (a plain number at Nextcloud), null if the calendar has
 *   none: such a calendar cannot do sync-collection (7.5 step 4.2).
 * @property components upper-case component names (`VEVENT`, `VTODO`, ...). Empty means everything is allowed.
 * @property colorRgb `0xRRGGBB` from `#RRGGBB` or `#RRGGBBAA` (alpha dropped), null if missing or unreadable.
 * @property order `ic:calendar-order`, null if missing or not a number.
 * @property ownerPrincipal canonical `oc:owner-principal` as sent by the server (full or bare form); compare it only
 *   with [isOwnedBy] or [Principals.sameAs].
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

    /**
     * True if the owner is known and is [ownPrincipal], in whatever form the server wrote it. Unknown owner is false, so
     * the caller can tell "own" from "shared or unknown" (shared calendars always name another owner).
     */
    fun isOwnedBy(ownPrincipal: String): Boolean = Principals.sameAs(ownerPrincipal, ownPrincipal)

    override fun toString(): String = "RemoteCalendar(components=${components.size}, sync=$supportsSyncCollection)"
}

/**
 * The calendar list and the facts for the plausibility check (7.3 step 6).
 *
 * @property homeIncluded the home collection itself came back with a successful status.
 * @property hasServerError some status in the answer was 5xx.
 * @property hasUnreadableEntry some child entry could not be classified (no readable `resourcetype`, or a non-2xx status
 *   other than 404): it might have been a calendar, so the list is not complete.
 */
data class CalendarListing(
    val calendars: List<RemoteCalendar>,
    val homeIncluded: Boolean,
    val hasServerError: Boolean,
    val hasUnreadableEntry: Boolean = false,
) {
    /**
     * A readable multistatus (otherwise the call fails) that contains the home with status 200, no 5xx status and no
     * unreadable child. The remaining rule of 7.3 (at least one calendar if some exist locally) is checked by the caller.
     */
    val isPlausible: Boolean get() = homeIncluded && !hasServerError && !hasUnreadableEntry

    override fun toString(): String = "CalendarListing(calendars=${calendars.size}, plausible=$isPlausible)"
}

/** An object address with its ETag exactly as the server sent it (with quotes). */
data class HrefEtag(val href: String, val etag: String) {
    override fun toString(): String = "HrefEtag"
}

/** Result of sync-collection: changed or new objects, deleted hrefs, the new token (stored unchanged). */
data class SyncDelta(val changed: List<HrefEtag>, val deleted: List<String>, val newToken: String) {
    override fun toString(): String = "SyncDelta(changed=${changed.size}, deleted=${deleted.size})"
}

/**
 * A downloaded calendar object.
 *
 * [ics] holds the raw bytes of the iCalendar text and nothing in this module interprets or re-encodes them (the
 * unfolding of lines must work on bytes, TE-13). For GET these are the body bytes unchanged. For multiget they are the
 * UTF-8 bytes of the XML-decoded `calendar-data` content: a literal CR LF inside it arrives as LF (XML line end
 * normalisation; the iCalendar parser accepts LF), a CR written as a character reference stays. Equality compares the
 * bytes; [toString] prints the size only (SE-02).
 */
class FetchedObject(val href: String, val etag: String?, val ics: ByteArray) {

    override fun equals(other: Any?): Boolean =
        other is FetchedObject && other.href == href && other.etag == etag && ics.contentEquals(other.ics)

    override fun hashCode(): Int = (href.hashCode() * 31 + (etag?.hashCode() ?: 0)) * 31 + ics.contentHashCode()

    override fun toString(): String = "FetchedObject(${ics.size} bytes)"
}

/** One requested href of [DavClient.multiget]. The engine deletes locally only on [NotFound]. */
sealed interface MultigetEntry {
    val href: String

    /** The object with its data. */
    class Found(val value: FetchedObject) : MultigetEntry {
        override val href: String get() = value.href
        override fun equals(other: Any?): Boolean = other is Found && other.value == value
        override fun hashCode(): Int = value.hashCode()
        override fun toString(): String = "Found($value)"
    }

    /** The server said 404 for this href (in the multiget answer or on a single GET). */
    data class NotFound(override val href: String) : MultigetEntry {
        override fun toString(): String = "NotFound"
    }

    /** No answer for this href (and no single fetch left within the limit): nothing is known, never delete. */
    data class Unknown(override val href: String) : MultigetEntry {
        override fun toString(): String = "Unknown"
    }

    /** This object alone cannot be fetched (too large, unreadable, damaged encoding); the other entries are fine. */
    class Failed(override val href: String, val failure: RemoteFailure) : MultigetEntry {
        override fun equals(other: Any?): Boolean = other is Failed && other.href == href && other.failure == failure
        override fun hashCode(): Int = href.hashCode() * 31 + failure.hashCode()
        override fun toString(): String = "Failed($failure)"
    }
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

/** Result of [DavClient.createCalendar] (KA-04). */
sealed interface MkcalendarOutcome {
    /** 2xx: the calendar exists now; a calendar list sync makes it visible locally. */
    data object Created : MkcalendarOutcome

    /** 405 or 409: the address is in use (also by a calendar in the server's trash bin); try another slug. */
    data object NameTaken : MkcalendarOutcome
}

sealed interface DeleteOutcome {
    data object Deleted : DeleteOutcome
    data object NotFound : DeleteOutcome
    data object PreconditionFailed : DeleteOutcome
}
