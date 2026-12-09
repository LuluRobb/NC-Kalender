package de.lulurobb.nckalender.platform.install

import de.lulurobb.nckalender.core.update.DownloadResult
import de.lulurobb.nckalender.model.update.UpdateFailure
import de.lulurobb.nckalender.remote.github.GitHubDownloadApi
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals

class GitHubApkDownloaderTest {

    private class FakeApi(
        val result: DavResult<Unit>,
        val progress: List<Long> = emptyList(),
    ) : GitHubDownloadApi {
        var url: String? = null
        var expected: Long? = null

        override suspend fun download(url: String, expectedBytes: Long, target: File, onProgress: (Long) -> Unit): DavResult<Unit> {
            this.url = url
            expected = expectedBytes
            progress.forEach(onProgress)
            return result
        }
    }

    private val target = File("update.apk")

    @Test
    fun `UP-02 a finished download is done and the call is passed on unchanged`() = runTest {
        val api = FakeApi(DavResult.Ok(Unit))

        val result = GitHubApkDownloader(api).download("https://github.com/example/app/releases/download/v1/app.apk", 1000, target) { }

        assertEquals(DownloadResult.Done, result)
        assertEquals("https://github.com/example/app/releases/download/v1/app.apk", api.url)
        assertEquals(1000L, api.expected)
    }

    @Test
    fun `UP-05 an unreachable network is offline`() {
        assertEquals(
            DownloadResult.Failed(UpdateFailure.OFFLINE),
            GitHubApkDownloader.toResult(DavResult.Failed(RemoteFailure.Unreachable)),
        )
    }

    @Test
    fun `UP-05 every other failure is a download failure`() {
        for (failure in listOf(
            RemoteFailure.Certificate,
            RemoteFailure.NotFound,
            RemoteFailure.Forbidden,
            RemoteFailure.ServerError(500),
            RemoteFailure.Throttled(30),
            RemoteFailure.Protocol("SIZE_MISMATCH"),
            RemoteFailure.Protocol("LOCAL_IO"),
        )) {
            assertEquals(DownloadResult.Failed(UpdateFailure.DOWNLOAD), GitHubApkDownloader.toResult(DavResult.Failed(failure)), failure.toString())
        }
    }

    @Test
    fun `progress is done over expected, limited to 0 to 1`() = runTest {
        val seen = mutableListOf<Float>()
        val api = FakeApi(DavResult.Ok(Unit), progress = listOf(0, 250, 500, 1000, 1200))

        GitHubApkDownloader(api).download("https://github.com/x", 1000, target) { seen += it }

        assertEquals(listOf(0f, 0.25f, 0.5f, 1f, 1f), seen)
    }

    @Test
    fun `an unknown size gives no progress above zero and never divides by zero`() {
        assertEquals(0f, GitHubApkDownloader.fraction(500, 0))
        assertEquals(0f, GitHubApkDownloader.fraction(500, -1))
        assertEquals(0f, GitHubApkDownloader.fraction(-5, 100))
    }
}
