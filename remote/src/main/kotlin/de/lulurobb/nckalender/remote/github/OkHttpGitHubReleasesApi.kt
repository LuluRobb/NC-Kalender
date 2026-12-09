package de.lulurobb.nckalender.remote.github

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.FailureClassifier
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.boolOrNull
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.perform
import de.lulurobb.nckalender.remote.http.readJsonObject
import de.lulurobb.nckalender.remote.http.stringOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * OkHttp implementation of [GitHubReleasesApi]. Built by `RemoteApiFactory` with the real API address; tests
 * give a local address (internal constructor). [client] has the host allow list, redirects are followed here
 * (at most [MAX_REDIRECTS]) so that every hop is checked before a connection is opened (architektur 7.12).
 */
internal class OkHttpGitHubReleasesApi(
    private val client: OkHttpClient,
    private val apiBase: HttpUrl,
) : GitHubReleasesApi {

    override suspend fun latest(repo: String): DavResult<LatestRelease?> {
        if (!repoPattern.matches(repo) || repo.split('/').any { it == "." || it == ".." }) {
            return DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_REQUEST))
        }
        val request = Request.Builder()
            .url(apiBase.newBuilder().addPathSegments("repos/$repo/releases/latest").build())
            .get()
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", API_VERSION)
            .build()
        return client.perform(request, maxRedirects = MAX_REDIRECTS) { response ->
            when {
                response.code == 404 -> DavResult.Ok(null)
                !response.isSuccessful -> DavResult.Failed(githubFailure(response))
                else -> parse(response)
            }
        }
    }

    private fun parse(response: Response): DavResult<LatestRelease?> {
        val body = response.readJsonObject() ?: return DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE))
        if (body.boolOrNull("draft") == true || body.boolOrNull("prerelease") == true) return DavResult.Ok(null)
        val tag = body.stringOrNull("tag_name")
            ?: return DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.MISSING_FIELD))
        val assets = (body["assets"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.toAsset() }
        return DavResult.Ok(
            LatestRelease(
                tagName = tag,
                htmlUrl = body.stringOrNull("html_url")?.takeIf { it.toHttpUrlOrNull()?.isHttps == true },
                publishedAt = body.stringOrNull("published_at"),
                assets = assets,
            ),
        )
    }

    /** An asset without name or without an https download address is dropped, so it can never be downloaded. */
    private fun JsonObject.toAsset(): ReleaseAsset? {
        val name = stringOrNull("name") ?: return null
        val url = stringOrNull("browser_download_url")?.takeIf { it.toHttpUrlOrNull()?.isHttps == true } ?: return null
        val size = (this["size"] as? JsonPrimitive)?.longOrNull ?: 0L
        return ReleaseAsset(name, size, url)
    }

    /** GitHub answers an exhausted rate limit with 403 or 429 and `X-RateLimit-Remaining: 0`. */
    private fun githubFailure(response: Response): RemoteFailure {
        val limited = response.header("X-RateLimit-Remaining") == "0"
        if (response.code == 403 && limited) {
            val resetEpoch = response.header("X-RateLimit-Reset")?.trim()?.toLongOrNull()
            val wait = FailureClassifier.parseRetryAfterSeconds(response.header("Retry-After"))
                ?: resetEpoch?.let { (it - System.currentTimeMillis() / 1000).coerceAtLeast(0) }
            return RemoteFailure.Throttled(wait)
        }
        return failureOf(response)
    }

    companion object {
        const val MAX_REDIRECTS = 5
        private const val API_VERSION = "2022-11-28"
        private val repoPattern = Regex("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$")
    }
}
