package de.lulurobb.nckalender.remote.github

import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.TestTls
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.HostPolicy
import de.lulurobb.nckalender.remote.http.OkHttpFactory
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.testFactory
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okio.Buffer
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** APK download against a local mock that stands in for the GitHub download hosts (UP-02, UP-05, SE-01, SE-03, architektur 10.3). */
class GitHubDownloadApiTest {

    private val userAgent = "NC Kalender/0.1.0 (Android 15; Test)"
    private val localOnly = HostPolicy { it == "localhost" || GitHubHostPolicy.allows(it) }
    private val dir: File = Files.createTempDirectory("nck-download-test").toFile()
    private val target = File(dir, "update.apk")

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun api(maxBytes: Long = GitHubDownloadApi.MAX_DOWNLOAD_BYTES): GitHubDownloadApi =
        OkHttpGitHubDownloadApi(OkHttpFactory(TestTls.trustingClient(), userAgent).github(downloadTimeouts, localOnly), maxBytes)

    private val downloadTimeouts = de.lulurobb.nckalender.remote.http.HttpTimeouts.DOWNLOAD

    private fun bytes(n: Int) = ByteArray(n) { (it * 31 + 7).toByte() }

    private fun ok(data: ByteArray) = MockResponse.Builder().code(200).body(Buffer().write(data)).build()

    private fun chunked(data: ByteArray) = MockResponse.Builder().code(200).chunkedBody(Buffer().write(data), 4096).build()

    private fun failed(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))

    private fun leftovers() = dir.list().orEmpty().filter { it != target.name }

    @Test
    fun `a download with the right size is written to the target and reports progress`() = runBlocking {
        TestServer().use { server ->
            val data = bytes(200_000)
            server.enqueue(ok(data))
            val progress = mutableListOf<Long>()

            val result = api().download(server.url("/a.apk").toString(), data.size.toLong(), target) { progress += it }

            assertEquals(DavResult.Ok(Unit), result)
            assertContentEquals(data, target.readBytes())
            assertTrue(leftovers().isEmpty())
            assertEquals(data.size.toLong(), progress.last())
            assertTrue(progress.zipWithNext().all { (a, b) -> b > a })
            assertTrue(progress.dropLast(1).zipWithNext().all { (a, b) -> b - a >= 64 * 1024 })
            assertTrue(progress.size in 3..5)
        }
    }

    @Test
    fun `the request has the reduced user agent, no credentials and no compression`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(ok(bytes(10)))
            api().download(server.url("/a.apk").toString(), 10, target) {}

            val request = server.takeRequest()
            assertEquals("NC Kalender/0.1.0", request.headers["User-Agent"])
            assertNull(request.headers["Authorization"])
            assertEquals("identity", request.headers["Accept-Encoding"])
        }
    }

    @Test
    fun `an existing target is replaced on success`() = runBlocking {
        TestServer().use { server ->
            target.writeBytes(bytes(5))
            server.enqueue(ok(bytes(20)))
            assertEquals(DavResult.Ok(Unit), api().download(server.url("/a.apk").toString(), 20, target) {})
            assertEquals(20, target.length())
        }
    }

    @Test
    fun `a different Content-Length is a size mismatch and leaves no file`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(ok(bytes(100)))
            assertEquals(failed(ProtocolIssue.SIZE_MISMATCH), api().download(server.url("/a.apk").toString(), 99, target) {})
            server.enqueue(ok(bytes(100)))
            assertEquals(failed(ProtocolIssue.SIZE_MISMATCH), api().download(server.url("/a.apk").toString(), 101, target) {})
            assertFalse(target.exists())
            assertTrue(leftovers().isEmpty())
        }
    }

    @Test
    fun `a longer body without Content-Length stops with a size mismatch and keeps an old target`() = runBlocking {
        TestServer().use { server ->
            target.writeBytes(bytes(3))
            server.enqueue(chunked(bytes(10_000)))
            assertEquals(failed(ProtocolIssue.SIZE_MISMATCH), api().download(server.url("/a.apk").toString(), 9_000, target) {})
            assertEquals(3, target.length())
            assertTrue(leftovers().isEmpty())
        }
    }

    @Test
    fun `a shorter body without Content-Length is a size mismatch`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(chunked(bytes(8_000)))
            assertEquals(failed(ProtocolIssue.SIZE_MISMATCH), api().download(server.url("/a.apk").toString(), 9_000, target) {})
            assertFalse(target.exists())
            assertTrue(leftovers().isEmpty())
        }
    }

    @Test
    fun `a connection that breaks in the body fails and deletes the temp file`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                MockResponse.Builder().code(200).body(Buffer().write(bytes(50_000)))
                    .onResponseBody(mockwebserver3.SocketEffect.CloseSocket()).build(),
            )
            val result = api().download(server.url("/a.apk").toString(), 50_000, target) {}
            assertTrue(result is DavResult.Failed)
            assertFalse(target.exists())
            assertTrue(leftovers().isEmpty())
        }
    }

    @Test
    fun `a redirect to an allowed host is followed`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(302, "", "Location" to server.url("/real.apk").toString())
            server.enqueue(ok(bytes(30)))
            assertEquals(DavResult.Ok(Unit), api().download(server.url("/a.apk").toString(), 30, target) {})
            assertEquals(2, server.requestCount)
            assertEquals(30, target.length())
        }
    }

    @Test
    fun `a redirect to a foreign host is refused before connecting`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(302, "", "Location" to server.url("/real.apk", host = "127.0.0.1").toString())
            val result = api().download(server.url("/a.apk").toString(), 30, target) {}
            assertEquals(failed(ProtocolIssue.FOREIGN_HOST), result)
            assertEquals(1, server.requestCount)
            assertTrue(dir.list().isNullOrEmpty())
        }
    }

    @Test
    fun `a redirect to http is refused before connecting`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(302, "", "Location" to "http://localhost:${server.server.port}/real.apk")
            val result = api().download(server.url("/a.apk").toString(), 30, target) {}
            assertEquals(failed(ProtocolIssue.INSECURE_URL), result)
            assertEquals(1, server.requestCount)
            assertTrue(dir.list().isNullOrEmpty())
        }
    }

    @Test
    fun `an http address is refused without a request`() = runBlocking {
        TestServer(tls = false).use { server ->
            val result = api().download(server.url("/a.apk").toString(), 30, target) {}
            assertEquals(failed(ProtocolIssue.INSECURE_URL), result)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `a foreign host is refused without a request`() = runBlocking {
        TestServer().use { server ->
            val result = api().download(server.url("/a.apk", host = "127.0.0.1").toString(), 30, target) {}
            assertEquals(failed(ProtocolIssue.FOREIGN_HOST), result)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `an endless redirect chain stops`() = runBlocking {
        TestServer().use { server ->
            repeat(8) { server.enqueue(302, "", "Location" to server.url("/again.apk").toString()) }
            assertEquals(failed(ProtocolIssue.TOO_MANY_REDIRECTS), api().download(server.url("/a.apk").toString(), 30, target) {})
        }
    }

    @Test
    fun `status codes map to the failure classes`() = runBlocking {
        TestServer().use { server ->
            val expected = listOf(
                404 to RemoteFailure.NotFound,
                403 to RemoteFailure.Forbidden,
                500 to RemoteFailure.ServerError(500),
                503 to RemoteFailure.ServerError(503),
            )
            for ((code, failure) in expected) {
                server.enqueue(code, "nope")
                assertEquals(DavResult.Failed(failure), api().download(server.url("/a.apk").toString(), 30, target) {}, "status $code")
            }
            assertTrue(dir.list().isNullOrEmpty())
        }
    }

    @Test
    fun `another 2xx than 200 is not accepted`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(206, "x")
            assertEquals(failed(ProtocolIssue.UNREADABLE), api().download(server.url("/a.apk").toString(), 1, target) {})
        }
    }

    @Test
    fun `a size above the cap is refused without a request`() = runBlocking {
        TestServer().use { server ->
            assertEquals(failed(ProtocolIssue.TOO_LARGE), api(maxBytes = 1000).download(server.url("/a.apk").toString(), 1001, target) {})
            val limit = GitHubDownloadApi.MAX_DOWNLOAD_BYTES
            assertEquals(200L * 1024 * 1024, limit)
            assertEquals(failed(ProtocolIssue.TOO_LARGE), api().download(server.url("/a.apk").toString(), limit + 1, target) {})
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `an announced size above the cap fails even when the caller expects it`() = runBlocking {
        TestServer().use { server ->
            // The caller expects 1000 (the cap), the server sends more: never written beyond the expectation.
            server.enqueue(chunked(bytes(5000)))
            assertEquals(failed(ProtocolIssue.SIZE_MISMATCH), api(maxBytes = 1000).download(server.url("/a.apk").toString(), 1000, target) {})
            assertTrue(dir.list().isNullOrEmpty())
        }
    }

    @Test
    fun `a size of zero or less and an address with a password are invalid requests`() = runBlocking {
        TestServer().use { server ->
            assertEquals(failed(ProtocolIssue.INVALID_REQUEST), api().download(server.url("/a.apk").toString(), 0, target) {})
            assertEquals(failed(ProtocolIssue.INVALID_REQUEST), api().download("https://user:pw@localhost:${server.server.port}/a.apk", 5, target) {})
            assertEquals(failed(ProtocolIssue.INVALID_REQUEST), api().download("not a url", 5, target) {})
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `cancelling stops the transfer and deletes the temp file`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                MockResponse.Builder().code(200).body(Buffer().write(bytes(20_000))).throttleBody(1_000, 100, TimeUnit.MILLISECONDS).build(),
            )
            val job = async(start = CoroutineStart.UNDISPATCHED) { api().download(server.url("/a.apk").toString(), 20_000, target) {} }
            server.takeRequest()
            delay(400)
            assertEquals(1, leftovers().size, "the temp file exists while the transfer runs")
            val started = System.nanoTime()
            job.cancel()
            assertFailsWith<kotlinx.coroutines.CancellationException> { job.await() }
            assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(3))
            assertFalse(target.exists())
            assertTrue(leftovers().isEmpty())
        }
    }

    @Test
    fun `a target in a folder that cannot be created is a local failure`() = runBlocking {
        TestServer().use { server ->
            val blocker = File(dir, "file")
            blocker.writeBytes(bytes(1))
            server.enqueue(ok(bytes(10)))
            val result = api().download(server.url("/a.apk").toString(), 10, File(blocker, "sub/update.apk")) {}
            assertEquals(failed(ProtocolIssue.LOCAL_IO), result)
        }
    }

    @Test
    fun `the factory builds a download api with the github policy`() = runBlocking {
        TestServer().use { server ->
            // Default policy does not know localhost: refused before connecting.
            val result = testFactory().gitHubDownloadApi().download(server.url("/a.apk").toString(), 10, target) {}
            assertEquals(failed(ProtocolIssue.FOREIGN_HOST), result)
            assertEquals(0, server.requestCount)
        }
    }
}
