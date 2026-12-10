package de.lulurobb.nckalender.remote.github

import de.lulurobb.nckalender.remote.http.DavResult
import java.io.File

/** Download of a release asset from GitHub (UP-02, UP-05, architektur 10.3). The call carries no authentication. */
interface GitHubDownloadApi {
    /**
     * `GET` [url] (the `browser_download_url` of a [ReleaseAsset]) and writes exactly [expectedBytes] bytes to [target].
     *
     * Rules (SE-01, SE-03, UP-05):
     * - Only https; redirects (at most 5) are followed only to hosts of [GitHubHostPolicy]. A refused address or hop is
     *   `Protocol(INSECURE_URL)` or `Protocol(FOREIGN_HOST)` and nothing is connected to.
     * - [expectedBytes] must be positive and at most [MAX_DOWNLOAD_BYTES], else `Protocol(TOO_LARGE)` or
     *   `Protocol(INVALID_REQUEST)` without a request. A different Content-Length, or a body that is longer or shorter,
     *   is `Protocol(SIZE_MISMATCH)`.
     * - The data goes to a temp file in the folder of [target] and is renamed atomically on success. On every failure and on
     *   cancellation the temp file is deleted; an existing [target] is then left untouched.
     * - HTTP errors map as in [GitHubReleasesApi]; a write problem on the device is `Protocol(LOCAL_IO)`.
     * - Cancelling the coroutine stops the transfer and closes the response.
     *
     * @param onProgress total bytes written so far, at most every 64 KiB and once at the end. Called on an IO thread; it must
     *   not block.
     */
    suspend fun download(url: String, expectedBytes: Long, target: File, onProgress: (Long) -> Unit): DavResult<Unit>

    companion object {
        /** Absolute upper limit of a download, whatever size was announced. */
        const val MAX_DOWNLOAD_BYTES: Long = 200L * 1024 * 1024
    }
}
