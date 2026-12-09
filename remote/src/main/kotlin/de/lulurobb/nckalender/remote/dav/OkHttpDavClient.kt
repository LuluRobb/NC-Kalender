package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.perform
import de.lulurobb.nckalender.remote.xml.DavNs
import de.lulurobb.nckalender.remote.xml.DavResponse
import de.lulurobb.nckalender.remote.xml.Multistatus
import de.lulurobb.nckalender.remote.xml.MultistatusReader
import de.lulurobb.nckalender.remote.xml.XmlElement
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import de.lulurobb.nckalender.remote.xml.readRootElement
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.xmlpull.v1.XmlPullParserException

/**
 * OkHttp implementation of [DavClient]. Built by `RemoteApiFactory.davClient` with a client that carries Basic
 * authentication for the account's server. Redirects are never followed (7.12): they give `Protocol(UNEXPECTED_REDIRECT)`.
 *
 * Requests run one after the other (7.1), the caller sees to that. Nothing of an answer body ends up in a failure (SE-02).
 */
internal class OkHttpDavClient(
    private val client: OkHttpClient,
    base: HttpUrl,
    private val xml: XmlParserFactory,
) : DavClient {

    /** Scheme, host and port of the account; hrefs from the server are paths from the server root. */
    private val origin: HttpUrl = base.newBuilder().encodedPath("/").query(null).fragment(null).build()
    private val davRoot: HttpUrl = base.newBuilder().query(null).fragment(null).addPathSegments("remote.php/dav/").build()

    private fun urlOf(href: String): HttpUrl = origin.newBuilder().encodedPath(HrefNormalizer.normalize(href)).build()

    private fun failed(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))

    // ---- discovery ----

    override suspend fun currentUserPrincipal(): DavResult<String> =
        propfind(davRoot, 0, DavRequests.currentUserPrincipal) { ms ->
            val href = ms.responses.firstNotNullOfOrNull {
                it.property(DavNs.DAV, "current-user-principal")?.hrefText
            } ?: return@propfind failed(ProtocolIssue.MISSING_FIELD)
            DavResult.Ok(HrefNormalizer.normalize(href))
        }

    override suspend fun principal(principalHref: String): DavResult<PrincipalInfo> =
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
                    homeHref = HrefNormalizer.normalize(home),
                    displayName = first?.property(DavNs.DAV, "displayname")?.trimmedText,
                    defaultCalendarHref = first?.property(DavNs.CALDAV, "schedule-default-calendar-URL")
                        ?.hrefText?.let(HrefNormalizer::normalize),
                    userAddresses = addresses,
                ),
            )
        }

    override suspend fun calendars(homeHref: String): DavResult<CalendarListing> =
        propfind(urlOf(homeHref), 1, DavRequests.calendarList) { ms ->
            val home = HrefNormalizer.withoutTrailingSlash(HrefNormalizer.normalize(homeHref))
            var homeIncluded = false
            var serverError = false
            val calendars = ArrayList<RemoteCalendar>()
            for (response in ms.responses) {
                if (response.hasServerError) serverError = true
                val href = HrefNormalizer.withoutTrailingSlash(HrefNormalizer.normalize(response.href))
                if (href == home) {
                    homeIncluded = response.status?.let { it in 200..299 } ?: response.propstats.any { it.ok }
                } else if (!response.isNotFound && CalendarParsing.isCalendar(response)) {
                    calendars += CalendarParsing.calendar(response)
                }
            }
            DavResult.Ok(CalendarListing(calendars, homeIncluded, serverError))
        }

    override suspend fun calendarRights(calendarHref: String): DavResult<RemoteRights> =
        propfind(urlOf(calendarHref), 0, DavRequests.rights) { ms ->
            val response = ms.responses.firstOrNull() ?: return@propfind failed(ProtocolIssue.MISSING_FIELD)
            if (response.isNotFound) return@propfind DavResult.Failed(RemoteFailure.NotFound)
            DavResult.Ok(CalendarParsing.rights(CalendarParsing.privileges(response), CalendarParsing.readOnlyFlag(response)))
        }

    // ---- sync ----

    override suspend fun syncCollection(calendarHref: String, syncToken: String?): DavResult<SyncDelta> {
        val collection = HrefNormalizer.withoutTrailingSlash(HrefNormalizer.normalize(calendarHref))
        val request = xmlRequest(urlOf(calendarHref), "REPORT", 0, DavRequests.syncCollection(syncToken))
        return client.perform(request) { response ->
            if (response.code != 207) return@perform reportError(response)
            val ms = readMultistatus(response) ?: return@perform failed(ProtocolIssue.UNREADABLE)

            if (ms.responses.any { r -> r.status == 507 || r.propstats.any { it.status == 507 } }) {
                return@perform failed(ProtocolIssue.TRUNCATED)
            }
            ms.responses.firstOrNull { it.hasServerError }?.let { bad ->
                val status = bad.status?.takeIf { it >= 500 } ?: bad.propstats.first { it.status >= 500 }.status
                return@perform DavResult.Failed(RemoteFailure.ServerError(status))
            }
            val token = ms.syncToken ?: return@perform failed(ProtocolIssue.MISSING_FIELD)
            val changed = ArrayList<HrefEtag>()
            val deleted = ArrayList<String>()
            for (r in ms.responses) {
                val href = HrefNormalizer.normalize(r.href)
                if (HrefNormalizer.withoutTrailingSlash(href) == collection) continue
                when {
                    r.isNotFound -> deleted += href
                    else -> {
                        val etag = r.property(DavNs.DAV, "getetag")?.trimmedText
                            ?: if (r.propstats.any { it.ok } || r.status in 200..299) {
                                return@perform failed(ProtocolIssue.MISSING_FIELD)
                            } else {
                                continue
                            }
                        changed += HrefEtag(href, etag)
                    }
                }
            }
            DavResult.Ok(SyncDelta(changed, deleted, token))
        }
    }

    override suspend fun objectEtags(calendarHref: String): DavResult<List<HrefEtag>> {
        val collection = HrefNormalizer.withoutTrailingSlash(HrefNormalizer.normalize(calendarHref))
        val request = xmlRequest(urlOf(calendarHref), "REPORT", 1, DavRequests.calendarQueryEtags)
        return multistatusCall(request) { ms ->
            val list = ArrayList<HrefEtag>()
            for (r in ms.responses) {
                val href = HrefNormalizer.normalize(r.href)
                if (HrefNormalizer.withoutTrailingSlash(href) == collection || r.isNotFound) continue
                val etag = r.property(DavNs.DAV, "getetag")?.trimmedText
                if (etag == null) {
                    if (r.propstats.any { it.ok }) return@multistatusCall failed(ProtocolIssue.MISSING_FIELD)
                    continue
                }
                list += HrefEtag(href, etag)
            }
            DavResult.Ok(list)
        }
    }

    override suspend fun multiget(calendarHref: String, hrefs: List<String>): DavResult<List<FetchedObject>> {
        val wanted = LinkedHashSet<String>().apply { hrefs.forEach { add(HrefNormalizer.normalize(it)) } }
        val found = HashMap<String, FetchedObject>()
        for (batch in wanted.chunked(DavClient.MULTIGET_BATCH)) {
            val request = xmlRequest(urlOf(calendarHref), "REPORT", 1, DavRequests.multiget(batch))
            val result = multistatusCall(request) { ms ->
                val objects = ArrayList<FetchedObject>()
                for (r in ms.responses) {
                    val href = HrefNormalizer.normalize(r.href)
                    if (r.isNotFound) {
                        objects += FetchedObject(href, null, null)
                        continue
                    }
                    val data = r.property(DavNs.CALDAV, "calendar-data")
                        ?: return@multistatusCall failed(ProtocolIssue.MISSING_FIELD)
                    objects += FetchedObject(href, r.property(DavNs.DAV, "getetag")?.trimmedText, data.text.toByteArray(Charsets.UTF_8))
                }
                DavResult.Ok(objects)
            }
            when (result) {
                is DavResult.Failed -> return result
                is DavResult.Ok -> result.value.forEach { found[it.href] = it }
            }
        }
        return DavResult.Ok(wanted.map { found[it] ?: FetchedObject(it, null, null) })
    }

    override suspend fun get(href: String): DavResult<FetchedObject?> {
        val normalized = HrefNormalizer.normalize(href)
        val request = Request.Builder().url(urlOf(normalized)).get().header("Accept", "text/calendar").build()
        return client.perform(request) { response ->
            when {
                response.code == 404 -> DavResult.Ok(null)
                response.code != 200 -> DavResult.Failed(if (response.isSuccessful) RemoteFailure.Protocol(ProtocolIssue.UNREADABLE) else failureOf(response))
                else -> {
                    val body = response.peekBody(MAX_OBJECT_BYTES + 1).bytes()
                    if (body.size > MAX_OBJECT_BYTES) {
                        failed(ProtocolIssue.UNREADABLE)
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
    ): DavResult<PutOutcome> {
        val matchHeader = when (precondition) {
            Precondition.CreateOnly -> "If-None-Match" to "*"
            is Precondition.IfMatch -> {
                if (!EtagRules.sendable(precondition.etag)) return failed(ProtocolIssue.INVALID_REQUEST)
                "If-Match" to precondition.etag
            }
        }
        val builder = Request.Builder()
            .url(urlOf(href))
            .put(ics.toRequestBody(CALENDAR))
            .header(matchHeader.first, matchHeader.second)
        if (suppressScheduling) builder.header("x-nc-scheduling", "false")
        return client.perform(builder.build()) { response ->
            when (response.code) {
                200, 201, 204 -> DavResult.Ok(PutOutcome.Stored(EtagRules.usableHeader(response.header("ETag"))))
                412 -> DavResult.Ok(PutOutcome.PreconditionFailed)
                409 -> uidConflict(response)?.let { DavResult.Ok(it) } ?: DavResult.Failed(RemoteFailure.Rejected(409))
                else -> DavResult.Failed(if (response.isSuccessful) RemoteFailure.Protocol(ProtocolIssue.UNREADABLE) else failureOf(response))
            }
        }
    }

    override suspend fun delete(href: String, etag: String): DavResult<DeleteOutcome> {
        if (!EtagRules.sendable(etag)) return failed(ProtocolIssue.INVALID_REQUEST)
        val request = Request.Builder().url(urlOf(href)).delete().header("If-Match", etag).build()
        return client.perform(request) { response ->
            when (response.code) {
                200, 204 -> DavResult.Ok(DeleteOutcome.Deleted)
                404 -> DavResult.Ok(DeleteOutcome.NotFound)
                412 -> DavResult.Ok(DeleteOutcome.PreconditionFailed)
                else -> DavResult.Failed(if (response.isSuccessful) RemoteFailure.Protocol(ProtocolIssue.UNREADABLE) else failureOf(response))
            }
        }
    }

    // ---- helpers ----

    private fun xmlRequest(url: HttpUrl, method: String, depth: Int, body: String): Request =
        Request.Builder().url(url).method(method, body.toRequestBody(XML)).header("Depth", depth.toString())
            .header("Accept", "application/xml").build()

    private suspend fun <T> propfind(
        url: HttpUrl,
        depth: Int,
        body: String,
        onOk: (Multistatus) -> DavResult<T>,
    ): DavResult<T> = multistatusCall(xmlRequest(url, "PROPFIND", depth, body), onOk)

    /** Runs a request that must answer 207; any other status is classified, an unreadable body is a protocol failure. */
    private suspend fun <T> multistatusCall(request: Request, onOk: (Multistatus) -> DavResult<T>): DavResult<T> =
        client.perform(request) { response ->
            if (response.code != 207) {
                DavResult.Failed(if (response.isSuccessful) RemoteFailure.Protocol(ProtocolIssue.UNREADABLE) else failureOf(response))
            } else {
                readMultistatus(response)?.let(onOk) ?: failed(ProtocolIssue.UNREADABLE)
            }
        }

    /** Null if the XML cannot be read. I/O errors propagate and are classified by the caller. */
    private fun readMultistatus(response: Response): Multistatus? = try {
        MultistatusReader.read(xml.newParser(), LimitedInputStream(response.body.byteStream(), MAX_XML_BYTES))
    } catch (_: XmlPullParserException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    /** The XML error body of a failed answer (small), or null if there is none or it is unreadable. */
    private fun readError(response: Response): XmlElement? = try {
        readRootElement(xml.newParser(), response.peekBody(MAX_ERROR_BYTES).byteStream())
    } catch (_: XmlPullParserException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    /** Failure of a sync-collection REPORT that did not answer 207. */
    private fun reportError(response: Response): DavResult.Failed {
        if (response.code == 501 || response.code == 405) return failed(ProtocolIssue.UNSUPPORTED_REPORT)
        if (response.code == 403 || response.code == 409) {
            val error = readError(response)
            if (error != null && error.descendants("valid-sync-token").isNotEmpty()) {
                return DavResult.Failed(RemoteFailure.InvalidSyncToken)
            }
            if (error != null && error.descendants("supported-report").isNotEmpty()) return failed(ProtocolIssue.UNSUPPORTED_REPORT)
        }
        return DavResult.Failed(if (response.isSuccessful) RemoteFailure.Protocol(ProtocolIssue.UNREADABLE) else failureOf(response))
    }

    /** 409 body with `no-uid-conflict` (and the address of the existing object), else null. */
    private fun uidConflict(response: Response): PutOutcome.UidConflict? {
        val error = readError(response) ?: return null
        val conflict = error.descendants("no-uid-conflict").firstOrNull() ?: return null
        val href = conflict.descendants("href").firstOrNull()?.trimmedText?.let(HrefNormalizer::normalize)
        return PutOutcome.UidConflict(href)
    }

    private companion object {
        val XML = "application/xml; charset=utf-8".toMediaType()
        val CALENDAR = "text/calendar; charset=utf-8".toMediaType()
        const val MAX_XML_BYTES = 128L * 1024 * 1024
        const val MAX_ERROR_BYTES = 64L * 1024
        const val MAX_OBJECT_BYTES = 32L * 1024 * 1024
    }
}
