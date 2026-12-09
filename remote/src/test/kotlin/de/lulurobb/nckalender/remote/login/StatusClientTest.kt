package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.okValue
import de.lulurobb.nckalender.remote.testFactory
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** `status.php` check (KO-02, KO-05, SE-01, architektur 7.2 step 2). */
class StatusClientTest {

    private val okJson = """{"installed":true,"maintenance":false,"needsDbUpgrade":false,"version":"30.0.2.2","versionstring":"30.0.2","productname":"Nextcloud"}"""

    private fun failed(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))

    @Test
    fun `a Nextcloud answer gives the base address and the version`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, okJson)
            val status = testFactory().statusApi().check(server.base()).okValue()

            assertEquals(ServerStatus(server.base(), "30.0.2.2", maintenance = false, needsDbUpgrade = false, hostChanged = false), status)
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/status.php", request.url.encodedPath)
            assertNull(request.headers["Authorization"])
        }
    }

    @Test
    fun `a sub path is kept in the request and in the base address`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, okJson)
            val status = testFactory().statusApi().check(server.base("/nextcloud")).okValue()

            assertEquals(server.base("/nextcloud"), status.baseUrl)
            assertEquals("/nextcloud/status.php", server.takeRequest().url.encodedPath)
        }
    }

    @Test
    fun `maintenance mode is reported as a successful answer with the flag`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, """{"installed":true,"maintenance":true,"needsDbUpgrade":false,"version":"30.0.2.2"}""")
            val status = testFactory().statusApi().check(server.base()).okValue()
            assertEquals(true, status.maintenance)
        }
    }

    @Test
    fun `answers that are not a Nextcloud status are classified`() = runBlocking {
        val cases = listOf(
            200 to "<html><body>Welcome</body></html>",
            200 to """{"installed":true,"maintenance":false}""",
            200 to """{"installed":true,"version":"10.14.0.1","productname":"ownCloud"}""",
            200 to """{"installed":true,"version":"","maintenance":false}""",
            200 to """{"installed":false,"maintenance":false}""",
            200 to """{"maintenance":false}""",
            200 to """{"installed":"true"}""",
            200 to """["installed"]""",
            200 to "",
        )
        for ((code, body) in cases) {
            TestServer().use { server ->
                server.enqueue(code, body)
                assertEquals(failed(ProtocolIssue.NOT_NEXTCLOUD), testFactory().statusApi().check(server.base()), "body: $body")
            }
        }
    }

    @Test
    fun `error statuses map to the failure classes`() = runBlocking {
        val cases = mapOf(
            404 to RemoteFailure.NotFound,
            403 to RemoteFailure.Forbidden,
            401 to RemoteFailure.AuthInvalid,
            503 to RemoteFailure.ServerError(503),
            500 to RemoteFailure.ServerError(500),
            429 to RemoteFailure.Throttled(null),
        )
        for ((code, failure) in cases) {
            TestServer().use { server ->
                server.enqueue(code, "<html>error</html>")
                assertEquals(DavResult.Failed(failure), testFactory().statusApi().check(server.base()), "status $code")
            }
        }
    }

    @Test
    fun `a redirect from https to https is followed and the end address becomes the base`() = runBlocking {
        TestServer().use { first ->
            TestServer().use { second ->
                first.enqueue(301, "", "Location" to second.url("/cloud/status.php").toString())
                second.enqueue(200, okJson)

                val status = testFactory().statusApi().check(first.base()).okValue()

                assertEquals(second.base("/cloud"), status.baseUrl)
                assertEquals(true, status.hostChanged)
                assertEquals("/status.php", first.takeRequest().url.encodedPath)
                assertEquals("/cloud/status.php", second.takeRequest().url.encodedPath)
            }
        }
    }

    @Test
    fun `a relative redirect target is resolved against the request`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(308, "", "Location" to "/nextcloud/status.php")
            server.enqueue(200, okJson)
            val status = testFactory().statusApi().check(server.base()).okValue()
            assertEquals(server.base("/nextcloud"), status.baseUrl)
        }
    }

    @Test
    fun `a redirect from https to http is refused and nothing is sent there`() = runBlocking {
        TestServer().use { server ->
            TestServer(tls = false).use { plain ->
                server.enqueue(302, "", "Location" to plain.url("/status.php").toString())
                val result = testFactory().statusApi().check(server.base())
                assertEquals(failed(ProtocolIssue.INSECURE_URL), result)
                assertEquals(0, plain.requestCount)
            }
        }
    }

    @Test
    fun `at most five redirects are followed`() = runBlocking {
        TestServer().use { server ->
            repeat(6) { server.enqueue(302, "", "Location" to server.url("/hop${it + 1}/status.php").toString()) }
            server.enqueue(200, okJson)
            assertEquals(failed(ProtocolIssue.TOO_MANY_REDIRECTS), testFactory().statusApi().check(server.base()))
            assertEquals(6, server.requestCount)
        }
    }

    @Test
    fun `exactly five redirects still work`() = runBlocking {
        TestServer().use { server ->
            repeat(5) { server.enqueue(302, "", "Location" to server.url("/hop${it + 1}/status.php").toString()) }
            server.enqueue(200, okJson)
            val status = testFactory().statusApi().check(server.base()).okValue()
            assertEquals(server.base("/hop5"), status.baseUrl)
        }
    }

    @Test
    fun `a redirect that ends somewhere else than status php is not trusted`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(302, "", "Location" to "/login")
            server.enqueue(200, okJson)
            assertEquals(failed(ProtocolIssue.UNEXPECTED_REDIRECT), testFactory().statusApi().check(server.base()))
        }
    }

    @Test
    fun `a redirect without target is unexpected`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(302)
            assertEquals(failed(ProtocolIssue.UNEXPECTED_REDIRECT), testFactory().statusApi().check(server.base()))
        }
    }

    @Test
    fun `a themed product name is still a Nextcloud`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, """{"installed":true,"maintenance":false,"version":"30.0.2.2","productname":"Example Cloud"}""")
            assertEquals("30.0.2.2", testFactory().statusApi().check(server.base()).okValue().version)
        }
    }

    @Test
    fun `user info of a redirect target is not kept in the base address`() = runBlocking {
        TestServer().use { first ->
            TestServer().use { second ->
                val withUser = second.url("/cloud/status.php").newBuilder().username("bob").password("pw-in-url").build()
                first.enqueue(301, "", "Location" to withUser.toString())
                second.enqueue(200, okJson)

                val status = testFactory().statusApi().check(first.base()).okValue()

                assertEquals(second.base("/cloud"), status.baseUrl)
                assertEquals(false, status.baseUrl.contains("pw-in-url"))
                assertEquals(false, status.baseUrl.contains("@"))
            }
        }
    }

    @Test
    fun `a query on the redirect target is dropped`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(302, "", "Location" to "/cloud/status.php?token=abc#frag")
            server.enqueue(200, okJson)
            assertEquals(server.base("/cloud"), testFactory().statusApi().check(server.base()).okValue().baseUrl)
        }
    }

    @Test
    fun `an oversized or hostile body is classified without a crash`() = runBlocking {
        val deep = "[".repeat(1_500_000)
        val huge = """{"installed":true,"version":"1","pad":"${"x".repeat(3_000_000)}"}"""
        for (body in listOf(deep, huge, "{".repeat(200_000))) {
            TestServer().use { server ->
                server.enqueue(200, body)
                assertEquals(failed(ProtocolIssue.NOT_NEXTCLOUD), testFactory().statusApi().check(server.base()))
            }
        }
    }
}
