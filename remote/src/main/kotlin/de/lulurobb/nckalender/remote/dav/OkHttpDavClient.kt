package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.objectOrNull
import de.lulurobb.nckalender.remote.http.perform
import de.lulurobb.nckalender.remote.http.readJsonObject
import de.lulurobb.nckalender.remote.xml.DavNs
import de.lulurobb.nckalender.remote.xml.DavResponse
import de.lulurobb.nckalender.remote.xml.Multistatus
import de.lulurobb.nckalender.remote.xml.MultistatusReader
import de.lulurobb.nckalender.remote.xml.TooLargeException
import de.lulurobb.nckalender.remote.xml.XmlElement
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.xmlpull.v1.XmlPullParserException
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException

/** Carries a [RemoteFailure] out of a parser callback or a helper. No message, no stack trace, no content (SE-02). */
internal class DavAbort(val failure: RemoteFailure) : RuntimeException(null, null, false, false)

/**
 * OkHttp implementation of [DavClient]. Built by `RemoteApiFactory.davClient` with a client that carries Basic
 * authentication for the account's server. Redirects are never followed (7.12): they give `Protocol(UNEXPECTED_REDIRECT)`.
 *
 * Requests run one after the other (7.1), the caller sees to that. Nothing of an answer body ends up in a failure (SE-02).
 * Memory: answers are read one `DAV:response` at a time with the limits of [MultistatusReader] (worst case about 40 MB for
 * one answer), single objects are read up to [DavClient.MAX_OBJECT_BYTES].
 */
internal class OkHttpDavClient(
    private val client: OkHttpClient,
    base: HttpUrl,
    private val xml: XmlParserFactory,
) : DavClient {

    /** Scheme, host and port of the account; hrefs from the server are paths from the server root. */
    private val origin: HttpUrl = base.newBuilder().encodedPath("/").query(null).fragment(null).build()
    private val davRoot: HttpUrl = base.newBuilder().query(null).fragment(null).addPathSegments("remote.php/dav/").build()

    private val activityUrl: HttpUrl =
        base.newBuilder().query(null).fragment(null).addPathSegments("ocs/v2.php/apps/activity/api/v2/activity/calendar").build()

    /** Canonical href, or a [DavAbort] with `Protocol(INVALID_HREF)` for a dot segment. */
    private fun canon(href: String): String =
        HrefNormalizer.normalizeOrNull(href) ?: throw DavAbort(RemoteFailure.Protocol(ProtocolIssue.INVALID_HREF))

    private fun urlOf(href: String): HttpUrl = origin.newBuilder().encodedPath(canon(href)).build()

    /** The canonical href without trailing slash, to compare collections. */
    private fun key(href: String): String = HrefNormalizer.withoutTrailingSlash(canon(href))

    private fun failed(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))

    private inline fun <T> guarded(block: () -> DavResult<T>): DavResult<T> =
        try {
            block()
        } catch (abort: DavAbort) {
            DavResult.Failed(abort.failure)
        }

    // ---- discovery ----

    override suspend fun currentUserPrincipal(): DavResult<String> = guarded {
        propfind(davRoot, 0, DavRequests.currentUserPrincipal) { ms ->
            val href = ms.responses.firstNotNullOfOrNull { it.property(DavNs.DAV, "current-user-principal")?.hrefText }
                ?: return@propfind failed(ProtocolIssue.MISSING_FIELD)
            DavResult.Ok(HrefNormalizer.asCollection(canon(href)))
        }
    }

    override suspend fun principal(principalHref: String): DavResult<PrincipalInfo> = guarded {
        propfind(urlOf(principalHref), 0, DavRequests.principal) { ms ->
            val home = ms.responses.firstNotNullOfOrNull { it.property(DavNs.CALDAV, "calendar-home-set")?.hrefText }
                ?: return@propfind failed(ProtocolIssue.MISSING_FIELD)
            val first = ms.responses.firstOrNull { it.propstats.any { p -> p.ok } }
            val addresses = first?.property(DavNs.CALDAV, "calendar-user-address-set")
                ?.children(DavNs.DAV, "href")
                ?.mapNotNull { it.trimmedText?.lowercase() }
                ?.filter { it.startsWith("mailto:") }
                ?.distinct()
                .orEmpty()
            DavResult.Ok(
                PrincipalInfo(
                    homeHref = HrefNormalizer.asCollection(canon(home)),
                    displayName = first?.property(DavNs.DAV, "displayname")?.trimmedText,
                    defaultCalendarHref = first?.property(DavNs.CALDAV, "schedule-default-calendar-URL")
                        ?.hrefText?.let { HrefNormalizer.asCollection(canon(it)) },
                    userAddresses = addresses,
                ),
            )
        }
    }

    override suspend fun calendars(homeHref: String): DavResult<CalendarListing> = guarded {
        val home = key(homeHref)
        propfind(urlOf(homeHref), 1, DavRequests.calendarList, webcal = false) { ms ->
            var homeIncluded = false
            var serverError = false
            var unreadable = false
            val calendars = ArrayList<RemoteCalendar>()
            val subscriptions = ArrayList<RemoteSubscription>()
            for (response in ms.responses) {
                if (response.hasServerError) serverError = true
                val href = canon(response.href)
                when {
                    HrefNormalizer.withoutTrailingSlash(href) == home ->
                        homeIncluded = response.status?.let { it in 200..299 } ?: response.propstats.any { it.ok }
                    response.isNotFound -> Unit // gone
                    response.status != null && response.status !in 200..299 -> unreadable = true
                    response.property(DavNs.DAV, "resourcetype") == null -> unreadable = true
                    CalendarParsing.isCalendar(response) -> calendars += CalendarParsing.calendar(response, href)
                    CalendarParsing.isSubscription(response) -> subscriptions += CalendarParsing.subscription(response, href)
                }
            }
            DavResult.Ok(CalendarListing(calendars, homeIncluded, serverError, unreadable, subscriptions))
        }
    }

    override suspend fun calendarRights(calendarHref: String): DavResult<RemoteRights> = guarded {
        propfind(urlOf(calendarHref), 0, DavRequests.rights) { ms ->
            val response = ms.responses.firstOrNull() ?: return@propfind failed(ProtocolIssue.MISSING_FIELD)
            if (response.isNotFound) return@propfind DavResult.Failed(RemoteFailure.NotFound)
            DavResult.Ok(CalendarParsing.rights(CalendarParsing.privileges(response), CalendarParsing.readOnlyFlag(response)))
        }
    }

    // ---- sync ----

    /** What one entry of a sync-collection or calendar-query answer means. Throws [DavAbort] for a broken entry. */
    private sealed interface Entry {
        class Gone(val href: String) : Entry
        class Changed(val item: HrefEtag) : Entry
        data object Skip : Entry
    }

    /**
     * A deletion is a response-level 404 and nothing else. Every other entry needs a 2xx propstat with an ETag, else the
     * call fails: a gap must never turn into a deletion or into a silently skipped change (M3). Every href must lie
     * under the collection.
     */
    private fun classifyEntry(r: DavResponse, collection: String): Entry {
        if (r.status == 507 || r.propstats.any { it.status == 507 }) throw DavAbort(RemoteFailure.Protocol(ProtocolIssue.TRUNCATED))
        val href = canon(r.href)
        if (HrefNormalizer.withoutTrailingSlash(href) == collection) return Entry.Skip
        if (!href.startsWith("$collection/")) throw DavAbort(RemoteFailure.Protocol(ProtocolIssue.FOREIGN_HREF))
        if (r.status == 404) return Entry.Gone(href)
        if (r.hasServerError) {
            val status = r.status?.takeIf { it >= 500 } ?: r.propstats.first { it.status >= 500 }.status
            throw DavAbort(RemoteFailure.ServerError(status))
        }
        val etag = r.property(DavNs.DAV, "getetag")?.trimmedText
            ?: throw DavAbort(RemoteFailure.Protocol(ProtocolIssue.MISSING_FIELD))
        return Entry.Changed(HrefEtag(href, etag))
    }

    override suspend fun syncCollection(calendarHref: String, syncToken: String?): DavResult<SyncDelta> = guarded {
        val collection = key(calendarHref)
        val request = xmlRequest(urlOf(calendarHref), "REPORT", 0, DavRequests.syncCollection(syncToken))
        client.perform(request) { response ->
            if (response.code != 207) return@perform reportFailure(response)
            val changed = ArrayList<HrefEtag>()
            val deleted = ArrayList<String>()
            val read = streamMultistatus(response) { r ->
                when (val entry = classifyEntry(r, collection)) {
                    is Entry.Changed -> changed += entry.item
                    is Entry.Gone -> deleted += entry.href
                    Entry.Skip -> Unit
                }
            }
            when (read) {
                is DavResult.Failed -> read
                is DavResult.Ok -> read.value?.let { DavResult.Ok(SyncDelta(changed, deleted, it)) }
                    ?: failed(ProtocolIssue.MISSING_FIELD)
            }
        }
    }

    override suspend fun objectEtags(calendarHref: String): DavResult<List<HrefEtag>> = guarded {
        val collection = key(calendarHref)
        val request = xmlRequest(urlOf(calendarHref), "REPORT", 1, DavRequests.calendarQueryEtags)
        client.perform(request) { response ->
            if (response.code != 207) return@perform reportFailure(response)
            val list = ArrayList<HrefEtag>()
            val read = streamMultistatus(response) { r ->
                when (val entry = classifyEntry(r, collection)) {
                    is Entry.Changed -> list += entry.item
                    is Entry.Gone, Entry.Skip -> Unit
                }
            }
            when (read) {
                is DavResult.Failed -> read
                is DavResult.Ok -> DavResult.Ok(list)
            }
        }
    }

    // ---- multiget ----

    /** Answer of one multiget request: entries that are settled, and hrefs whose data must be fetched with GET. */
    private class BatchAnswer(val entries: Map<String, MultigetEntry>, val refetch: List<String>)

    /** Run state of one [multiget] call. */
    private class FetchState {
        val out = LinkedHashMap<String, MultigetEntry>()
        var singlesLeft = DavClient.MAX_SINGLE_FETCHES
    }

    override suspend fun multiget(calendarHref: String, hrefs: List<String>): DavResult<List<MultigetEntry>> = guarded {
        val collection = key(calendarHref)
        val wanted = LinkedHashSet<String>()
        for (href in hrefs) {
            val normalized = canon(href)
            if (!normalized.startsWith("$collection/") || normalized.endsWith("/")) return@guarded failed(ProtocolIssue.INVALID_REQUEST)
            wanted += normalized
        }
        val state = FetchState()
        for (batch in wanted.chunked(DavClient.MULTIGET_BATCH)) {
            fetchBatch(calendarHref, batch, state)?.let { return@guarded DavResult.Failed(it) }
        }
        DavResult.Ok(wanted.map { state.out[it] ?: MultigetEntry.Unknown(it) })
    }

    /** Returns a run-level failure, or null when every href of [batch] has been dealt with. */
    private suspend fun fetchBatch(calendarHref: String, batch: List<String>, state: FetchState): RemoteFailure? {
        when (val answer = multigetRequest(calendarHref, batch)) {
            is DavResult.Failed -> {
                if (!answer.failure.isDocumentProblem()) return answer.failure
                if (batch.size == 1) return fetchSingle(batch[0], state)
                val middle = batch.size / 2
                fetchBatch(calendarHref, batch.subList(0, middle), state)?.let { return it }
                return fetchBatch(calendarHref, batch.subList(middle, batch.size), state)
            }
            is DavResult.Ok -> {
                state.out += answer.value.entries
                for (href in answer.value.refetch) {
                    if (state.singlesLeft > 0) {
                        state.singlesLeft--
                        fetchSingle(href, state)?.let { return it }
                    } else {
                        state.out[href] = MultigetEntry.Failed(href, RemoteFailure.Protocol(ProtocolIssue.ENCODING))
                    }
                }
                for (href in batch) {
                    if (href in state.out || href in answer.value.refetch) continue
                    // No entry in the answer: ask for this object alone, within the limit. Else it stays Unknown.
                    if (state.singlesLeft <= 0) continue
                    state.singlesLeft--
                    fetchSingle(href, state)?.let { return it }
                }
                return null
            }
        }
    }

    /** One object through GET. A document problem fails this object only, any other failure the whole call. */
    private suspend fun fetchSingle(href: String, state: FetchState): RemoteFailure? {
        when (val fetched = get(href)) {
            is DavResult.Ok -> {
                val value = fetched.value
                state.out[href] = if (value == null) MultigetEntry.NotFound(href) else MultigetEntry.Found(value)
                return null
            }
            is DavResult.Failed -> {
                if (!fetched.failure.isDocumentProblem()) return fetched.failure
                state.out[href] = MultigetEntry.Failed(href, fetched.failure)
                return null
            }
        }
    }

    private suspend fun multigetRequest(calendarHref: String, batch: List<String>): DavResult<BatchAnswer> = guarded {
        val wanted = batch.toSet()
        val request = xmlRequest(urlOf(calendarHref), "REPORT", 1, DavRequests.multiget(batch))
        client.perform(request) { response ->
            if (response.code != 207) return@perform reportFailure(response)
            val entries = HashMap<String, MultigetEntry>()
            val refetch = ArrayList<String>()
            val read = streamMultistatus(response) { r ->
                if (r.status == 507 || r.propstats.any { it.status == 507 }) {
                    throw DavAbort(RemoteFailure.Protocol(ProtocolIssue.TRUNCATED))
                }
                val href = canon(r.href)
                if (href !in wanted) throw DavAbort(RemoteFailure.Protocol(ProtocolIssue.FOREIGN_HREF))
                if (r.status == 404) {
                    entries[href] = MultigetEntry.NotFound(href)
                    return@streamMultistatus
                }
                if (r.hasServerError) {
                    val status = r.status?.takeIf { it >= 500 } ?: r.propstats.first { it.status >= 500 }.status
                    throw DavAbort(RemoteFailure.ServerError(status))
                }
                val data = r.property(DavNs.CALDAV, "calendar-data")
                    ?: throw DavAbort(RemoteFailure.Protocol(ProtocolIssue.MISSING_FIELD))
                val text = data.text
                if (text.indexOf('\uFFFD') >= 0) {
                    // A character that was split by a fold is gone for good in the decoded text: GET gives the raw bytes.
                    refetch += href
                } else {
                    val etag = r.property(DavNs.DAV, "getetag")?.trimmedText
                    entries[href] = MultigetEntry.Found(FetchedObject(href, etag, text.toByteArray(Charsets.UTF_8)))
                }
            }
            when (read) {
                is DavResult.Failed -> read
                is DavResult.Ok -> DavResult.Ok(BatchAnswer(entries, refetch))
            }
        }
    }

    // ---- GET ----

    /**
     * One object through GET. The request asks for `Accept-Encoding: identity`: a reverse proxy that compresses the answer
     * also puts a suffix on the ETag header (`"abc-gzip"`), which [EtagRules.usableHeader] rightly refuses and which the
     * server would answer with 412. Uncompressed, the header carries the real ETag. An explicit Accept-Encoding switches
     * off OkHttp's own decompression, so a server that compresses anyway is handled here (gzip) or refused (anything else).
     *
     * No PROPFIND fallback for an unusable header: the ETag of a second request is not the ETag of the bytes read here
     * (an edit in between would pair new ETag and old content and hide the change for good). Null makes the caller reload.
     */
    override suspend fun get(href: String): DavResult<FetchedObject?> = guarded {
        val normalized = canon(href)
        val request = Request.Builder().url(urlOf(normalized)).get().header("Accept", "text/calendar")
            .header("Accept-Encoding", "identity")
            .header(DavClient.WEBCAL_CACHING_HEADER, "On").build()
        client.perform(request) { response ->
            // All Content-Encoding lines joined: a list of codings ("gzip, br") or a repeated header never counts as plain gzip.
            val encoding = response.headers("Content-Encoding").joinToString(",").trim().lowercase().ifEmpty { null }
            val gzip = encoding == "gzip" || encoding == "x-gzip"
            when {
                response.code == 404 -> DavResult.Ok(null)
                response.code != 200 -> DavResult.Failed(
                    if (response.isSuccessful) RemoteFailure.Protocol(ProtocolIssue.UNREADABLE) else failureOf(response),
                )
                response.body.contentLength() > DavClient.MAX_OBJECT_BYTES -> failed(ProtocolIssue.TOO_LARGE)
                encoding != null && encoding != "identity" && !gzip -> failed(ProtocolIssue.ENCODING)
                else -> {
                    val body = if (gzip) {
                        // Network first: the compressed bytes are read on their own, so an IOException (a dropped connection, a
                        // timeout) keeps its normal classification and is never taken for a format problem.
                        val packed = response.body.byteStream().readNBytes((DavClient.MAX_OBJECT_BYTES + 1).toInt())
                        if (packed.size > DavClient.MAX_OBJECT_BYTES) {
                            return@perform failed(ProtocolIssue.TOO_LARGE)
                        }
                        // Then the format, from memory: an empty, corrupt or truncated body is a document problem of this
                        // object, not a connection problem (an IOException would be classified as offline for every run).
                        try {
                            GZIPInputStream(ByteArrayInputStream(packed)).use { it.readNBytes((DavClient.MAX_OBJECT_BYTES + 1).toInt()) }
                        } catch (_: ZipException) {
                            null
                        } catch (_: EOFException) {
                            null
                        }
                    } else {
                        response.peekBody(DavClient.MAX_OBJECT_BYTES + 1).bytes()
                    }
                    if (body == null) {
                        failed(ProtocolIssue.ENCODING)
                    } else if (body.size > DavClient.MAX_OBJECT_BYTES) {
                        failed(ProtocolIssue.TOO_LARGE)
                    } else {
                        DavResult.Ok(FetchedObject(normalized, EtagRules.usableHeader(response.header("ETag")), body))
                    }
                }
            }
        }
    }

    // ---- write ----

    override suspend fun put(
        href: String,
        ics: String,
        precondition: Precondition,
        suppressScheduling: Boolean,
    ): DavResult<PutOutcome> = guarded {
        val matchHeader = when (precondition) {
            Precondition.CreateOnly -> "If-None-Match" to "*"
            is Precondition.IfMatch -> {
                if (!EtagRules.sendable(precondition.etag)) return@guarded unsendableEtag()
                "If-Match" to precondition.etag
            }
        }
        val builder = Request.Builder()
            .url(urlOf(href))
            .put(ics.toRequestBody(CALENDAR))
            .header(matchHeader.first, matchHeader.second)
        if (suppressScheduling) builder.header("x-nc-scheduling", "false")
        client.perform(builder.build()) { response ->
            when {
                response.isSuccessful -> DavResult.Ok(PutOutcome.Stored(EtagRules.usableHeader(response.header("ETag"))))
                response.code == 412 -> DavResult.Ok(PutOutcome.PreconditionFailed)
                response.code == 409 -> uidConflict(response)?.let { DavResult.Ok(it) } ?: DavResult.Failed(RemoteFailure.Rejected(409))
                else -> DavResult.Failed(failureOf(response))
            }
        }
    }

    override suspend fun delete(href: String, etag: String): DavResult<DeleteOutcome> = guarded {
        if (!EtagRules.sendable(etag)) return@guarded unsendableEtag()
        val request = Request.Builder().url(urlOf(href)).delete().header("If-Match", etag).build()
        client.perform(request) { response ->
            when {
                response.code == 404 -> DavResult.Ok(DeleteOutcome.NotFound)
                response.code == 412 -> DavResult.Ok(DeleteOutcome.PreconditionFailed)
                response.isSuccessful -> DavResult.Ok(DeleteOutcome.Deleted)
                else -> DavResult.Failed(failureOf(response))
            }
        }
    }

    // ---- calendar management (KA-04, KA-05, KA-08) ----

    /**
     * A calendar collection href: canonical, with trailing slash, exactly `<...>/remote.php/dav/calendars/<user>/<calendar>/`.
     * The home itself, objects and anything else are refused, so a wrong argument can never delete the calendar home.
     */
    private fun collectionHref(href: String): String? {
        val normalized = canon(href)
        if (!normalized.endsWith("/")) return null
        val rest = normalized.substringAfter(CALENDARS_ROOT, missingDelimiterValue = "")
        val segments = rest.trimEnd('/').split('/')
        return normalized.takeIf { rest.isNotEmpty() && segments.size == 2 && segments.all { it.isNotEmpty() } }
    }

    override suspend fun createCalendar(calendarHref: String, displayName: String, colorRgb: Int): DavResult<MkcalendarOutcome> = guarded {
        val href = collectionHref(calendarHref) ?: return@guarded failed(ProtocolIssue.INVALID_REQUEST)
        val request = Request.Builder().url(urlOf(href))
            .method("MKCALENDAR", DavRequests.mkcalendar(displayName, colorRgb).toRequestBody(XML))
            .header("Accept", "application/xml")
            .build()
        client.perform(request) { response ->
            when {
                response.isSuccessful -> DavResult.Ok(MkcalendarOutcome.Created)
                response.code == 405 || response.code == 409 -> DavResult.Ok(MkcalendarOutcome.NameTaken)
                else -> DavResult.Failed(failureOf(response))
            }
        }
    }

    override suspend fun updateCalendar(calendarHref: String, displayName: String?, colorRgb: Int?): DavResult<Unit> = guarded {
        val href = collectionHref(calendarHref) ?: return@guarded failed(ProtocolIssue.INVALID_REQUEST)
        if (displayName == null && colorRgb == null) return@guarded failed(ProtocolIssue.INVALID_REQUEST)
        val request = Request.Builder().url(urlOf(href))
            .method("PROPPATCH", DavRequests.proppatchCalendar(displayName, colorRgb).toRequestBody(XML))
            .header("Accept", "application/xml")
            .build()
        client.perform(request) { response ->
            when {
                response.code == 207 -> {
                    val statuses = ArrayList<Int>()
                    when (val read = streamMultistatus(response) { r -> statuses += r.propstats.map { it.status }; r.status?.let { statuses += it } }) {
                        is DavResult.Failed -> read
                        is DavResult.Ok -> proppatchResult(statuses)
                    }
                }
                response.isSuccessful -> DavResult.Ok(Unit)
                else -> DavResult.Failed(failureOf(response))
            }
        }
    }

    /** All statuses 2xx: done. A 403 anywhere: Forbidden. Else the first failed status. An answer without any status is unreadable. */
    private fun proppatchResult(statuses: List<Int>): DavResult<Unit> {
        if (statuses.isEmpty()) return failed(ProtocolIssue.MISSING_FIELD)
        if (statuses.all { it in 200..299 }) return DavResult.Ok(Unit)
        if (403 in statuses) return DavResult.Failed(RemoteFailure.Forbidden)
        // 424 (failed dependency) only says "not done because of another property"; report the cause if there is one.
        val bad = statuses.firstOrNull { it !in 200..299 && it != 424 } ?: 424
        if (bad == 0) return failed(ProtocolIssue.UNREADABLE)
        return DavResult.Failed(if (bad >= 500) RemoteFailure.ServerError(bad) else RemoteFailure.Rejected(bad))
    }

    override suspend fun deleteCalendar(calendarHref: String): DavResult<DeleteOutcome> = guarded {
        val href = collectionHref(calendarHref) ?: return@guarded failed(ProtocolIssue.INVALID_REQUEST)
        val request = Request.Builder().url(urlOf(href)).delete().build()
        client.perform(request) { response ->
            when {
                response.code == 404 -> DavResult.Ok(DeleteOutcome.NotFound)
                response.isSuccessful -> DavResult.Ok(DeleteOutcome.Deleted)
                else -> DavResult.Failed(failureOf(response))
            }
        }
    }

    override suspend fun calendarActivity(limit: Int): DavResult<List<ActivityEntry>> = guarded {
        val url = activityUrl.newBuilder()
            .addQueryParameter("limit", limit.coerceIn(1, 200).toString())
            .addQueryParameter("sort", "desc")
            .addQueryParameter("format", "json")
            .build()
        val request = Request.Builder().url(url).get().header("OCS-APIRequest", "true").header("Accept", "application/json").build()
        client.perform(request) { response ->
            when {
                response.code == 204 || response.code == 304 -> DavResult.Ok(emptyList())
                !response.isSuccessful -> DavResult.Failed(failureOf(response))
                else -> {
                    val data = response.readJsonObject()?.objectOrNull("ocs")?.get("data")
                    val list = when (data) {
                        is JsonArray -> data
                        is JsonObject -> data["activities"] as? JsonArray
                        else -> null
                    }
                    if (list == null) failed(ProtocolIssue.UNREADABLE) else DavResult.Ok(list.mapNotNull(ActivityEntry::parse))
                }
            }
        }
    }

    // ---- sharing and subscriptions (FR-01, FR-02, FR-04, FR-05) ----

    override suspend fun shares(calendarHref: String): DavResult<List<RemoteShare>> = guarded {
        val href = collectionHref(calendarHref) ?: return@guarded failed(ProtocolIssue.INVALID_REQUEST)
        propfind(urlOf(href), 0, DavRequests.invite) { ms ->
            val response = ms.responses.firstOrNull() ?: return@propfind failed(ProtocolIssue.MISSING_FIELD)
            if (response.isNotFound) return@propfind DavResult.Failed(RemoteFailure.NotFound)
            DavResult.Ok(CalendarParsing.shares(response.property(DavNs.OC, "invite")))
        }
    }

    override suspend fun updateShares(calendarHref: String, set: List<ShareSet>, remove: List<String>): DavResult<Unit> = guarded {
        val href = collectionHref(calendarHref) ?: return@guarded failed(ProtocolIssue.INVALID_REQUEST)
        val count = set.size + remove.size
        val principals = set.map { it.principal } + remove
        if (count == 0 || count > DavClient.MAX_SHARE_CHANGES || principals.any { !it.startsWith(SharePrincipal.PREFIX) || it.any(Char::isISOControl) }) {
            return@guarded failed(ProtocolIssue.INVALID_REQUEST)
        }
        val request = Request.Builder().url(urlOf(href))
            .post(DavRequests.share(set, remove).toRequestBody(XML))
            .header("Accept", "application/xml")
            .build()
        client.perform(request) { response ->
            if (response.isSuccessful) DavResult.Ok(Unit) else DavResult.Failed(failureOf(response))
        }
    }

    override suspend fun searchPrincipals(term: String): DavResult<List<PrincipalMatch>> = guarded {
        val text = term.filter { !it.isISOControl() }.trim()
        if (text.isEmpty()) return@guarded failed(ProtocolIssue.INVALID_REQUEST)
        val request = xmlRequest(davRoot, "REPORT", 0, DavRequests.principalSearch(text), webcal = false)
        client.perform(request) { response ->
            if (response.code != 207) return@perform reportFailure(response)
            val found = LinkedHashMap<String, PrincipalMatch>()
            val read = streamMultistatus(response) { r ->
                if (r.status != null && r.status !in 200..299) return@streamMultistatus
                val principal = SharePrincipal.ofHref(r.href) ?: return@streamMultistatus
                val type = SharePrincipal.typeOf(principal) ?: return@streamMultistatus
                found.getOrPut(principal) {
                    PrincipalMatch(
                        principal = principal,
                        displayName = r.property(DavNs.DAV, "displayname")?.trimmedText,
                        type = type,
                        email = r.property(DavNs.SABRE, "email-address")?.trimmedText,
                    )
                }
            }
            when (read) {
                is DavResult.Failed -> read
                is DavResult.Ok -> DavResult.Ok(found.values.toList())
            }
        }
    }

    override suspend fun subscriptionCalendar(subscriptionHref: String): DavResult<RemoteCalendar?> = guarded {
        val href = collectionHref(subscriptionHref) ?: return@guarded failed(ProtocolIssue.INVALID_REQUEST)
        propfind(urlOf(href), 0, DavRequests.calendarList, webcal = true) { ms ->
            val wanted = key(href)
            val response = ms.responses.firstOrNull { key(it.href) == wanted } ?: return@propfind failed(ProtocolIssue.MISSING_FIELD)
            when {
                response.isNotFound -> DavResult.Failed(RemoteFailure.NotFound)
                CalendarParsing.isCalendar(response) -> DavResult.Ok(CalendarParsing.calendar(response, canon(response.href)))
                else -> DavResult.Ok(null)
            }
        }
    }

    override suspend fun createSubscription(
        subscriptionHref: String,
        displayName: String,
        colorRgb: Int,
        source: String,
    ): DavResult<MkcalendarOutcome> = guarded {
        val href = collectionHref(subscriptionHref) ?: return@guarded failed(ProtocolIssue.INVALID_REQUEST)
        if (source.isBlank() || source.any(Char::isISOControl)) return@guarded failed(ProtocolIssue.INVALID_REQUEST)
        val request = Request.Builder().url(urlOf(href))
            .method("MKCOL", DavRequests.mkcolSubscription(displayName, colorRgb, source).toRequestBody(XML))
            .header("Accept", "application/xml")
            .build()
        client.perform(request) { response ->
            when {
                response.isSuccessful -> DavResult.Ok(MkcalendarOutcome.Created)
                response.code == 405 || response.code == 409 -> DavResult.Ok(MkcalendarOutcome.NameTaken)
                else -> DavResult.Failed(failureOf(response))
            }
        }
    }

    /** A stored ETag that cannot go into a header: this one object cannot be written, the run goes on (per-object failure). */
    private fun unsendableEtag() = DavResult.Failed(RemoteFailure.Rejected(400))

    // ---- helpers ----

    /**
     * An XML request. [webcal] adds the webcal caching header (FR-04): every read may address a subscription, only the home
     * listing must go without it (there a subscription would look like a plain calendar).
     */
    private fun xmlRequest(url: HttpUrl, method: String, depth: Int, body: String, webcal: Boolean = true): Request {
        val builder = Request.Builder().url(url).method(method, body.toRequestBody(XML)).header("Depth", depth.toString())
            .header("Accept", "application/xml")
        if (webcal) builder.header(DavClient.WEBCAL_CACHING_HEADER, "On")
        return builder.build()
    }

    private suspend fun <T> propfind(
        url: HttpUrl,
        depth: Int,
        body: String,
        webcal: Boolean = true,
        onOk: (Multistatus) -> DavResult<T>,
    ): DavResult<T> =
        client.perform(xmlRequest(url, "PROPFIND", depth, body, webcal)) { response ->
            if (response.code != 207) {
                DavResult.Failed(if (response.isSuccessful) RemoteFailure.Protocol(ProtocolIssue.UNREADABLE) else failureOf(response))
            } else {
                val all = ArrayList<DavResponse>()
                when (val read = streamMultistatus(response) { all += it }) {
                    is DavResult.Failed -> read
                    is DavResult.Ok -> onOk(Multistatus(all, read.value))
                }
            }
        }

    /**
     * Feeds the responses of a 207 body to [sink] one by one and returns the `DAV:sync-token` (or null). A [DavAbort] from
     * the sink is the failure of the call. Unreadable or incomplete XML is `UNREADABLE`, limits give `TOO_LARGE`.
     * I/O errors propagate and are classified by [perform].
     */
    private fun streamMultistatus(response: Response, sink: (DavResponse) -> Unit): DavResult<String?> = try {
        DavResult.Ok(MultistatusReader.read(xml.newParser(), LimitedInputStream(response.body.byteStream(), MAX_XML_BYTES), sink))
    } catch (abort: DavAbort) {
        DavResult.Failed(abort.failure)
    } catch (_: AnswerTooLargeException) {
        failed(ProtocolIssue.TOO_LARGE)
    } catch (_: TooLargeException) {
        failed(ProtocolIssue.TOO_LARGE)
    } catch (_: XmlPullParserException) {
        failed(ProtocolIssue.UNREADABLE)
    } catch (_: RuntimeException) {
        failed(ProtocolIssue.UNREADABLE)
    }

    /** The XML error body of a failed answer (small), or null if there is none or it is unreadable. */
    private fun readError(response: Response): XmlElement? = try {
        MultistatusReader.readRoot(xml.newParser(), response.peekBody(MAX_ERROR_BYTES).byteStream())
    } catch (_: XmlPullParserException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    /**
     * Failure of a REPORT that did not answer 207. 501 and 405 and `supported-report` in the body of any 4xx or 5xx answer
     * mean the report is unsupported; 403 with `valid-sync-token` is a stale token; a top-level 507 means "answer too large"
     * and is treated like a truncated answer. The rest is classified by status.
     */
    private fun reportFailure(response: Response): DavResult.Failed {
        val code = response.code
        if (code == 501 || code == 405) return failed(ProtocolIssue.UNSUPPORTED_REPORT)
        if (code == 507) return failed(ProtocolIssue.TRUNCATED)
        if (code >= 400) {
            val error = readError(response)
            if (error != null && error.descendants("supported-report").isNotEmpty()) return failed(ProtocolIssue.UNSUPPORTED_REPORT)
            if (code == 403 && error != null && error.descendants("valid-sync-token").isNotEmpty()) {
                return DavResult.Failed(RemoteFailure.InvalidSyncToken)
            }
        }
        return DavResult.Failed(if (response.isSuccessful) RemoteFailure.Protocol(ProtocolIssue.UNREADABLE) else failureOf(response))
    }

    /** 409 body with `no-uid-conflict` (and the address of the existing object), else null. */
    private fun uidConflict(response: Response): PutOutcome.UidConflict? {
        val error = readError(response) ?: return null
        val conflict = error.descendants("no-uid-conflict").firstOrNull() ?: return null
        val href = conflict.descendants("href").firstOrNull()?.trimmedText?.let(HrefNormalizer::normalizeOrNull)
        return PutOutcome.UidConflict(href)
    }

    /** A problem with the document of an answer, as opposed to a problem with the run: halving the batch may isolate it. */
    private fun RemoteFailure.isDocumentProblem(): Boolean = this is RemoteFailure.Protocol && issue in documentIssues

    private companion object {
        val XML = "application/xml; charset=utf-8".toMediaType()
        val CALENDAR = "text/calendar; charset=utf-8".toMediaType()
        const val MAX_XML_BYTES = 32L * 1024 * 1024
        const val MAX_ERROR_BYTES = 64L * 1024
        const val CALENDARS_ROOT = "/remote.php/dav/calendars/"
        val documentIssues = setOf(
            ProtocolIssue.UNREADABLE, ProtocolIssue.TOO_LARGE, ProtocolIssue.MISSING_FIELD, ProtocolIssue.TRUNCATED,
            ProtocolIssue.FOREIGN_HREF, ProtocolIssue.INVALID_HREF, ProtocolIssue.MALFORMED_EXCHANGE, ProtocolIssue.ENCODING,
        )
    }
}
