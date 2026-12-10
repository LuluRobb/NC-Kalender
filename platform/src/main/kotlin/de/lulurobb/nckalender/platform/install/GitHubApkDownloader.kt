package de.lulurobb.nckalender.platform.install

import de.lulurobb.nckalender.core.update.ApkDownloader
import de.lulurobb.nckalender.core.update.DownloadResult
import de.lulurobb.nckalender.model.update.UpdateFailure
import de.lulurobb.nckalender.remote.github.GitHubDownloadApi
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import java.io.File

/**
 * [ApkDownloader] on the download call of `:remote` (UP-02, UP-05, 10.3, 7.12): https only, redirects only to the GitHub
 * hosts, exactly the announced size, atomic write, no authentication; all of that is done by the client. This class maps
 * the answer: success is [DownloadResult.Done], an unreachable network is [UpdateFailure.OFFLINE], every other failure is
 * [UpdateFailure.DOWNLOAD]. Progress is `done / expectedBytes` clamped to 0..1; the callback runs on an IO thread and is
 * passed on without blocking. Cancelling the coroutine stops the download and removes the temporary file.
 */
internal class GitHubApkDownloader(private val api: GitHubDownloadApi) : ApkDownloader {

    override suspend fun download(url: String, expectedBytes: Long, target: File, onProgress: (Float) -> Unit): DownloadResult =
        toResult(api.download(url, expectedBytes, target) { done -> onProgress(fraction(done, expectedBytes)) })

    internal companion object {
        /** The fraction of [expected] that [done] bytes are, limited to 0..1 (an unknown or zero size gives 0). */
        fun fraction(done: Long, expected: Long): Float =
            if (expected <= 0) 0f else (done.toDouble() / expected.toDouble()).toFloat().coerceIn(0f, 1f)

        fun toResult(result: DavResult<Unit>): DownloadResult = when (result) {
            is DavResult.Ok -> DownloadResult.Done
            is DavResult.Failed ->
                DownloadResult.Failed(if (result.failure == RemoteFailure.Unreachable) UpdateFailure.OFFLINE else UpdateFailure.DOWNLOAD)
        }
    }
}
