package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.boolOrNull
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.perform
import de.lulurobb.nckalender.remote.http.readJsonObject
import de.lulurobb.nckalender.remote.http.stringOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** OkHttp implementation of [StatusApi]. Built by `RemoteApiFactory`. */
internal class StatusClient(private val client: OkHttpClient) : StatusApi {

    override suspend fun check(address: String): DavResult<ServerStatus> {
        val base = parseHttpsBase(address)
            ?: return DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INSECURE_URL))
        val request = Request.Builder().url(base.child("status.php")).get().header("Accept", "application/json").build()
        return client.perform(request, maxRedirects = MAX_REDIRECTS) { response ->
            if (!response.isSuccessful) return@perform DavResult.Failed(failureOf(response))
            val segments = response.request.url.encodedPathSegments
            if (segments.lastOrNull() != STATUS_SEGMENT) {
                return@perform DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNEXPECTED_REDIRECT))
            }
            val body = response.readJsonObject()
            if (body == null || body.boolOrNull("installed") != true) {
                return@perform DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.NOT_NEXTCLOUD))
            }
            val finalBase = response.request.url.newBuilder()
                .encodedPath("/" + segments.dropLast(1).joinToString("/"))
                .query(null)
                .fragment(null)
                .build()
            DavResult.Ok(
                ServerStatus(
                    baseUrl = finalBase.asBaseString(),
                    version = body.stringOrNull("version") ?: body.stringOrNull("versionstring"),
                    maintenance = body.boolOrNull("maintenance") ?: false,
                    needsDbUpgrade = body.boolOrNull("needsDbUpgrade") ?: false,
                ),
            )
        }
    }

    companion object {
        /** Redirects followed for status.php (architektur 7.2 step 2). */
        const val MAX_REDIRECTS = 5
        private const val STATUS_SEGMENT = "status.php"
    }
}
