package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.account.AccountRecord
import de.lulurobb.nckalender.core.occurrence.OccEnv
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.github.GitHubHostPolicy
import de.lulurobb.nckalender.remote.http.HostPolicy
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.kxml2.io.KXmlParser
import java.net.InetAddress
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The upload through the real `OkHttpDavClient` against a local HTTPS server (7.5 step 3, 7.12): headers, preconditions, the
 * ETag of the answer and the reaction to status codes. The server is a plain mock with a throw-away certificate made in
 * memory; nothing here is a real address or a real secret.
 *
 * The `:remote` factory has no public way to trust a test certificate (the production clients always use the platform
 * trust, SE-01), so the test reaches its internal constructor by reflection, as `:remote`'s own tests do directly.
 */
class UploadEndToEndTest {

    private val held = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").addSubjectAlternativeName("127.0.0.1").build()
    private val certificates = HandshakeCertificates.Builder().heldCertificate(held).addTrustedCertificate(held.certificate).build()

    private class Env(val occ: OccEnv, val server: MockWebServer, val dav: DavClient, val uploader: QueueUploader) : AutoCloseable {
        val account = AccountRecord(
            serverUrl = "https://localhost", loginName = "user", userId = "user", displayName = null,
            principalHref = "/remote.php/dav/principals/users/user/", calendarHomeHref = "/remote.php/dav/calendars/user/",
            userAddresses = emptyList(), defaultCalendarHref = null, lastUsedCalendarHref = null, serverVersion = null,
            state = AccountState.ACTIVE, createdAt = Instant.EPOCH,
        )

        suspend fun upload(): UploadResult = uploader.upload(UploadContext(dav, account, SyncTrigger.PERIODIC))

        fun request(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: fail("no request arrived at the mock server")

        override fun close() {
            server.close()
            occ.close()
        }
    }

    private fun env(): Env {
        val server = MockWebServer()
        server.useHttps(certificates.sslSocketFactory())
        server.protocols = listOf(Protocol.HTTP_1_1)
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val trusting = OkHttpClient.Builder().sslSocketFactory(certificates.sslSocketFactory(), certificates.trustManager).build()
        val constructor = RemoteApiFactory::class.java.getDeclaredConstructor(
            OkHttpClient::class.java, String::class.java, HttpUrl::class.java, HostPolicy::class.java, Function0::class.java,
        )
        constructor.isAccessible = true
        val now: () -> Instant = Instant::now
        val factory = constructor.newInstance(trusting, "NC Kalender/test (Android 15; Test)", "https://api.github.com/".toHttpUrl(), GitHubHostPolicy, now)
        val base = "https://localhost:${server.port}"
        val dav = factory.davClient(base, RemoteCredentials("user", "app-password"), XmlParserFactory { KXmlParser() }, HttpTimeouts.INTERACTIVE)
        val occ = OccEnv()
        return Env(occ, server, dav, QueueUploader(occ.store, occ.clock, occ.reader))
    }

    private fun etagResponse(code: Int, etag: String?): MockResponse {
        val builder = MockResponse.Builder().code(code)
        if (etag != null) builder.addHeader("ETag", etag)
        return builder.build()
    }

    @Test
    fun `SY-04 a create is sent with If-None-Match, the text as UTF-8 and the ETag of the answer is stored`() = runTest {
        env().use { e ->
            val id = e.occ.local(event("a", "Café meeting"))
            val href = e.occ.store.storedObject(id)!!.href
            e.server.enqueue(etagResponse(201, "\"etag-1\""))

            val result = e.upload()

            assertEquals(1, result.uploaded)
            val request = e.request()
            assertEquals("PUT", request.method)
            assertEquals(href, request.url.encodedPath)
            assertEquals("*", request.headers["If-None-Match"])
            assertNull(request.headers["If-Match"])
            assertNull(request.headers["x-nc-scheduling"])
            assertTrue(request.headers["Content-Type"]!!.startsWith("text/calendar"))
            assertTrue(request.body!!.utf8().contains("SUMMARY:Café meeting"))
            assertNotNull(request.headers["Authorization"])
            assertEquals(ObjectState.CLEAN, e.occ.store.storedObject(id)!!.state)
            assertEquals("\"etag-1\"", e.occ.store.storedObject(id)!!.etag)
        }
    }

    @Test
    fun `M5 a 412 with identical server content is a lost answer and gives no conflict`() = runTest {
        env().use { e ->
            val id = e.occ.server(event("a", "Original"))
            val edited = event("a", "Edited")
            e.occ.store.applyLocalEdit(id, edited, ObjectDerived(), e.occ.clock.now())
            e.server.enqueue(MockResponse.Builder().code(412).build())
            e.server.enqueue(MockResponse.Builder().code(200).addHeader("ETag", "\"etag-2\"").body(edited).build())

            val result = e.upload()

            assertEquals(0, result.newConflicts)
            val put = e.request()
            assertEquals("PUT", put.method)
            assertNotNull(put.headers["If-Match"])
            assertEquals("GET", e.request().method)
            val row = e.occ.store.storedObject(id)!!
            assertEquals(ObjectState.CLEAN, row.state)
            assertEquals("\"etag-2\"", row.etag)
        }
    }

    @Test
    fun `7-5 a delete is sent with If-Match and a 204 removes the tombstone`() = runTest {
        env().use { e ->
            val id = e.occ.server(event("a", "To delete"))
            val etag = e.occ.store.storedObject(id)!!.etag
            e.occ.store.deleteLocally(id, e.occ.clock.now())
            e.server.enqueue(MockResponse.Builder().code(204).build())

            val result = e.upload()

            assertEquals(1, result.uploaded)
            val request = e.request()
            assertEquals("DELETE", request.method)
            assertEquals(etag, request.headers["If-Match"])
            assertNull(e.occ.store.storedObject(id))
        }
    }

    @Test
    fun `7-8 a 422 rejects the object, a 507 ends only the upload phase and a 503 ends the run`() = runTest {
        env().use { e ->
            val first = e.occ.local(event("a", "Rejected"))
            e.server.enqueue(MockResponse.Builder().code(422).build())
            val rejected = e.upload()
            assertEquals(1, rejected.newRejected)
            assertEquals(ObjectState.REJECTED, e.occ.store.storedObject(first)!!.state)
            assertEquals(422, e.occ.store.storedObject(first)!!.rejectStatus)

            val second = e.occ.local(event("b", "Quota"))
            e.server.enqueue(MockResponse.Builder().code(507).build())
            val full = e.upload()
            assertEquals(SyncProblem.STORAGE_FULL, full.problem)
            assertEquals(ObjectState.PENDING, e.occ.store.storedObject(second)!!.state)

            e.server.enqueue(MockResponse.Builder().code(503).build())
            val maintenance = e.upload()
            assertNotNull(maintenance.abort)
            assertEquals(ObjectState.PENDING, e.occ.store.storedObject(second)!!.state)
        }
    }
}
