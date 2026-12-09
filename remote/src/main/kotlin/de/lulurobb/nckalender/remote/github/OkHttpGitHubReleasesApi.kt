package de.lulurobb.nckalender.remote.github

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.FailureClassifier
import de.lulurobb.nckalender.remote.http.HostPolicy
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
import java.time.Instant

/**
 * OkHttp implementation of [GitHubReleasesApi]. Built by `RemoteApiFactory` with the real API address; tests
 * give a local address (internal constructor). [client] has the host allow list, redirects are followed here
 * (at most [MAX_REDIRECTS]) so that every hop is checked before a connection is opened (architektur 7.12).
 */
internal class OkHttpGitHubReleasesApi(
    private val client: OkHttpClient,
    private val apiBase: HttpUrl,
    private val hostPolicy: HostPolicy,
    private val now: () -> Instant,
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
                htmlUrl = allowedUrl(body.stringOrNull("html_url")),
                publishedAt = body.stringOrNull("published_at"),
                assets = assets,
            ),
        )
    }

    /** An allowed https address, else null. Both the release page and the download address must pass the host policy (SE-03). */
    private fun allowedUrl(text: String?): String? {
        val url = text?.toHttpUrlOrNull() ?: return null
        return text.takeIf { url.isHttps && url.username.isEmpty() && url.password.isEmpty() && hostPolicy.allows(url.host) }
    }

    /**
     * An asset is dropped if its name is unusable as a file name (path separators, `..`, control characters, longer than
     * 255), its size is not a positive number, or its download address is not an allowed https address. A dropped
     * asset can never be downloaded.
     */
    private fun JsonObject.toAsset(): ReleaseAsset? {
        val name = stringOrNull("name")?.takeIf(::safeName) ?: return null
        val url = allowedUrl(stringOrNull("browser_download_url")) ?: return null
        val size = (this["size"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it > 0 } ?: return null
        return ReleaseAsset(name, size, url)
    }

    private fun safeName(name: String): Boolean =
        name.length <= MAX_NAME_LENGTH && name != ".." && !name.contains("..") && name.none { it == '/' || it == '\\' || it.code < 0x20 || it.code == 0x7F }

    /**
     * GitHub answers an exhausted rate limit with 403 or 429. A 429, a 403 with `Retry-After` and a 403 with
     * `X-RateLimit-Remaining: 0` are [RemoteFailure.Throttled]; the wait comes from `Retry-After`, else from
     * `X-RateLimit-Reset` against the injected clock, capped at [MAX_WAIT_SECONDS].
     */
    private fun githubFailure(response: Response): RemoteFailure {
        val retryAfter = FailureClassifier.parseRetryAfterSeconds(response.header("Retry-After"))
        val exhausted = response.header("X-RateLimit-Remaining") == "0"
        if (response.code == 429 || (response.code == 403 && (exhausted || retryAfter != null))) {
            val resetEpoch = response.header("X-RateLimit-Reset")?.trim()?.toLongOrNull()
            val wait = retryAfter ?: resetEpoch?.let { (it - now().epochSecond).coerceAtLeast(0) }
            return RemoteFailure.Throttled(wait?.coerceAtMost(MAX_WAIT_SECONDS))
        }
        return failureOf(response)
    }

    companion object {
        const val MAX_REDIRECTS = 5
        private const val API_VERSION = "2022-11-28"
        private const val MAX_NAME_LENGTH = 255
        private const val MAX_WAIT_SECONDS = 3600L
        private val repoPattern = Regex("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$")
    }
}
