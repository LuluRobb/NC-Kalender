package de.lulurobb.nckalender.remote.avatar

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.testFactory
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okio.Buffer
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The avatar client (KO-12): request shape, answer classes, content checks, limits and guards. */
class AvatarClientTest {

    private val credentials = RemoteCredentials("alice", SECRET)
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)

    private fun reply(
        bytes: ByteArray,
        type: String? = "image/png",
        vararg headers: Pair<String, String>,
        code: Int = 200,
    ): MockResponse {
        val builder = MockResponse.Builder().code(code).body(Buffer().write(bytes))
        if (type != null) builder.addHeader("Content-Type", type)
        headers.forEach { (name, value) -> builder.addHeader(name, value) }
        return builder.build()
    }

    private fun fetch(response: MockResponse, userId: String = "alice", etag: String? = null): DavResult<AvatarAnswer> = runBlocking {
        TestServer().use { server ->
            server.enqueue(response)
            testFactory().avatarApi(server.base(), credentials).avatar(userId, etag)
        }
    }

    private fun image(result: DavResult<AvatarAnswer>): AvatarAnswer.Image =
        (result as DavResult.Ok).value as AvatarAnswer.Image

    private fun protocol(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))

    @Test
    fun `sends the request shape and Basic authentication`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(reply(png))
            testFactory().avatarApi(server.base("/nextcloud"), credentials).avatar("alice", null)

            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/nextcloud/index.php/avatar/alice/512", request.url.encodedPath)
            assertEquals("image/png, image/jpeg", request.headers["Accept"])
            assertNull(request.headers["If-None-Match"])
            val expected = "Basic " + Base64.getEncoder().encodeToString("alice:$SECRET".toByteArray())
            assertEquals(expected, request.headers["Authorization"])
        }
    }

    @Test
    fun `200 PNG is an image with etag verbatim`() {
        val answer = image(fetch(reply(png, "image/png", "ETag" to "\"abc123\"")))
        assertTrue(png.contentEquals(answer.bytes))
        assertEquals("image/png", answer.mime)
        assertEquals("\"abc123\"", answer.etag)
        assertTrue(answer.custom)
    }

    @Test
    fun `201 JPEG with content type parameters and weak etag`() {
        val answer = image(fetch(reply(jpeg, "Image/JPEG; charset=binary", "ETag" to "W/\"x1\"", code = 201)))
        assertTrue(jpeg.contentEquals(answer.bytes))
        assertEquals("image/jpeg", answer.mime)
        assertEquals("W/\"x1\"", answer.etag)
    }

    @Test
    fun `image without etag has null etag`() {
        assertNull(image(fetch(reply(png))).etag)
    }

    @Test
    fun `custom header 1 and missing are custom images`() {
        assertTrue(image(fetch(reply(png, "image/png", "X-NC-IsCustomAvatar" to "1"))).custom)
        assertTrue(image(fetch(reply(png))).custom)
    }

    @Test
    fun `custom header 0 is generated and keeps only the etag`() {
        val result = fetch(reply(png, "image/png", "X-NC-IsCustomAvatar" to "0", "ETag" to "\"g\""))
        assertEquals(DavResult.Ok(AvatarAnswer.Generated("\"g\"")), result)
    }

    @Test
    fun `304 echoes If-None-Match verbatim`() = runBlocking {
        for (etag in listOf("\"abc\"", "W/\"abc\"", "abc")) {
            TestServer().use { server ->
                server.enqueue(MockResponse.Builder().code(304).build())
                val result = testFactory().avatarApi(server.base(), credentials).avatar("alice", etag)
                assertEquals(DavResult.Ok(AvatarAnswer.NotModified), result)
                assertEquals(etag, server.takeRequest().headers["If-None-Match"])
            }
        }
    }

    @Test
    fun `404 is NotFound`() {
        assertEquals(DavResult.Ok(AvatarAnswer.NotFound), fetch(MockResponse.Builder().code(404).build()))
    }

    @Test
    fun `failures map to the failure classes`() {
        val cases = mapOf(
            401 to RemoteFailure.AuthInvalid,
            403 to RemoteFailure.Forbidden,
            500 to RemoteFailure.ServerError(500),
            503 to RemoteFailure.ServerError(503),
        )
        for ((code, failure) in cases) {
            assertEquals(DavResult.Failed(failure), fetch(MockResponse.Builder().code(code).build()), "status $code")
        }
    }

    @Test
    fun `SVG and HTML content types are refused`() {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".toByteArray()
        assertEquals(protocol(ProtocolIssue.UNREADABLE), fetch(reply(svg, "image/svg+xml")))
        assertEquals(protocol(ProtocolIssue.UNREADABLE), fetch(reply("<html></html>".toByteArray(), "text/html")))
        assertEquals(protocol(ProtocolIssue.UNREADABLE), fetch(reply(png, null)))
    }

    @Test
    fun `right content type with wrong magic bytes is refused`() {
        assertEquals(protocol(ProtocolIssue.UNREADABLE), fetch(reply("<svg/>".toByteArray(), "image/png")))
        assertEquals(protocol(ProtocolIssue.UNREADABLE), fetch(reply(png, "image/jpeg")))
        assertEquals(protocol(ProtocolIssue.UNREADABLE), fetch(reply(jpeg, "image/png")))
        assertEquals(protocol(ProtocolIssue.UNREADABLE), fetch(reply(byteArrayOf(), "image/png")))
    }

    @Test
    fun `a body over 2 MB is refused and exactly 2 MB is accepted`() {
        val limit = 2 * 1024 * 1024
        val big = png.copyOf(limit + 1024)
        assertEquals(protocol(ProtocolIssue.TOO_LARGE), fetch(reply(big)))
        assertEquals(limit, image(fetch(reply(png.copyOf(limit)))).bytes.size)
    }

    @Test
    fun `an oversize chunked body without length is refused`() {
        val big = Buffer().write(png).write(ByteArray(2 * 1024 * 1024 + 1024))
        val response = MockResponse.Builder().code(200).addHeader("Content-Type", "image/png").body(big).chunkedBody(big, 8192).build()
        assertEquals(protocol(ProtocolIssue.TOO_LARGE), fetch(response))
    }

    @Test
    fun `a redirect to a foreign host is refused and nothing is sent there`() = runBlocking {
        TestServer().use { server ->
            TestServer().use { foreign ->
                server.enqueue(302, "", "Location" to foreign.url("/index.php/avatar/alice/512").toString())
                val result = testFactory().avatarApi(server.base(), credentials).avatar("alice", null)
                assertEquals(protocol(ProtocolIssue.UNEXPECTED_REDIRECT), result)
                assertEquals(0, foreign.requestCount)
            }
        }
    }

    @Test
    fun `the user id is one encoded path segment`() = runBlocking {
        val ids = mapOf(
            "a b" to "a%20b",
            "a@b.de" to "a@b.de",
            "a.b" to "a.b",
            "a/b" to "a%2Fb",
            "a?b#c" to "a%3Fb%23c",
        )
        for ((id, encoded) in ids) {
            TestServer().use { server ->
                server.enqueue(reply(png))
                testFactory().avatarApi(server.base(), credentials).avatar(id, null)
                assertEquals("/index.php/avatar/$encoded/512", server.takeRequest().url.encodedPath, id)
            }
        }
    }

    @Test
    fun `dot segments and empty user ids send nothing`() = runBlocking {
        TestServer().use { server ->
            val api = testFactory().avatarApi(server.base(), credentials)
            for (id in listOf("", ".", "..")) {
                assertEquals(protocol(ProtocolIssue.INVALID_REQUEST), api.avatar(id, null), id)
            }
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `an http base is refused`() {
        assertFailsWith<IllegalArgumentException> { testFactory().avatarApi("http://localhost:8080", credentials) }
        assertFailsWith<IllegalArgumentException> { testFactory().avatarApi("not-an-address", credentials) }
    }

    @Test
    fun `toString hides bytes etag and user id`() {
        val image = AvatarAnswer.Image(png, "image/png", "\"secret-etag\"", true)
        val generated = AvatarAnswer.Generated("\"secret-etag\"")
        for (text in listOf(image.toString(), generated.toString())) {
            assertTrue(!text.contains("secret-etag"), text)
            assertTrue(!text.contains("alice"), text)
            assertTrue(!text.contains("137"), text)
        }
        val result = fetch(reply(png, "image/png", "ETag" to "\"secret-etag\""), userId = "alice-the-user").toString()
        assertTrue(!result.contains("secret-etag") && !result.contains("alice-the-user"))
    }
}
