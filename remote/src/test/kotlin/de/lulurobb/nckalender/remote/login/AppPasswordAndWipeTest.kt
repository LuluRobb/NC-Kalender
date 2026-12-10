package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.bodyText
import de.lulurobb.nckalender.remote.okValue
import de.lulurobb.nckalender.remote.testFactory
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import java.time.Duration
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Revoking the app password on logout (KO-06) and the remote wipe calls (architektur 7.2). */
class AppPasswordAndWipeTest {

    private val credentials = RemoteCredentials("alice", SECRET)

    @Test
    fun `revoke sends DELETE with Basic authentication and the OCS header`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, """{"ocs":{"meta":{"status":"ok","statuscode":200}}}""")

            assertEquals(DavResult.Ok(Unit), testFactory().appPasswordApi(server.base("/nextcloud"), credentials).revoke())

            val request = server.takeRequest()
            assertEquals("DELETE", request.method)
            assertEquals("/nextcloud/ocs/v2.php/core/apppassword", request.url.encodedPath)
            assertEquals("true", request.headers["OCS-APIRequest"])
            val expected = "Basic " + Base64.getEncoder().encodeToString("alice:$SECRET".toByteArray())
            assertEquals(expected, request.headers["Authorization"])
        }
    }

    @Test
    fun `revoke failures map to the failure classes`() = runBlocking {
        val cases = mapOf(
            401 to RemoteFailure.AuthInvalid,
            403 to RemoteFailure.Forbidden,
            404 to RemoteFailure.NotFound,
            503 to RemoteFailure.ServerError(503),
        )
        for ((code, failure) in cases) {
            TestServer().use { server ->
                server.enqueue(code, "")
                assertEquals(DavResult.Failed(failure), testFactory().appPasswordApi(server.base(), credentials).revoke(), "status $code")
            }
        }
    }

    @Test
    fun `revoke gives up after its own short limit`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(MockResponse.Builder().code(200).headersDelay(3, TimeUnit.SECONDS).build())
            val shortLimit = HttpTimeouts(Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofMillis(300))
            val result = testFactory().appPasswordApi(server.base(), credentials, shortLimit).revoke()
            assertEquals(DavResult.Failed(RemoteFailure.Unreachable), result)
        }
    }

    @Test
    fun `revoke needs an https base`() {
        val error = assertFailsWith<IllegalArgumentException> {
            testFactory().appPasswordApi("not-an-address", credentials)
        }
        assertTrue(!error.message.orEmpty().contains("not-an-address"))
    }

    @Test
    fun `credentials hide their values in text output`() {
        assertTrue(!credentials.toString().contains(SECRET))
        assertTrue(!credentials.toString().contains("alice"))
        assertEquals(RemoteCredentials("alice", SECRET), credentials)
    }

    @Test
    fun `wipe check posts the token and reads true`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, """{"wipe":true}""")

            assertEquals(true, testFactory().wipeApi().check(server.base(), "app pass+1").okValue())

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/index.php/core/wipe/check", request.url.encodedPath)
            assertEquals("token=app+pass%2B1", request.bodyText)
            assertNull(request.headers["Authorization"])
        }
    }

    @Test
    fun `wipe check reads false and treats 404 as no wipe`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, """{"wipe":false}""")
            server.enqueue(404, "[]")
            val api = testFactory().wipeApi()
            assertEquals(false, api.check(server.base(), "pw").okValue())
            assertEquals(false, api.check(server.base(), "pw").okValue())
        }
    }

    @Test
    fun `wipe check classifies the other answers`() = runBlocking {
        val cases = listOf(
            200 to "garbage" to DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE)),
            200 to """{"other":true}""" to DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE)),
            200 to """{"wipe":"true"}""" to DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE)),
            401 to "" to DavResult.Failed(RemoteFailure.AuthInvalid),
            500 to "" to DavResult.Failed(RemoteFailure.ServerError(500)),
        )
        for ((input, expected) in cases) {
            val (code, body) = input
            TestServer().use { server ->
                server.enqueue(code, body)
                assertEquals(expected, testFactory().wipeApi().check(server.base(), "pw"), "status $code body $body")
            }
        }
    }

    @Test
    fun `wipe success posts the token`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, "[]")
            assertEquals(DavResult.Ok(Unit), testFactory().wipeApi().success(server.base(), "pw"))
            val request = server.takeRequest()
            assertEquals("/index.php/core/wipe/success", request.url.encodedPath)
            assertEquals("token=pw", request.bodyText)
        }
    }

    @Test
    fun `wipe calls need an https base`() = runBlocking {
        TestServer(tls = false).use { server ->
            val failure = DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INSECURE_URL))
            assertEquals(failure, testFactory().wipeApi().check(server.base(), "pw"))
            assertEquals(failure, testFactory().wipeApi().success(server.base(), "pw"))
            assertEquals(0, server.requestCount)
        }
    }
}
