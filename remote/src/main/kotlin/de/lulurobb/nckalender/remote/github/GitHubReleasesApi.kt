package de.lulurobb.nckalender.remote.github

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.HostPolicy
import java.util.Locale

/** Update check through the GitHub releases API (UP-01, UP-04, architektur 10.3). The calls carry no authentication. */
interface GitHubReleasesApi {
    /**
     * `GET https://api.github.com/repos/{repo}/releases/latest` with `Accept: application/vnd.github+json`.
     *
     * This endpoint only returns published releases, no drafts and no pre-releases (UP-04); if the answer still
     * says `draft` or `prerelease` it is treated as "no release". Result `Ok(null)` means no release (HTTP 404).
     *
     * @param repo `owner/repo` as in `BuildConfig.UPDATE_REPO`. Anything else is refused without a request
     *   (`Protocol(INVALID_REQUEST)`).
     * Rate limits (403 or 429 with `X-RateLimit-Remaining: 0`) give `Throttled`.
     */
    suspend fun latest(repo: String): DavResult<LatestRelease?>
}

/**
 * The newest published release.
 *
 * @property tagName for example `v0.2.0`; the core compares it numerically with the installed base version.
 * @property assets all assets of the release.
 */
data class LatestRelease(
    val tagName: String,
    val htmlUrl: String?,
    val publishedAt: String?,
    val assets: List<ReleaseAsset>,
) {
    /** The `.apk` asset when there is exactly one (architektur 10.3), else null (UpdateFailure.NO_APK). */
    val apkAsset: ReleaseAsset?
        get() = assets.filter { it.name.lowercase(Locale.ROOT).endsWith(".apk") }.singleOrNull()
}

/**
 * @property name file name without path separators, `..` or control characters (other assets are dropped).
 * @property sizeBytes positive size.
 * @property downloadUrl `browser_download_url`, https and an allowed host. GitHub redirects it to a download host; the download must
 *   only follow redirects to the hosts of [GitHubHostPolicy].
 */
data class ReleaseAsset(val name: String, val sizeBytes: Long, val downloadUrl: String)

/** Hosts the GitHub client may talk to (SE-03, architektur 7.12): the API, github.com and the download hosts. */
object GitHubHostPolicy : HostPolicy {
    private const val DOWNLOAD_SUFFIX = ".githubusercontent.com"

    override fun allows(host: String): Boolean {
        val name = host.lowercase(Locale.ROOT)
        return name == "api.github.com" || name == "github.com" || name.endsWith(DOWNLOAD_SUFFIX)
    }
}
