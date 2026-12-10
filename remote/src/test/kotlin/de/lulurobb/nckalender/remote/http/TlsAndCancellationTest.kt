package de.lulurobb.nckalender.remote.http

import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.TestTls
import de.lulurobb.nckalender.remote.testFactory
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import mockwebserver3.MockResponse
import okhttp3.Request
import okhttp3.Response
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Certificate classes through real handshakes (SE-01, SY-07), cancellation and closing of responses, and the checks
 * that the client setup is TLS only.
 */
class TlsAndCancellationTest {

    private val userAgent = "NC Kalender/0.1.0 (Android 15; Test)"
    private val statusJson = """{"installed":true,"maintenance":false,"version":"30.0.2.2"}"""

    // ---- certificates and handshakes ----

    @Test
    fun `an untrusted certificate through a real handshake is a certificate failure`() = runBlocking {
        TestServer().use { server ->
            // The default factory has the platform trust only, which does not know the test certificate.
            val result = RemoteApiFactory(userAgent).statusApi().check(server.base())
            assertEquals(DavResult.Failed(RemoteFailure.Certificate), result)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `a certificate for another host name is a certificate failure`() = runBlocking {
        TestServer(identity = TestTls.wrongHost).use { server ->
            // Trusted as an anchor, so only the host name verification can fail.
            assertEquals(DavResult.Failed(RemoteFailure.Certificate), testFactory().statusApi().check(server.base()))
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `an expired certificate is a certificate failure`() = runBlocking {
        TestServer(identity = TestTls.expired).use { server ->
            assertEquals(DavResult.Failed(RemoteFailure.Certificate), testFactory().statusApi().check(server.base()))
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `a connection that is reset during the handshake is unreachable, not a certificate error`() = runBlocking {
        TestServer().use { server ->
            repeat(4) { server.enqueue(MockResponse.Builder().failHandshake().build()) }
            assertEquals(DavResult.Failed(RemoteFailure.Unreachable), testFactory().statusApi().check(server.base()))
        }
    }

    // ---- TLS only ----

    @Test
    fun `the client setup has TLS connection specs only (SE-01)`() {
        val client = OkHttpFactory(okhttp3.OkHttpClient(), userAgent).anonymous(HttpTimeouts.INTERACTIVE)
        assertTrue(client.connectionSpecs.isNotEmpty())
        assertTrue(client.connectionSpecs.all { it.isTls }, "specs: ${client.connectionSpecs}")
    }

    @Test
    fun `a base client that allows cleartext is narrowed to TLS`() {
        val permissive = okhttp3.OkHttpClient.Builder().connectionSpecs(listOf(okhttp3.ConnectionSpec.CLEARTEXT)).build()
        val client = OkHttpFactory(permissive, userAgent).anonymous(HttpTimeouts.INTERACTIVE)
        assertTrue(client.connectionSpecs.all { it.isTls })
    }

    @Test
    fun `the factory refuses a User-Agent that is not printable ASCII`() {
        assertFailsWith<IllegalArgumentException> { RemoteApiFactory("NC Kalender/1 (Android 15; Ger\u00e4t)") }
        assertFailsWith<IllegalArgumentException> { RemoteApiFactory("") }
        assertFailsWith<IllegalArgumentException> { RemoteApiFactory("agent\r\nInjected: 1") }
        RemoteApiFactory(userAgent)
    }

    @Test
    fun `the reduced GitHub User-Agent keeps name and version only`() {
        assertEquals("NC Kalender/0.1.0", OkHttpFactory.reduced("NC Kalender/0.1.0 (Android 15; SM-S921B)"))
        assertEquals("custom", OkHttpFactory.reduced("custom"))
    }

    // ---- cancellation and closing ----

    @Test
    fun `cancelling during the body read cancels the call at once`() = runBlocking {
        TestServer().use { server ->
            // Headers arrive, the body is held back for ten seconds: the handler blocks in the body read.
            server.enqueue(MockResponse.Builder().code(200).body(statusJson).bodyDelay(10, TimeUnit.SECONDS).build())
            val job = async(start = CoroutineStart.UNDISPATCHED) { testFactory().statusApi().check(server.base()) }
            server.takeRequest()
            delay(500)

            val started = System.nanoTime()
            withTimeout(4_000) { job.cancelAndJoin() }

            assertTrue(job.isCancelled)
            assertTrue(Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(3), "cancellation took too long")
        }
    }

    @Test
    fun `the response is closed after a normal run`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, "hello")
            val captured = AtomicReference<Response>()
            val client = TestTls.trustingClient()
            val result = client.perform(Request.Builder().url(server.url("/x")).build()) { response ->
                captured.set(response)
                DavResult.Ok(response.body.string())
            }
            assertEquals(DavResult.Ok("hello"), result)
            assertFalse(captured.get().body.source().isOpen, "response body is still open")
        }
    }

    @Test
    fun `the response is closed when the coroutine is cancelled before the handler runs`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, "hello")
            val captured = AtomicReference<Response>()
            val jobRef = AtomicReference<Job>()
            val handlerRan = AtomicReference(false)
            // The interceptor cancels the coroutine right after the answer arrived and before it is handed over.
            val client = TestTls.trustingClient().newBuilder().addInterceptor { chain ->
                val response = chain.proceed(chain.request())
                captured.set(response)
                jobRef.get().cancel()
                response
            }.build()

            val job = launch(start = CoroutineStart.LAZY) {
                client.perform(Request.Builder().url(server.url("/x")).build()) { response ->
                    handlerRan.set(true)
                    DavResult.Ok(response.body.string())
                }
            }
            jobRef.set(job)
            job.start()
            job.join()

            assertTrue(job.isCancelled)
            assertFalse(handlerRan.get(), "the handler must not run for a cancelled coroutine")
            // The response is closed on the OkHttp dispatcher thread (RealCall after the cancel, or onResponse of the
            // bridge), which is not ordered against the end of the job: wait for it with a bound instead of asserting at once.
            awaitClosed(captured.get())
            assertFalse(captured.get().body.source().isOpen, "response body leaked")
        }
    }

    /** Waits until the body of [response] is closed; fails after a generous bound, which only a real leak can reach. */
    private suspend fun awaitClosed(response: Response) {
        withTimeoutOrNull(10_000) {
            while (response.body.source().isOpen) delay(5)
        }
    }

    @Test
    fun `a shielded success handler finishes and delivers its result although the caller is cancelled`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(MockResponse.Builder().code(200).body("payload").bodyDelay(600, TimeUnit.MILLISECONDS).build())
            val client = TestTls.trustingClient()
            val delivered = AtomicReference<DavResult<String>>()
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                delivered.set(
                    client.perform(Request.Builder().url(server.url("/x")).build(), protectSuccess = true) { response ->
                        DavResult.Ok(response.body.string())
                    },
                )
            }
            server.takeRequest()
            delay(200) // the headers are in, the handler waits for the body
            job.cancel()
            job.join()

            assertEquals(DavResult.Ok("payload"), delivered.get())
        }
    }

    @Test
    fun `an unshielded handler is cancelled and delivers nothing`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(MockResponse.Builder().code(200).body("payload").bodyDelay(600, TimeUnit.MILLISECONDS).build())
            val client = TestTls.trustingClient()
            val delivered = AtomicReference<DavResult<String>>()
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                delivered.set(client.perform(Request.Builder().url(server.url("/x")).build()) { DavResult.Ok(it.body.string()) })
            }
            server.takeRequest()
            delay(200)
            job.cancel()
            job.join()
            assertNull(delivered.get())
        }
    }

    @Test
    fun `cancellation is not turned into a failure result`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(MockResponse.Builder().code(200).body(statusJson).headersDelay(10, TimeUnit.SECONDS).build())
            val job = async(start = CoroutineStart.UNDISPATCHED) { testFactory().statusApi().check(server.base()) }
            delay(300)
            job.cancel()
            assertFailsWith<kotlinx.coroutines.CancellationException> { job.await() }
        }
    }

}
