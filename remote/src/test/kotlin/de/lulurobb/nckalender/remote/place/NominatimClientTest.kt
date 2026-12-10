package de.lulurobb.nckalender.remote.place

import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.HostPolicy
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.okValue
import de.lulurobb.nckalender.remote.testFactory
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Place search and reverse lookup against a local mock that stands in for Nominatim (TE-03, SE-01, SE-03, SE-02). */
class NominatimClientTest {

    private val userAgent = "NC Kalender/0.1.0 (Android 15; Test)"
    private val osmUserAgent = "NC Kalender/0.1.0 (+https://github.com/LuluRobb/NC-Kalender)"

    /** The host name `localhost` is allowed; the loopback IP of the same mock counts as a foreign host. */
    private val localOnly = HostPolicy { it == "localhost" }

    private fun api(server: TestServer, host: String = "localhost") =
        testFactory(userAgent = userAgent, nominatimApi = server.url("/", host), nominatimHosts = localOnly).placeApi()

    private fun failed(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))

    private val musterstadt = """
        {"place_id":1,"lat":"52.5200066","lon":"13.4049540","category":"amenity","type":"townhall","name":"Rathaus Musterstadt",
         "display_name":"Rathaus Musterstadt, Marktplatz, Mitte, Musterstadt, 12345, Deutschland",
         "address":{"amenity":"Rathaus Musterstadt","road":"Marktplatz","house_number":"1","postcode":"12345","city":"Musterstadt","country":"Deutschland","country_code":"de"},
         "boundingbox":["52.5190066","52.5210066","13.4039540","13.4059540"]}
    """.trimIndent()

    @Test
    fun `TE-03 search sends the fixed parameters and the umlauts of the query`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, "[]")

            api(server).search("Müllerstraße 5, Köln", "de", null)

            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/search", request.url.encodedPath)
            assertEquals("Müllerstraße 5, Köln", request.url.queryParameter("q"))
            assertTrue(request.url.encodedQuery!!.contains("M%C3%BCllerstra%C3%9Fe"), request.url.encodedQuery)
            assertEquals("jsonv2", request.url.queryParameter("format"))
            assertEquals("1", request.url.queryParameter("addressdetails"))
            assertEquals("5", request.url.queryParameter("limit"))
            assertEquals("de", request.url.queryParameter("accept-language"))
            assertNull(request.url.queryParameter("viewbox"))
            assertNull(request.url.queryParameter("bounded"))
        }
    }

    @Test
    fun `viewbox and bounded are sent only with a box and the numbers use a decimal point`() = runBlocking {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            TestServer().use { server ->
                server.enqueue(200, "[]")

                api(server).search("Rathaus", "de", NominatimViewbox(west = 13.25, south = 52.4, east = 13.5, north = 52.6))

                val request = server.takeRequest()
                assertEquals("13.2500000,52.6000000,13.5000000,52.4000000", request.url.queryParameter("viewbox"))
                assertEquals("0", request.url.queryParameter("bounded"))
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `the request carries the OpenStreetMap User-Agent and no credentials or cookies`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, "[]")
            api(server).search("Rathaus", "de", null)

            val request = server.takeRequest()
            assertEquals(osmUserAgent, request.headers["User-Agent"])
            assertTrue(!request.headers["User-Agent"]!!.contains("Android"))
            assertNull(request.headers["Authorization"])
            assertNull(request.headers["Cookie"])
        }
    }

    @Test
    fun `an answer is read into places with number, address and box`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, "[$musterstadt,{\"lat\":\"1\"}]")

            val places = api(server).search("Rathaus", "de", null).okValue()

            assertEquals(1, places.size)
            val place = places.single()
            assertEquals(52.5200066, place.latitude)
            assertEquals(13.4049540, place.longitude)
            assertEquals("Rathaus Musterstadt", place.name)
            assertEquals("amenity", place.category)
            assertEquals("townhall", place.type)
            assertEquals("de", place.countryCode)
            assertEquals("Marktplatz", place.address["road"])
            assertEquals("Rathaus Musterstadt, Marktplatz, Mitte, Musterstadt, 12345, Deutschland", place.displayName)
            assertEquals(listOf(52.5190066, 52.5210066, 13.4039540, 13.4059540), place.boundingBox)
        }
    }

    @Test
    fun `an empty array and an error object are no hits`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, "[]")
            assertEquals(emptyList(), api(server).search("Nirgendwo", "de", null).okValue())
            server.enqueue(200, """{"error":"Unable to geocode"}""")
            assertEquals(emptyList(), api(server).search("Nirgendwo", "de", null).okValue())
        }
    }

    @Test
    fun `status codes become failure classes`() = runBlocking {
        TestServer().use { server ->
            val api = api(server)
            server.enqueue(429, "", "Retry-After" to "120")
            assertEquals(DavResult.Failed(RemoteFailure.Throttled(120)), api.search("Rathaus", "de", null))
            server.enqueue(403, "blocked")
            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), api.search("Rathaus", "de", null))
            server.enqueue(500)
            assertEquals(DavResult.Failed(RemoteFailure.ServerError(500, null)), api.search("Rathaus", "de", null))
            server.enqueue(509, "", "Retry-After" to "30")
            assertEquals(DavResult.Failed(RemoteFailure.ServerError(509, 30)), api.search("Rathaus", "de", null))
            server.enqueue(418)
            assertEquals(DavResult.Failed(RemoteFailure.Rejected(418)), api.search("Rathaus", "de", null))
        }
    }

    @Test
    fun `an unreadable answer is a protocol failure`() = runBlocking {
        TestServer().use { server ->
            val api = api(server)
            server.enqueue(200, "<html>nope</html>")
            assertEquals(failed(ProtocolIssue.UNREADABLE), api.search("Rathaus", "de", null))
            server.enqueue(200, """{"unexpected":true}""")
            assertEquals(failed(ProtocolIssue.UNREADABLE), api.search("Rathaus", "de", null))
            server.enqueue(200, "\"text\"")
            assertEquals(failed(ProtocolIssue.UNREADABLE), api.search("Rathaus", "de", null))
        }
    }

    @Test
    fun `an answer over two megabytes is not read`() = runBlocking {
        TestServer().use { server ->
            val item = """{"lat":"1.0","lon":"2.0","display_name":"${"x".repeat(60)}"}"""
            server.enqueue(200, "[" + List(40_000) { item }.joinToString(",") + "]")

            assertEquals(failed(ProtocolIssue.UNREADABLE), api(server).search("Rathaus", "de", null))
        }
    }

    @Test
    fun `a redirect is not followed`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(302, "", "Location" to server.url("/other").toString())

            val result = api(server).search("Rathaus", "de", null)

            assertEquals(failed(ProtocolIssue.UNEXPECTED_REDIRECT), result)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `the loopback alias is a foreign host and nothing is sent`() = runBlocking {
        TestServer().use { server ->
            val result = api(server, host = "127.0.0.1").search("Rathaus", "de", null)

            assertEquals(failed(ProtocolIssue.FOREIGN_HOST), result)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `a cleartext address is refused before a connection is made`() = runBlocking {
        TestServer(tls = false).use { server ->
            val result = api(server).search("Rathaus", "de", null)

            assertEquals(failed(ProtocolIssue.INSECURE_URL), result)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `the real host names are the only ones of the default policies`() {
        assertTrue(NominatimHostPolicy.allows("nominatim.openstreetmap.org"))
        assertTrue(NominatimHostPolicy.allows("Nominatim.OpenStreetMap.org"))
        listOf("openstreetmap.org", "tile.openstreetmap.org", "evil.nominatim.openstreetmap.org", "nominatim.openstreetmap.org.evil.com", "tiles.openfreemap.org")
            .forEach { assertTrue(!NominatimHostPolicy.allows(it), it) }
        assertTrue(TileHostPolicy.allows("tiles.openfreemap.org"))
        listOf("openfreemap.org", "evil.openfreemap.org", "tiles.openfreemap.org.evil.com", "nominatim.openstreetmap.org", "tile.openstreetmap.org")
            .forEach { assertTrue(!TileHostPolicy.allows(it), it) }
    }

    @Test
    fun `the real policies allow the https port 443 only`() {
        assertTrue(NominatimHostPolicy.allowsPort(443))
        assertTrue(TileHostPolicy.allowsPort(443))
        listOf(80, 8080, 8443, 444, 0).forEach {
            assertTrue(!NominatimHostPolicy.allowsPort(it), "nominatim $it")
            assertTrue(!TileHostPolicy.allowsPort(it), "tiles $it")
        }
    }

    @Test
    fun `a policy that refuses the port stops the request before a connection is made`() = runBlocking {
        TestServer().use { server ->
            val noPort = object : HostPolicy {
                override fun allows(host: String): Boolean = host == "localhost"

                override fun allowsPort(port: Int): Boolean = false
            }
            val api = testFactory(userAgent = userAgent, nominatimApi = server.url("/", "localhost"), nominatimHosts = noPort).placeApi()

            assertEquals(failed(ProtocolIssue.FOREIGN_HOST), api.search("Rathaus", "de", null))
            assertEquals(0, server.requestCount)
        }
    }

    // ---- reverse ----

    @Test
    fun `reverse sends the fixed parameters with a decimal point whatever the device language`() = runBlocking {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            TestServer().use { server ->
                server.enqueue(200, musterstadt)

                val place = api(server).reverse(52.52, -13.405, "de").okValue()!!

                val request = server.takeRequest()
                assertEquals("/reverse", request.url.encodedPath)
                assertEquals("52.5200000", request.url.queryParameter("lat"))
                assertEquals("-13.4050000", request.url.queryParameter("lon"))
                assertEquals("jsonv2", request.url.queryParameter("format"))
                assertEquals("1", request.url.queryParameter("addressdetails"))
                assertEquals("18", request.url.queryParameter("zoom"))
                assertEquals("de", request.url.queryParameter("accept-language"))
                assertEquals(osmUserAgent, request.headers["User-Agent"])
                assertEquals("Rathaus Musterstadt", place.name)
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `reverse without an address is null and a failed answer is a failure`() = runBlocking {
        TestServer().use { server ->
            val api = api(server)
            server.enqueue(200, """{"error":"Unable to geocode"}""")
            assertNull(api.reverse(0.0, 0.0, "de").okValue())
            server.enqueue(200, """{"lat":"1.0"}""")
            assertEquals(failed(ProtocolIssue.MISSING_FIELD), api.reverse(0.0, 0.0, "de"))
            server.enqueue(200, "[]")
            assertEquals(failed(ProtocolIssue.UNREADABLE), api.reverse(0.0, 0.0, "de"))
            server.enqueue(429)
            assertEquals(DavResult.Failed(RemoteFailure.Throttled(null)), api.reverse(0.0, 0.0, "de"))
        }
    }

    // ---- the call factory for the map library ----

    private fun tiles(server: TestServer) = testFactory(userAgent = userAgent, tileHosts = localOnly).mapTileCallFactory()

    private fun get(url: okhttp3.HttpUrl, userAgent: String? = null): Request =
        Request.Builder().url(url).apply { if (userAgent != null) header("User-Agent", userAgent) }.build()

    @Test
    fun `the tile call factory replaces the User-Agent of the map library`() {
        TestServer().use { server ->
            server.enqueue(200, "{}")

            tiles(server).newCall(get(server.url("/styles/liberty"), "MapLibre/13.8.0 (Android)")).execute().use { }

            val request = server.takeRequest()
            assertEquals(osmUserAgent, request.headers["User-Agent"])
            assertNull(request.headers["Authorization"])
        }
    }

    @Test
    fun `the tile call factory refuses a foreign host before connecting`() {
        TestServer().use { server ->
            val error = assertFailsWith<IOException> { tiles(server).newCall(get(server.url("/", "127.0.0.1"))).execute() }

            assertEquals(ProtocolIssue.FOREIGN_HOST, error.message)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `the tile call factory refuses http before connecting`() {
        TestServer(tls = false).use { server ->
            val error = assertFailsWith<IOException> { tiles(server).newCall(get(server.url("/"))).execute() }

            assertEquals(ProtocolIssue.INSECURE_URL, error.message)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `the tile call factory does not follow a redirect`() {
        TestServer().use { server ->
            server.enqueue(302, "", "Location" to server.url("/other").toString())

            tiles(server).newCall(get(server.url("/"))).execute().use { response -> assertEquals(302, response.code) }

            assertEquals(1, server.requestCount)
        }
    }
}
