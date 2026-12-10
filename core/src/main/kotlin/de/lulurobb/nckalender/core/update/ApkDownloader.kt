package de.lulurobb.nckalender.core.update

import de.lulurobb.nckalender.model.update.UpdateFailure
import java.io.File

/** Outcome of downloading the APK of a release (UP-02, UP-05). */
sealed interface DownloadResult {
    /** The whole file is at the target. */
    data object Done : DownloadResult

    /** Nothing usable was downloaded; the partial file is removed by the caller. */
    data class Failed(val reason: UpdateFailure) : DownloadResult
}

/**
 * Port for the download of the release APK (10.3). The implementation uses the GitHub client without authentication (7.1),
 * follows redirects only to `*.githubusercontent.com` and `github.com` (7.12, SE-03), refuses more than [expectedBytes]
 * bytes and reports [UpdateFailure.OFFLINE] when there is no connection and [UpdateFailure.DOWNLOAD] for any other problem.
 * `:remote` has no download call yet; the wiring supplies one (reported with AP-16).
 */
interface ApkDownloader {
    /**
     * Downloads [url] to [target] (an existing file is overwritten) and reports the fraction done (0..1) to [onProgress].
     * Suspends; cancelling the coroutine stops the download.
     */
    suspend fun download(url: String, expectedBytes: Long, target: File, onProgress: (Float) -> Unit): DownloadResult
}

/** Downloads nothing: every call fails with [UpdateFailure.DOWNLOAD]. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpApkDownloader : ApkDownloader {
    override suspend fun download(url: String, expectedBytes: Long, target: File, onProgress: (Float) -> Unit): DownloadResult =
        DownloadResult.Failed(UpdateFailure.DOWNLOAD)
}
