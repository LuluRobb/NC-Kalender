package de.lulurobb.nckalender.remote.http

import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.TestTls
import de.lulurobb.nckalender.remote.testFactory
import de.lulurobb.nckalender.remote.login.AddressCheck
import de.lulurobb.nckalender.remote.login.ServerAddress
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The shared HTTP base: User-Agent, authentication scope, time limits, HTTPS only and certificate checks (SE-01),
 * mapping of network trouble to failure classes (SY-07). Local mock servers only.
 */
class HttpClientsTest {

    private val userAgent = "NC Kalender/0.1.0 (Android 15; Test)"
    private val credentials = RemoteCredentials("alice", "app-pass-123")
    private val statusJson = """{"installed":true,"maintenance":false,"version":"30.0.2.2"}"""

    @Test
    fun `every client sends the same User-Agent and no client of the login steps sends credentials`() = runBlocking {
        TestServer().use { server ->
            val factory = testFactory(userAgent = userAgent)
            server.enqueue(200, statusJson)
            factory.statusApi().check(server.base())
            server.enqueue(200, """{"poll":{"token":"t","endpoint":"${server.url("/poll")}"},"login":"${server.url("/flow/t")}"}""")
            factory.loginFlowApi().start(server.base())
            server.enqueue(404)
            factory.loginFlowApi().poll(server.base(), "t")
            server.enqueue(404)
            factory.wipeApi().check(server.base(), "pw")
            server.enqueue(200)
            factory.appPasswordApi(server.base(), credentials).revoke()

            repeat(5) { index ->
                val request = server.takeRequest()
                assertEquals(userAgent, request.headers["User-Agent"], "request $index")
                val expectsAuth = index == 4
                assertEquals(expectsAuth, request.headers["Authorization"] != null, "authorization of request $index")
            }
        }
    }

    @Test
    fun `the Nextcloud client sends Basic authentication and refuses every other origin before connecting`() = runBlocking {
        TestServer().use { server ->
            TestServer().use { otherPort ->
                val client = OkHttpFactory(TestTls.trustingClient(), userAgent)
                    .nextcloud(server.url("/"), credentials, HttpTimeouts.INTERACTIVE)
                server.enqueue(200)
                client.newCall(Request.Builder().url(server.url("/own")).build()).execute().close()
                // base64 of "alice:app-pass-123"
                assertEquals("Basic YWxpY2U6YXBwLXBhc3MtMTIz", server.takeRequest().headers["Authorization"])

                val foreign = listOf(
                    server.url("/x", host = "127.0.0.1"), // other host name, same server
                    otherPort.url("/x"), // same host name, other port
                )
                for (url in foreign) {
                    val error = runCatching { client.newCall(Request.Builder().url(url).build()).execute() }.exceptionOrNull()
                    assertIs<RefusedAddressException>(error, url.toString())
                    assertEquals(ProtocolIssue.FOREIGN_HOST, error.issue)
                }
                assertEquals(1, server.requestCount)
                assertEquals(0, otherPort.requestCount)
            }
        }
    }

    @Test
    fun `a redirect carrying credentials is never followed by the Nextcloud client`() = runBlocking {
        TestServer().use { server ->
            TestServer().use { elsewhere ->
                val creds = RemoteCredentials("alice", "pw")
                val api = testFactory().davClient(server.base(), creds, { org.kxml2.io.KXmlParser() })
                server.enqueue(302, "", "Location" to elsewhere.url("/remote.php/dav/").toString())
                val result = api.currentUserPrincipal()
                assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNEXPECTED_REDIRECT)), result)
                assertEquals(0, elsewhere.requestCount)
            }
        }
    }

    @Test
    fun `the interactive and background time limits are the planned ones (7_12)`() {
        val factory = OkHttpFactory(OkHttpClient(), userAgent)
        val interactive = factory.anonymous(HttpTimeouts.INTERACTIVE)
        assertEquals(8_000, interactive.connectTimeoutMillis)
        assertEquals(30_000, interactive.readTimeoutMillis)
        assertEquals(60_000, interactive.callTimeoutMillis)
        val background = factory.anonymous(HttpTimeouts.BACKGROUND)
        assertEquals(8_000, background.connectTimeoutMillis)
        assertEquals(60_000, background.readTimeoutMillis)
        assertEquals(0, background.callTimeoutMillis)
        val logout = factory.anonymous(HttpTimeouts.LOGOUT)
        assertEquals(5_000, logout.callTimeoutMillis)
        val theming = factory.anonymous(HttpTimeouts.THEMING)
        assertEquals(8_000, theming.connectTimeoutMillis)
        assertEquals(30_000, theming.readTimeoutMillis)
        assertEquals(60_000, theming.callTimeoutMillis)
    }

    @Test
    fun `the clients share one connection pool and never follow redirects themselves`() {
        val factory = OkHttpFactory(OkHttpClient(), userAgent)
        val anonymous = factory.anonymous(HttpTimeouts.INTERACTIVE)
        val nextcloud = factory.nextcloud(HttpUrl.Builder().scheme("https").host("cloud.example.org").build(), credentials, HttpTimeouts.BACKGROUND)
        val github = factory.github(HttpTimeouts.INTERACTIVE) { true }
        assertTrue(anonymous.connectionPool === nextcloud.connectionPool && nextcloud.connectionPool === github.connectionPool)
        listOf(anonymous, nextcloud, github).forEach {
            assertEquals(false, it.followRedirects)
            assertEquals(false, it.followSslRedirects)
        }
    }

    @Test
    fun `cleartext addresses are refused before any connection`() = runBlocking {
        TestServer(tls = false).use { plain ->
            val result = testFactory().statusApi().check(plain.base())
            assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INSECURE_URL)), result)
            // Also when an address reaches the OkHttp client directly (second guard, SE-01).
            val client = OkHttpFactory(OkHttpClient(), userAgent).anonymous(HttpTimeouts.INTERACTIVE)
            val failure = runCatching { client.newCall(Request.Builder().url(plain.url("/x")).build()).execute() }.exceptionOrNull()
            assertIs<RefusedAddressException>(failure)
            assertEquals(0, plain.requestCount)
        }
    }

    @Test
    fun `an untrusted certificate is a certificate failure and never bypassed`() = runBlocking {
        TestServer().use { server ->
            // The default factory has the platform trust only, which does not know the test certificate.
            val result = RemoteApiFactory(userAgent).statusApi().check(server.base())
            assertEquals(DavResult.Failed(RemoteFailure.Certificate), result)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `a slow answer hits the read limit and is unreachable`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(MockResponse.Builder().code(200).body(statusJson).headersDelay(3, TimeUnit.SECONDS).build())
            val limits = HttpTimeouts(Duration.ofSeconds(5), Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ZERO)
            val result = testFactory().statusApi(limits).check(server.base())
            assertEquals(DavResult.Failed(RemoteFailure.Unreachable), result)
        }
    }

    @Test
    fun `a trickling answer hits the call limit and is unreachable`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(MockResponse.Builder().code(200).body(statusJson).bodyDelay(3, TimeUnit.SECONDS).build())
            val limits = HttpTimeouts(Duration.ofSeconds(5), Duration.ofSeconds(10), Duration.ofSeconds(5), Duration.ofMillis(400))
            val result = testFactory().statusApi(limits).check(server.base())
            assertEquals(DavResult.Failed(RemoteFailure.Unreachable), result)
        }
    }

    @Test
    fun `a dropped connection is unreachable`() = runBlocking {
        TestServer().use { server ->
            repeat(3) { server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build()) }
            val result = testFactory().statusApi().check(server.base())
            assertEquals(DavResult.Failed(RemoteFailure.Unreachable), result)
        }
    }

    @Test
    fun `a closed port is unreachable`() = runBlocking {
        val address = TestServer().use { it.base() }
        val result = testFactory().statusApi().check(address)
        assertEquals(DavResult.Failed(RemoteFailure.Unreachable), result)
    }

    @Test
    fun `a redirect from a login step is not followed (7_12)`() = runBlocking {
        TestServer().use { server ->
            TestServer().use { elsewhere ->
                server.enqueue(302, "", "Location" to elsewhere.url("/index.php/login/v2").toString())
                val result = testFactory().loginFlowApi().start(server.base())
                assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNEXPECTED_REDIRECT)), result)
                assertEquals(0, elsewhere.requestCount)
            }
        }
    }

    @Test
    fun `the normalized address is accepted by the status client unchanged`() = runBlocking {
        TestServer().use { server ->
            val normalized = (ServerAddress.normalize(server.base() + "/index.php/login") as AddressCheck.Valid).baseUrl
            assertEquals(server.base(), normalized)
            server.enqueue(200, statusJson)
            val status = testFactory().statusApi().check(normalized)
            assertEquals(server.base(), (status as DavResult.Ok).value.baseUrl)
        }
    }
}
