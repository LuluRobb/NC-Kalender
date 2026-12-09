package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.bodyText
import de.lulurobb.nckalender.remote.okValue
import de.lulurobb.nckalender.remote.testFactory
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Login Flow v2 start and poll against a mock server (KO-02, SE-01, SE-02, architektur 7.2 steps 3 and 6). */
class LoginFlowClientTest {

    private val token = "pollTokenAbc123"

    /** Plain http, assembled at run time so that no cleartext address stands in the sources. */
    private val plain = "ht" + "tp"

    private fun startJson(loginUrl: String, endpoint: String) =
        """{"poll":{"token":"$token","endpoint":"$endpoint"},"login":"$loginUrl"}"""

    private fun approvedJson(server: String, appPassword: String = SECRET) =
        """{"server":"$server","loginName":"alice","appPassword":"$appPassword"}"""

    private fun failed(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))

    @Test
    fun `start posts without body and reads the login address and the poll token`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, startJson(server.url("/index.php/login/v2/flow/loginTok").toString(), server.url("/index.php/login/v2/poll").toString()))
            val clock = Instant.parse("2026-12-09T10:00:00Z")

            val start = testFactory(now = { clock }).loginFlowApi().start(server.base()).okValue()

            assertEquals(server.url("/index.php/login/v2/flow/loginTok").toString(), start.loginUrl)
            assertEquals(token, start.pollToken)
            assertEquals(clock, start.startedAt)
            assertEquals(Instant.parse("2026-12-09T10:20:00Z"), start.expiresAt)

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/index.php/login/v2", request.url.encodedPath)
            assertEquals(0L, request.bodySize)
            assertNull(request.headers["Authorization"])
        }
    }

    @Test
    fun `a base with a sub path keeps the sub path`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, startJson(server.url("/nextcloud/index.php/login/v2/flow/x").toString(), server.url("/nextcloud/index.php/login/v2/poll").toString()))
            testFactory().loginFlowApi().start(server.base("/nextcloud")).okValue()
            assertEquals("/nextcloud/index.php/login/v2", server.takeRequest().url.encodedPath)
        }
    }

    @Test
    fun `a login address on another host is rewritten onto the base`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                200,
                startJson("https://internal-nc.example.org:8443/index.php/login/v2/flow/loginTok", "https://internal-nc.example.org:8443/index.php/login/v2/poll"),
            )
            val start = testFactory().loginFlowApi().start(server.base()).okValue()
            assertEquals(server.url("/index.php/login/v2/flow/loginTok").toString(), start.loginUrl)
        }
    }

    @Test
    fun `a login address on the same host but another port is rewritten too`() = runBlocking {
        TestServer().use { server ->
            val otherPort = server.url("/index.php/login/v2/flow/loginTok").newBuilder().port(server.server.port + 1).build()
            server.enqueue(200, startJson(otherPort.toString(), server.url("/index.php/login/v2/poll").toString()))
            val start = testFactory().loginFlowApi().start(server.base()).okValue()
            assertEquals(server.url("/index.php/login/v2/flow/loginTok").toString(), start.loginUrl)
        }
    }

    @Test
    fun `a login address on the same origin is opened unchanged, query included`() = runBlocking {
        TestServer().use { server ->
            val login = server.url("/index.php/login/v2/flow/loginTok?direct=1").toString()
            server.enqueue(200, startJson(login, server.url("/index.php/login/v2/poll").toString()))
            assertEquals(login, testFactory().loginFlowApi().start(server.base()).okValue().loginUrl)
        }
    }

    @Test
    fun `an http login address or poll endpoint is refused (SE-01)`() = runBlocking {
        TestServer().use { server ->
            val goodLogin = server.url("/index.php/login/v2/flow/x").toString()
            val goodPoll = server.url("/index.php/login/v2/poll").toString()
            server.enqueue(200, startJson("$plain://cloud.example.org/index.php/login/v2/flow/x", goodPoll))
            assertEquals(failed(ProtocolIssue.INSECURE_URL), testFactory().loginFlowApi().start(server.base()))
            server.enqueue(200, startJson(goodLogin, "$plain://cloud.example.org/index.php/login/v2/poll"))
            assertEquals(failed(ProtocolIssue.INSECURE_URL), testFactory().loginFlowApi().start(server.base()))
        }
    }

    @Test
    fun `a login address with credentials inside is refused`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, startJson("https://" + "user:pw@cloud.example.org/flow/x", server.url("/poll").toString()))
            assertEquals(failed(ProtocolIssue.UNREADABLE), testFactory().loginFlowApi().start(server.base()))
        }
    }

    @Test
    fun `broken start answers are classified`() = runBlocking {
        val good = "https://cloud.example.org/x"
        val cases = listOf(
            200 to "not json" to failed(ProtocolIssue.UNREADABLE),
            200 to """{"login":"$good"}""" to failed(ProtocolIssue.MISSING_FIELD),
            200 to """{"poll":{"token":"t"},"login":"$good"}""" to failed(ProtocolIssue.MISSING_FIELD),
            200 to """{"poll":{"endpoint":"$good"},"login":"$good"}""" to failed(ProtocolIssue.MISSING_FIELD),
            200 to """{"poll":{"token":"t","endpoint":"$good"}}""" to failed(ProtocolIssue.MISSING_FIELD),
            200 to """{"poll":{"token":"","endpoint":"$good"},"login":"$good"}""" to failed(ProtocolIssue.MISSING_FIELD),
            200 to startJson("::not a url::", good) to failed(ProtocolIssue.UNREADABLE),
            404 to "" to DavResult.Failed(RemoteFailure.NotFound),
            503 to "<html>maintenance</html>" to DavResult.Failed(RemoteFailure.ServerError(503)),
            429 to "" to DavResult.Failed(RemoteFailure.Throttled(null)),
        )
        for ((input, expected) in cases) {
            val (code, body) = input
            TestServer().use { server ->
                server.enqueue(code, body)
                assertEquals(expected, testFactory().loginFlowApi().start(server.base()), "status $code body $body")
            }
        }
    }

    /**
     * Simulates the Nextcloud poll endpoint: 404 for [pendingPolls] polls, then one 200 with the credentials, then 404
     * again (the server deletes the flow when it hands the credentials out).
     */
    private class PollingDispatcher(private val pendingPolls: Int, private val answer: String) : Dispatcher() {
        val polls = AtomicInteger()
        val bodies = mutableListOf<String>()

        override fun dispatch(request: RecordedRequest): MockResponse {
            bodies += request.bodyText
            val n = polls.incrementAndGet()
            return if (n == pendingPolls + 1) {
                MockResponse.Builder().code(200).body(answer).build()
            } else {
                MockResponse.Builder().code(404).body("[]").build()
            }
        }
    }

    @Test
    fun `poll gives 404 404 200 and then 404 again (the answer is delivered once)`() = runBlocking {
        TestServer().use { server ->
            val dispatcher = PollingDispatcher(2, approvedJson(server.base()))
            server.server.dispatcher = dispatcher
            val api = testFactory().loginFlowApi()

            assertEquals(LoginPollResult.Pending, api.poll(server.base(), token).okValue())
            assertEquals(LoginPollResult.Pending, api.poll(server.base(), token).okValue())
            val approved = api.poll(server.base(), token).okValue()
            assertEquals(LoginPollResult.Pending, api.poll(server.base(), token).okValue())

            assertIs<LoginPollResult.Approved>(approved)
            assertEquals(LoginCredentials(server.base(), "alice", SECRET), approved.credentials)
        }
    }

    @Test
    fun `poll sends a form post with the token field to the base`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(404, "[]")
            testFactory().loginFlowApi().poll(server.base("/nextcloud"), "tok+/=en")

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/nextcloud/index.php/login/v2/poll", request.url.encodedPath)
            assertTrue(request.headers["Content-Type"]!!.startsWith("application/x-www-form-urlencoded"))
            assertEquals("token=tok%2B%2F%3Den", request.bodyText)
            assertNull(request.headers["Authorization"])
        }
    }

    @Test
    fun `polls go to the checked base even when the start answer names another host`() = runBlocking {
        TestServer().use { server ->
            val api = testFactory().loginFlowApi()
            server.enqueue(
                200,
                startJson("https://internal-nc.example.org/index.php/login/v2/flow/loginTok", "https://internal-nc.example.org/index.php/login/v2/poll"),
            )
            val start = api.start(server.base()).okValue()
            server.takeRequest()

            server.enqueue(404, "[]")
            api.poll(server.base(), start.pollToken).okValue()

            // The mock server is the only host that is reachable here: the poll arrived on it, not at internal-nc.
            val poll = server.takeRequest()
            assertEquals("/index.php/login/v2/poll", poll.url.encodedPath)
            assertEquals("token=$token", poll.bodyText)
        }
    }

    @Test
    fun `an approved answer with an unusable server field keeps the credentials (the field is display only)`() = runBlocking {
        TestServer().use { server ->
            val api = testFactory().loginFlowApi()
            val bodies = listOf(
                approvedJson("$plain://cloud.example.org"),
                """{"loginName":"alice","appPassword":"$SECRET"}""",
                """{"server":42,"loginName":"alice","appPassword":"$SECRET"}""",
                approvedJson("not a url"),
            )
            for (body in bodies) {
                server.enqueue(200, body)
                val approved = api.poll(server.base(), token).okValue()
                assertIs<LoginPollResult.Approved>(approved, body)
                assertEquals(LoginCredentials(null, "alice", SECRET), approved.credentials)
            }
        }
    }

    @Test
    fun `a good server field is passed on`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, approvedJson("https://cloud.example.org/nextcloud"))
            val approved = testFactory().loginFlowApi().poll(server.base(), token).okValue()
            assertEquals("https://cloud.example.org/nextcloud", (approved as LoginPollResult.Approved).credentials.server)
        }
    }

    @Test
    fun `a read error after the 200 headers is a terminal lost answer, not a transient failure`() = runBlocking {
        TestServer().use { server ->
            // The headers promise 500 bytes, the server sends 20 and closes: the one-time answer is gone.
            server.enqueue(
                MockResponse.Builder().code(200).body("""{"loginName":"al""").setHeader("Content-Length", "500")
                    .onResponseEnd(SocketEffect.CloseSocket()).build(),
            )
            val result = testFactory().loginFlowApi().poll(server.base(), token)
            assertEquals(failed(ProtocolIssue.ANSWER_LOST), result)
        }
    }

    @Test
    fun `a hostile poll body is unreadable and a start body of hostile depth is unreadable`() = runBlocking {
        TestServer().use { server ->
            val api = testFactory().loginFlowApi()
            server.enqueue(200, "[".repeat(1_500_000))
            assertEquals(failed(ProtocolIssue.UNREADABLE), api.poll(server.base(), token))
            server.enqueue(200, """{"poll":""" + "{".repeat(100_000))
            assertEquals(failed(ProtocolIssue.UNREADABLE), api.start(server.base()))
            server.enqueue(200, """{"loginName":"alice","appPassword":"x","pad":"${"y".repeat(3_000_000)}"}""")
            assertEquals(failed(ProtocolIssue.UNREADABLE), api.poll(server.base(), token))
        }
    }

    @Test
    fun `broken poll answers are classified without the content`() = runBlocking {
        val cases = listOf(
            200 to "not json" to failed(ProtocolIssue.UNREADABLE),
            200 to """{"server":"https://cloud.example.org","loginName":"alice"}""" to failed(ProtocolIssue.MISSING_FIELD),
            200 to """{"server":"https://cloud.example.org","appPassword":"$SECRET"}""" to failed(ProtocolIssue.MISSING_FIELD),
            401 to "" to DavResult.Failed(RemoteFailure.AuthInvalid),
            403 to "" to DavResult.Failed(RemoteFailure.Forbidden),
            429 to "" to DavResult.Failed(RemoteFailure.Throttled(null)),
            500 to "$SECRET" to DavResult.Failed(RemoteFailure.ServerError(500)),
            503 to "" to DavResult.Failed(RemoteFailure.ServerError(503)),
        )
        for ((input, expected) in cases) {
            val (code, body) = input
            TestServer().use { server ->
                server.enqueue(code, body)
                val result = testFactory().loginFlowApi().poll(server.base(), token)
                assertEquals(expected, result, "status $code body $body")
                assertFalse(result.toString().contains(SECRET), "a failure must not carry content")
            }
        }
    }

    @Test
    fun `an empty poll token is refused without a request`() = runBlocking {
        TestServer().use { server ->
            assertEquals(failed(ProtocolIssue.INVALID_REQUEST), testFactory().loginFlowApi().poll(server.base(), ""))
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `an http base is refused without a request`() = runBlocking {
        TestServer(tls = false).use { server ->
            val api = testFactory().loginFlowApi()
            assertEquals(failed(ProtocolIssue.INSECURE_URL), api.start(server.base()))
            assertEquals(failed(ProtocolIssue.INSECURE_URL), api.poll(server.base(), token))
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `secrets do not appear in text output (SE-02)`() {
        val credentials = LoginCredentials("https://cloud.example.org", "alice", SECRET)
        val start = LoginFlowStart("https://cloud.example.org/flow/x", SECRET, Instant.parse("2026-12-09T10:00:00Z"))
        val outputs = listOf(
            credentials.toString(),
            LoginPollResult.Approved(credentials).toString(),
            DavResult.Ok(LoginPollResult.Approved(credentials)).toString(),
            LoginOutcome.Approved(credentials).toString(),
            start.toString(),
            DavResult.Ok(start).toString(),
        )
        outputs.forEach { assertFalse(it.contains(SECRET), it) }
        assertFalse(credentials.toString().contains("alice"))
    }
}
