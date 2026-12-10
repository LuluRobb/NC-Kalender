package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.boolOrNull
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.perform
import de.lulurobb.nckalender.remote.http.readJsonObject
import de.lulurobb.nckalender.remote.http.stringOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale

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
            // A Nextcloud reports its version; ownCloud answers with the same fields but names itself.
            val version = body.stringOrNull("version") ?: body.stringOrNull("versionstring")
            val product = body.stringOrNull("productname")?.lowercase(Locale.ROOT).orEmpty()
            if (version == null || "owncloud" in product) {
                return@perform DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.NOT_NEXTCLOUD))
            }
            // The end address of the redirect chain: https (guard), no user info, no query, no fragment.
            val finalBase = response.request.url.newBuilder()
                .username("")
                .password("")
                .encodedPath("/" + segments.dropLast(1).joinToString("/"))
                .query(null)
                .fragment(null)
                .build()
            DavResult.Ok(
                ServerStatus(
                    baseUrl = finalBase.asBaseString(),
                    version = version,
                    maintenance = body.boolOrNull("maintenance") ?: false,
                    needsDbUpgrade = body.boolOrNull("needsDbUpgrade") ?: false,
                    hostChanged = !sameOrigin(finalBase, base),
                ),
            )
        }
    }

    private fun sameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
        a.host.equals(b.host, ignoreCase = true) && a.port == b.port

    companion object {
        /** Redirects followed for status.php (architektur 7.2 step 2). */
        const val MAX_REDIRECTS = 5
        private const val STATUS_SEGMENT = "status.php"
    }
}
