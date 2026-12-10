package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.remote.dav.ActivityEntry
import de.lulurobb.nckalender.remote.dav.CalendarListing
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.DeleteOutcome
import de.lulurobb.nckalender.remote.dav.FetchedObject
import de.lulurobb.nckalender.remote.dav.HrefEtag
import de.lulurobb.nckalender.remote.dav.MkcalendarOutcome
import de.lulurobb.nckalender.remote.dav.MultigetEntry
import de.lulurobb.nckalender.remote.dav.PrincipalInfo
import de.lulurobb.nckalender.remote.dav.PrincipalMatch
import de.lulurobb.nckalender.remote.dav.RemoteShare
import de.lulurobb.nckalender.remote.dav.RemoteSubscription
import de.lulurobb.nckalender.remote.dav.ShareSet
import de.lulurobb.nckalender.remote.dav.Precondition
import de.lulurobb.nckalender.remote.dav.PutOutcome
import de.lulurobb.nckalender.remote.dav.RemoteCalendar
import de.lulurobb.nckalender.remote.dav.RemoteRights
import de.lulurobb.nckalender.remote.dav.SyncDelta
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList

const val HOME = "/remote.php/dav/calendars/user/"
const val PRINCIPAL = "/remote.php/dav/principals/users/user/"

/**
 * A stateful fake of the CalDAV server (docs 11): calendars with objects, ETags (MD5 of the content, with quotes), a revision
 * based sync token protocol with token cleanup, scripted failures and a call log. It implements [DavClient] directly.
 *
 * Failures are scripted per call name (`calendars`, `principal`, `syncCollection`, `objectEtags`, `multiget`, `put`, ...), optionally
 * narrowed to one collection with `"name:<calendar href>"`. [onCall] runs at the start of every call (to hold a run).
 */
class FakeDavServer : DavClient {
    val calls = CopyOnWriteArrayList<String>()
    val multigetBatches = CopyOnWriteArrayList<List<String>>()
    private val failures = mutableMapOf<String, ArrayDeque<RemoteFailure>>()

    /** Runs at the start of every call with the call name. */
    var onCall: suspend (String) -> Unit = {}

    var info = PrincipalInfo(HOME, "Test User", HOME + "work/", listOf("mailto:user@example.org"))
    val calendarList = LinkedHashMap<String, FakeCalendar>()

    // Plausibility facts of the next listings (7.3 step 6).
    var homeIncluded = true
    var listingServerError = false
    var listingUnreadable = false

    /** The listing claims full rights while the rights call tells the truth (stale privileges, 7.5 step 3.7). */
    var listingStaleRights = false

    /** Calendars that exist but are left out of the listing. */
    val hidden = mutableSetOf<String>()

    /** Hrefs that multiget answers with Unknown or Failed. */
    val multigetUnknown = mutableSetOf<String>()
    val multigetFailed = mutableSetOf<String>()

    /** Hrefs that multiget delivers without an ETag. */
    val multigetWithoutEtag = mutableSetOf<String>()

    /** Hrefs that GET delivers without a usable ETag header (altered by a proxy). */
    val getWithoutEtag = mutableSetOf<String>()

    /** Outcomes the next PUTs return without storing anything (for 409 and the like). */
    private val putOutcomes = ArrayDeque<PutOutcome>()

    /** Outcomes the next DELETEs return without deleting anything (a 412 whose cause is not worth a real second writer). */
    private val deleteOutcomes = ArrayDeque<DeleteOutcome>()

    /** PUT stores the object but answers without a usable ETag (7.5 step 3.3, `Stored(null)`). */
    var putReturnsNoEtag = false

    /** For every PUT: the address, whether `x-nc-scheduling: false` was requested. */
    val puts = CopyOnWriteArrayList<Pair<String, Boolean>>()

    /** Failures that are returned after the call took effect at the server (a lost answer). */
    private val lostAnswers = mutableMapOf<String, ArrayDeque<RemoteFailure>>()

    fun calendar(name: String, display: String = name.replaceFirstChar { it.uppercase() }): FakeCalendar =
        calendarList.getOrPut(HOME + name + "/") { FakeCalendar(HOME + name + "/", display) }

    fun failOn(call: String, failure: RemoteFailure, times: Int = 1) {
        repeat(times) { failures.getOrPut(call) { ArrayDeque() }.addLast(failure) }
    }

    fun scriptPut(outcome: PutOutcome) {
        putOutcomes.addLast(outcome)
    }

    fun scriptDelete(outcome: DeleteOutcome, times: Int = 1) {
        repeat(times) { deleteOutcomes.addLast(outcome) }
    }

    /** The next [call] takes effect at the server and then fails (the answer is lost). */
    fun failAfter(call: String, failure: RemoteFailure) {
        lostAnswers.getOrPut(call) { ArrayDeque() }.addLast(failure)
    }

    fun callCount(name: String): Int = calls.count { it == name || it.startsWith("$name:") }

    private suspend fun begin(name: String, href: String? = null): DavResult.Failed? {
        calls += if (href == null) name else "$name:$href"
        onCall(name)
        val scripted = (href?.let { failures["$name:$it"] } ?: failures[name])?.removeFirstOrNull()
        return scripted?.let { DavResult.Failed(it) }
    }

    inner class FakeCalendar(val href: String, var displayName: String) {
        var ctag: Long = 1
        var supportsSync = true
        var rights: RemoteRights = RemoteRights.ALL
        var ownerPrincipal: String? = null
        var ownerDisplayName: String? = null
        var color: Int? = 0x3366CC

        /** FR-04: set for a subscription (`cs:source`); it is then listed as a subscription, not as a calendar. */
        var subscriptionSource: String? = null

        /** FR-04: the server serves its cached copy of this subscription with the caching header. */
        var cacheServed = true

        /** Nextcloud keeps no sync-changes log for subscription objects: sync-collection is always empty (token `sync/1`). */
        var syncAlwaysEmpty = false

        /** What the listing claims instead of [rights] (a missing privilege set reads as no rights); null = the truth. */
        var listedRights: RemoteRights? = null
        private var revision = 1L
        private var oldestValid = 0L
        private val stored = LinkedHashMap<String, Stored>()
        private val deletions = ArrayList<Pair<String, Long>>()

        private inner class Stored(val bytes: ByteArray, val etag: String, val revision: Long)

        val token: String get() = revision.toString()

        fun hrefOf(name: String): String = href + name

        /** Creates or replaces an object as another client would. Returns its address and ETag. */
        fun put(name: String, ics: String): HrefEtag {
            revision++
            ctag++
            val bytes = ics.toByteArray(Charsets.UTF_8)
            val etag = etagOf(bytes)
            stored[hrefOf(name)] = Stored(bytes, etag, revision)
            return HrefEtag(hrefOf(name), etag)
        }

        /** Deletes an object as another client would; the token protocol reports it. */
        fun remove(name: String) {
            if (stored.remove(hrefOf(name)) != null) {
                revision++
                ctag++
                deletions += hrefOf(name) to revision
            }
        }

        /** Removes an object without any trace in the token protocol (a server that lost the history). */
        fun removeSilently(name: String) {
            stored.remove(hrefOf(name))
            ctag++
        }

        /** Makes all tokens handed out so far invalid (cleanup at the server). */
        fun purgeTokens() {
            oldestValid = revision
        }

        fun etagOf(name: String): String? = stored[hrefOf(name)]?.etag

        fun has(name: String): Boolean = hrefOf(name) in stored

        fun content(href: String): ByteArray? = stored[href]?.bytes

        fun etags(): List<HrefEtag> = stored.map { HrefEtag(it.key, it.value.etag) }

        fun delta(token: String?): DavResult<SyncDelta> {
            if (!supportsSync) return DavResult.Failed(RemoteFailure.Protocol("unsupported-report"))
            if (syncAlwaysEmpty) return DavResult.Ok(SyncDelta(emptyList(), emptyList(), "http://sabre.io/ns/sync/1"))
            val since = if (token.isNullOrEmpty()) 0L else token.toLongOrNull() ?: return DavResult.Failed(RemoteFailure.InvalidSyncToken)
            if (!token.isNullOrEmpty() && since < oldestValid) return DavResult.Failed(RemoteFailure.InvalidSyncToken)
            val changed = stored.filter { it.value.revision > since }.map { HrefEtag(it.key, it.value.etag) }
            val gone = if (token.isNullOrEmpty()) emptyList() else deletions.filter { it.second > since }.map { it.first }
            return DavResult.Ok(SyncDelta(changed, gone, this.token))
        }

        fun remote(shown: RemoteRights = rights): RemoteCalendar =
            RemoteCalendar(
                href = href, displayName = displayName, ctag = ctag.toString(), syncToken = if (supportsSync) token else null,
                components = setOf("VEVENT"), colorRgb = color, order = null, rights = shown, ownerPrincipal = ownerPrincipal,
                ownerDisplayName = ownerDisplayName, readOnlyFlag = null,
            )

        internal fun putFromClient(href: String, ics: String, precondition: Precondition): PutOutcome {
            val current = stored[href]
            when (precondition) {
                Precondition.CreateOnly -> if (current != null) return PutOutcome.PreconditionFailed
                is Precondition.IfMatch -> if (current == null || current.etag != precondition.etag) return PutOutcome.PreconditionFailed
            }
            val name = href.removePrefix(this.href)
            return PutOutcome.Stored(put(name, ics).etag)
        }

        internal fun deleteFromClient(href: String, etag: String): DeleteOutcome {
            val current = stored[href] ?: return DeleteOutcome.NotFound
            if (current.etag != etag) return DeleteOutcome.PreconditionFailed
            remove(href.removePrefix(this.href))
            return DeleteOutcome.Deleted
        }
    }

    private fun owner(href: String): FakeCalendar? = calendarList.values.firstOrNull { href.startsWith(it.href) }

    override suspend fun currentUserPrincipal(): DavResult<String> = begin("currentUserPrincipal") ?: DavResult.Ok(PRINCIPAL)

    override suspend fun principal(principalHref: String): DavResult<PrincipalInfo> = begin("principal") ?: DavResult.Ok(info)

    /** What the Activity stream answers (ER-08); by default the Activity app is not there (404). */
    var activity: DavResult<List<ActivityEntry>> = DavResult.Failed(RemoteFailure.NotFound)

    override suspend fun calendarActivity(limit: Int): DavResult<List<ActivityEntry>> = begin("calendarActivity") ?: activity

    override suspend fun calendars(homeHref: String): DavResult<CalendarListing> {
        begin("calendars")?.let { return it }
        val listed = calendarList.values.filter { it.href !in hidden }
        val visible = listed.filter { it.subscriptionSource == null }.map { it.remote(if (listingStaleRights) RemoteRights.ALL else it.listedRights ?: it.rights) }
        val subscriptions = listed.filter { it.subscriptionSource != null }
            .map { RemoteSubscription(it.href, it.displayName, it.subscriptionSource, it.color, null, "P1D") }
        return DavResult.Ok(CalendarListing(visible, homeIncluded, listingServerError, listingUnreadable, subscriptions))
    }

    override suspend fun calendarRights(calendarHref: String): DavResult<RemoteRights> =
        begin("calendarRights", calendarHref) ?: DavResult.Ok(calendarList[calendarHref]?.rights ?: RemoteRights.NONE)

    override suspend fun syncCollection(calendarHref: String, syncToken: String?): DavResult<SyncDelta> {
        begin("syncCollection", calendarHref)?.let { return it }
        calls += "token:${syncToken ?: "-"}"
        val calendar = calendarList[calendarHref] ?: return DavResult.Failed(RemoteFailure.NotFound)
        return calendar.delta(syncToken)
    }

    override suspend fun objectEtags(calendarHref: String): DavResult<List<HrefEtag>> {
        begin("objectEtags", calendarHref)?.let { return it }
        val calendar = calendarList[calendarHref] ?: return DavResult.Failed(RemoteFailure.NotFound)
        return DavResult.Ok(calendar.etags())
    }

    override suspend fun multiget(calendarHref: String, hrefs: List<String>): DavResult<List<MultigetEntry>> {
        begin("multiget", calendarHref)?.let { return it }
        multigetBatches += hrefs
        val calendar = calendarList[calendarHref] ?: return DavResult.Failed(RemoteFailure.NotFound)
        return DavResult.Ok(
            hrefs.distinct().map { href ->
                val bytes = calendar.content(href)
                when {
                    href in multigetUnknown -> MultigetEntry.Unknown(href)
                    href in multigetFailed -> MultigetEntry.Failed(href, RemoteFailure.Protocol("encoding"))
                    bytes == null -> MultigetEntry.NotFound(href)
                    else -> MultigetEntry.Found(FetchedObject(href, if (href in multigetWithoutEtag) null else calendar.etags().first { it.href == href }.etag, bytes))
                }
            },
        )
    }

    override suspend fun get(href: String): DavResult<FetchedObject?> {
        begin("get", href)?.let { return it }
        val calendar = owner(href) ?: return DavResult.Ok(null)
        val bytes = calendar.content(href) ?: return DavResult.Ok(null)
        return DavResult.Ok(FetchedObject(href, if (href in getWithoutEtag) null else calendar.etags().first { it.href == href }.etag, bytes))
    }

    override suspend fun put(href: String, ics: String, precondition: Precondition, suppressScheduling: Boolean): DavResult<PutOutcome> {
        begin("put", href)?.let { return it }
        puts += href to suppressScheduling
        putOutcomes.removeFirstOrNull()?.let { return DavResult.Ok(it) }
        val calendar = owner(href) ?: return DavResult.Failed(RemoteFailure.NotFound)
        val outcome = calendar.putFromClient(href, ics, precondition)
        lostAnswers["put"]?.removeFirstOrNull()?.let { return DavResult.Failed(it) }
        return DavResult.Ok(if (putReturnsNoEtag && outcome is PutOutcome.Stored) PutOutcome.Stored(null) else outcome)
    }

    override suspend fun delete(href: String, etag: String): DavResult<DeleteOutcome> {
        begin("delete", href)?.let { return it }
        deleteOutcomes.removeFirstOrNull()?.let { return DavResult.Ok(it) }
        val calendar = owner(href) ?: return DavResult.Failed(RemoteFailure.NotFound)
        val outcome = calendar.deleteFromClient(href, etag)
        lostAnswers["delete"]?.removeFirstOrNull()?.let { return DavResult.Failed(it) }
        return DavResult.Ok(outcome)
    }

    // ---- calendar management (KA-04, KA-05, KA-08) ----

    /** Hrefs that MKCALENDAR answers with NameTaken although nothing is listed there (trash bin, inbox, ...). */
    val reservedHrefs = mutableSetOf<String>()

    override suspend fun createCalendar(calendarHref: String, displayName: String, colorRgb: Int): DavResult<MkcalendarOutcome> {
        begin("createCalendar", calendarHref)?.let { return it }
        if (calendarHref in calendarList || calendarHref in reservedHrefs) return DavResult.Ok(MkcalendarOutcome.NameTaken)
        val created = FakeCalendar(calendarHref, displayName)
        created.color = colorRgb
        calendarList[calendarHref] = created
        return DavResult.Ok(MkcalendarOutcome.Created)
    }

    override suspend fun updateCalendar(calendarHref: String, displayName: String?, colorRgb: Int?): DavResult<Unit> {
        begin("updateCalendar", calendarHref)?.let { return it }
        val calendar = calendarList[calendarHref] ?: return DavResult.Failed(RemoteFailure.NotFound)
        displayName?.let { calendar.displayName = it }
        colorRgb?.let { calendar.color = it }
        return DavResult.Ok(Unit)
    }

    override suspend fun deleteCalendar(calendarHref: String): DavResult<DeleteOutcome> {
        begin("deleteCalendar", calendarHref)?.let { return it }
        return DavResult.Ok(if (calendarList.remove(calendarHref) != null) DeleteOutcome.Deleted else DeleteOutcome.NotFound)
    }

    // ---- sharing and subscriptions (FR-01, FR-02, FR-04, FR-05) ----

    /** A subscription with the cached events of the server (FR-04). */
    fun subscription(name: String, display: String, source: String = "https://ics.example.org/$name.ics"): FakeCalendar {
        val calendar = calendar(name, display)
        calendar.subscriptionSource = source
        calendar.rights = RemoteRights.NONE
        calendar.syncAlwaysEmpty = true
        return calendar
    }

    /** Shares per calendar href, by principal (FR-02). */
    val sharesOf = LinkedHashMap<String, LinkedHashMap<String, RemoteShare>>()

    /** Principals the server knows; a share for any other principal is skipped silently (200 anyway). */
    val knownPrincipals = mutableSetOf<String>()

    /** What the principal search finds; filtered by name or e-mail containing the term. */
    val principals = mutableListOf<PrincipalMatch>()

    override suspend fun subscriptionCalendar(subscriptionHref: String): DavResult<RemoteCalendar?> {
        begin("subscriptionCalendar", subscriptionHref)?.let { return it }
        val calendar = calendarList[subscriptionHref] ?: return DavResult.Failed(RemoteFailure.NotFound)
        return DavResult.Ok(if (calendar.cacheServed) calendar.remote(RemoteRights.NONE) else null)
    }

    override suspend fun createSubscription(subscriptionHref: String, displayName: String, colorRgb: Int, source: String): DavResult<MkcalendarOutcome> {
        begin("createSubscription", subscriptionHref)?.let { return it }
        if (subscriptionHref in calendarList || subscriptionHref in reservedHrefs) return DavResult.Ok(MkcalendarOutcome.NameTaken)
        val created = FakeCalendar(subscriptionHref, displayName)
        created.color = colorRgb
        created.subscriptionSource = source
        created.rights = RemoteRights.NONE
        calendarList[subscriptionHref] = created
        return DavResult.Ok(MkcalendarOutcome.Created)
    }

    override suspend fun shares(calendarHref: String): DavResult<List<RemoteShare>> {
        begin("shares", calendarHref)?.let { return it }
        if (calendarHref !in calendarList) return DavResult.Failed(RemoteFailure.NotFound)
        return DavResult.Ok(sharesOf[calendarHref]?.values?.toList().orEmpty())
    }

    override suspend fun updateShares(calendarHref: String, set: List<ShareSet>, remove: List<String>): DavResult<Unit> {
        begin("updateShares", calendarHref)?.let { return it }
        calls += "shareBody:" + set.joinToString(",") { "${it.principal}=${if (it.readWrite) "rw" else "r"}" } + "|" + remove.joinToString(",")
        val map = sharesOf.getOrPut(calendarHref) { LinkedHashMap() }
        for (s in set) {
            if (s.principal !in knownPrincipals) continue
            val name = principals.firstOrNull { it.principal == s.principal }?.displayName
            map[s.principal] = RemoteShare(s.principal, name, s.readWrite)
        }
        remove.forEach { map.remove(it) }
        return DavResult.Ok(Unit)
    }

    override suspend fun searchPrincipals(term: String): DavResult<List<PrincipalMatch>> {
        begin("searchPrincipals")?.let { return it }
        calls += "term:$term"
        val t = term.lowercase()
        return DavResult.Ok(principals.filter { (it.displayName?.lowercase()?.contains(t) == true) || (it.email?.lowercase()?.contains(t) == true) })
    }

    companion object {
        fun etagOf(bytes: ByteArray): String =
            "\"" + MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) } + "\""
    }
}
