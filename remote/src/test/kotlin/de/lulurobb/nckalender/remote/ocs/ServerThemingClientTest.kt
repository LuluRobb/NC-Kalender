package de.lulurobb.nckalender.remote.ocs

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.okValue
import de.lulurobb.nckalender.remote.testFactory
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The theming color from the OCS capabilities (DA-01, DA-07, architektur 9.5). */
class ServerThemingClientTest {

    private val credentials = RemoteCredentials("alice", SECRET)

    private fun capabilities(themingBlock: String?): String {
        val theming = themingBlock?.let { ""","theming":$it""" }.orEmpty()
        return """{"ocs":{"meta":{"status":"ok","statuscode":200},"data":{"version":{"major":35},"capabilities":{"core":{"pollinterval":60}$theming}}}}"""
    }

    private fun themingOf(body: String, code: Int = 200): DavResult<ServerTheming?> = runBlocking {
        TestServer().use { server ->
            server.enqueue(code, body)
            testFactory().serverThemingApi(server.base(), credentials).theming()
        }
    }

    @Test
    fun `sends the OCS headers and Basic authentication to the capabilities path`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, capabilities("""{"color":"#00679E"}"""))

            testFactory().serverThemingApi(server.base("/nextcloud"), credentials).theming()

            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/nextcloud/ocs/v2.php/cloud/capabilities", request.url.encodedPath)
            assertEquals("true", request.headers["OCS-APIRequest"])
            assertEquals("application/json", request.headers["Accept"])
            val expected = "Basic " + Base64.getEncoder().encodeToString("alice:$SECRET".toByteArray())
            assertEquals(expected, request.headers["Authorization"])
        }
    }

    @Test
    fun `reads a six digit color in any case`() {
        assertEquals(0xFF00679E.toInt(), themingOf(capabilities("""{"color":"#00679E"}""")).okValue()?.color)
        assertEquals(0xFF00679E.toInt(), themingOf(capabilities("""{"color":"#00679e"}""")).okValue()?.color)
    }

    @Test
    fun `reads a three digit color`() {
        assertEquals(0xFFAABBCC.toInt(), themingOf(capabilities("""{"color":"#ABC"}""")).okValue()?.color)
        assertEquals(0xFF112233.toInt(), themingOf(capabilities("""{"color":"#123"}""")).okValue()?.color)
    }

    @Test
    fun `a missing theming block is Ok null`() {
        assertNull(themingOf(capabilities(null)).okValue())
    }

    @Test
    fun `an invalid or missing color is Ok with color null`() {
        val colors = listOf(
            """{"color":"red"}""", """{"color":"00679E"}""", """{"color":"#00679"}""", """{"color":"#00679EFF"}""",
            """{"color":"#GG679E"}""", """{"color":""}""", """{"color":12}""", """{"color":null}""", """{"name":"Beispiel"}""", "{}",
        )
        for (block in colors) {
            assertEquals(ServerTheming(color = null), themingOf(capabilities(block)).okValue(), block)
        }
    }

    @Test
    fun `only ASCII hex digits count, fullwidth and other Unicode digits are no color`() {
        // U+FF10 fullwidth zero, U+FF21 fullwidth A, U+0660 Arabic-Indic zero, U+0967 Devanagari one (Character.digit accepts them).
        val colors = listOf("#\uFF10\uFF10\uFF16\uFF17\uFF19\uFF25", "#\uFF21\uFF22\uFF23", "#\u0660\u0660\u0660", "#\u0967\u0967\u0967\u0967\u0967\u0967")
        for (color in colors) {
            assertEquals(ServerTheming(color = null), themingOf(capabilities("""{"color":"$color"}""")).okValue(), color)
        }
    }

    @Test
    fun `a trickling answer hits the call limit and is unreachable`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(MockResponse.Builder().code(200).body(capabilities("""{"color":"#00679E"}""")).bodyDelay(3, TimeUnit.SECONDS).build())
            // Every single read is well inside the read limit; only the limit for the whole call can end this.
            val limits = HttpTimeouts(Duration.ofSeconds(5), Duration.ofSeconds(10), Duration.ofSeconds(5), Duration.ofMillis(400))

            val result = testFactory().serverThemingApi(server.base(), credentials, limits).theming()

            assertEquals(DavResult.Failed(RemoteFailure.Unreachable), result)
        }
    }

    @Test
    fun `a theming block that is not an object counts as missing color`() {
        assertNull(themingOf(capabilities("\"text\"")).okValue())
    }

    @Test
    fun `failures map to the failure classes`() {
        val cases = mapOf(
            401 to RemoteFailure.AuthInvalid,
            403 to RemoteFailure.Forbidden,
            404 to RemoteFailure.NotFound,
            500 to RemoteFailure.ServerError(500),
            503 to RemoteFailure.ServerError(503),
        )
        for ((code, failure) in cases) {
            assertEquals(DavResult.Failed(failure), themingOf("", code), "status $code")
        }
    }

    @Test
    fun `a body that is not JSON or has no capabilities is unreadable`() {
        val unreadable = DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE))
        assertEquals(unreadable, themingOf("<html>maintenance</html>"))
        assertEquals(unreadable, themingOf("[]"))
        assertEquals(unreadable, themingOf("""{"ocs":{"data":{}}}"""))
    }

    @Test
    fun `a body over 2 MB is refused`() {
        val padding = "x".repeat(2 * 1024 * 1024 + 1024)
        val body = capabilities("""{"color":"#00679E","slogan":"$padding"}""")
        assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE)), themingOf(body))
    }

    @Test
    fun `a redirect to a foreign host is refused and nothing is sent there`() = runBlocking {
        TestServer().use { server ->
            TestServer().use { foreign ->
                server.enqueue(302, "", "Location" to foreign.url("/ocs/v2.php/cloud/capabilities").toString())
                val result = testFactory().serverThemingApi(server.base(), credentials).theming()
                assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNEXPECTED_REDIRECT)), result)
                assertEquals(0, foreign.requestCount)
            }
        }
    }

    @Test
    fun `a full Nextcloud 35 theming block yields only the color`() {
        val block = """{
            "name":"Beispiel","productName":"Beispiel","url":"https://example.org","slogan":"Beispiel-Slogan",
            "imprintUrl":"https://example.org/impressum","privacyUrl":"https://example.org/datenschutz",
            "color":"#0082C9","color-text":"#ffffff","color-element":"#0082c9","color-element-bright":"#0082c9",
            "color-element-dark":"#0082c9","logo":"https://example.org/logo.svg","background":"#0082c9",
            "background-text":"#ffffff","background-plain":true,"background-default":false,
            "logoheader":"https://example.org/header.svg","favicon":"https://example.org/favicon.svg"
        }"""
        val result = themingOf(capabilities(block))
        assertEquals(ServerTheming(color = 0xFF0082C9.toInt()), result.okValue())
    }

    @Test
    fun `the result text never contains name or slogan`() {
        val block = """{"name":"Beispiel","slogan":"Beispiel-Slogan","url":"https://example.org","color":"#0082C9"}"""
        val text = themingOf(capabilities(block)).toString()
        assertTrue(!text.contains("Beispiel"))
        assertTrue(!text.contains("example.org"))
        assertTrue(!text.contains("alice"))
        assertTrue(!text.contains(SECRET))
    }

    @Test
    fun `needs an https base`() {
        assertFailsWith<IllegalArgumentException> { testFactory().serverThemingApi("not-an-address", credentials) }
    }
}
