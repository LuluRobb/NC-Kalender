package de.lulurobb.nckalender.remote.github

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.perform
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * OkHttp implementation of [GitHubDownloadApi]. [client] comes from `OkHttpFactory.github` (https only, host allow list,
 * reduced User-Agent, no credentials); redirects are followed by `perform`, so every hop passes the guards before a
 * connection is opened. [maxBytes] is the size cap (tests lower it).
 */
internal class OkHttpGitHubDownloadApi(
    private val client: OkHttpClient,
    private val maxBytes: Long = GitHubDownloadApi.MAX_DOWNLOAD_BYTES,
) : GitHubDownloadApi {

    override suspend fun download(url: String, expectedBytes: Long, target: File, onProgress: (Long) -> Unit): DavResult<Unit> {
        if (expectedBytes <= 0) return fail(ProtocolIssue.INVALID_REQUEST)
        if (expectedBytes > maxBytes) return fail(ProtocolIssue.TOO_LARGE)
        val address = url.toHttpUrlOrNull()
        if (address == null || address.username.isNotEmpty() || address.password.isNotEmpty()) return fail(ProtocolIssue.INVALID_REQUEST)
        // Raw bytes only: with an explicit Accept-Encoding OkHttp does not decompress, so sizes are the wire sizes.
        val request = Request.Builder().url(address).get().header("Accept-Encoding", "identity").build()
        var temp: File? = null
        var finished = false
        try {
            val result = client.perform(request, maxRedirects = OkHttpGitHubReleasesApi.MAX_REDIRECTS) { response ->
                if (response.code != 200) {
                    return@perform if (response.isSuccessful) fail(ProtocolIssue.UNREADABLE) else DavResult.Failed(failureOf(response))
                }
                val announced = response.body.contentLength()
                if (announced != -1L && announced != expectedBytes) return@perform fail(ProtocolIssue.SIZE_MISMATCH)
                val file = try {
                    target.absoluteFile.parentFile?.mkdirs()
                    File.createTempFile(".download-", ".part", target.absoluteFile.parentFile)
                } catch (_: IOException) {
                    return@perform fail(ProtocolIssue.LOCAL_IO)
                } catch (_: SecurityException) {
                    return@perform fail(ProtocolIssue.LOCAL_IO)
                }
                temp = file
                val copied = copy(response, file, expectedBytes, onProgress)
                if (copied !is DavResult.Ok) return@perform copied
                try {
                    moveInto(file, target)
                } catch (_: IOException) {
                    return@perform fail(ProtocolIssue.LOCAL_IO)
                }
                finished = true
                copied
            }
            return result
        } catch (e: CancellationException) {
            // Cancelled after the rename: the caller does not get a result, so no finished file may stay behind.
            if (finished) target.delete()
            throw e
        } finally {
            if (!finished) temp?.delete()
        }
    }

    /** Streams the body into [file]; read errors propagate as IOException (network), write errors are LOCAL_IO. */
    private fun copy(response: Response, file: File, expected: Long, onProgress: (Long) -> Unit): DavResult<Unit> {
        val source = response.body.source()
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        var reported = 0L
        try {
            file.outputStream().use { out ->
                while (true) {
                    val read = source.read(buffer, 0, buffer.size)
                    if (read == -1) break
                    total += read
                    // Stops at the first byte too many, so a long or endless body is never written to the end.
                    if (total > expected) return fail(ProtocolIssue.SIZE_MISMATCH)
                    try {
                        out.write(buffer, 0, read)
                    } catch (_: IOException) {
                        return fail(ProtocolIssue.LOCAL_IO)
                    }
                    if (total - reported >= PROGRESS_STEP) {
                        reported = total
                        onProgress(total)
                    }
                }
            }
        } catch (_: java.io.FileNotFoundException) {
            return fail(ProtocolIssue.LOCAL_IO)
        }
        if (total != expected) return fail(ProtocolIssue.SIZE_MISMATCH)
        if (reported != total) onProgress(total)
        return DavResult.Ok(Unit)
    }

    private fun moveInto(temp: File, target: File) {
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun fail(issue: String): DavResult.Failed = DavResult.Failed(RemoteFailure.Protocol(issue))

    private companion object {
        const val BUFFER_SIZE = 8 * 1024
        const val PROGRESS_STEP = 64L * 1024
    }
}
