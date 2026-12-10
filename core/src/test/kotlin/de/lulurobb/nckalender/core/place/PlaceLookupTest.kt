package de.lulurobb.nckalender.core.place

import de.lulurobb.nckalender.core.settings.InMemorySettingsStore
import de.lulurobb.nckalender.core.sync.FakeConnectivity
import de.lulurobb.nckalender.model.place.GeoBounds
import de.lulurobb.nckalender.model.place.GeoPoint
import de.lulurobb.nckalender.model.place.PlaceHit
import de.lulurobb.nckalender.model.place.PlaceResult
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.place.NominatimPlace
import de.lulurobb.nckalender.remote.place.NominatimViewbox
import de.lulurobb.nckalender.remote.place.PlaceApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Place search and reverse lookup with the usage policy of Nominatim (TE-03), over a fake [PlaceApi]. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaceLookupTest {

    private class FakeApi : PlaceApi {
        var searchAnswer: DavResult<List<NominatimPlace>> = DavResult.Ok(emptyList())
        var reverseAnswer: DavResult<NominatimPlace?> = DavResult.Ok(null)
        val searches = mutableListOf<Triple<String, String, NominatimViewbox?>>()
        val reverses = mutableListOf<Triple<Double, Double, String>>()
        val startTimes = mutableListOf<Long>()
        var clock: () -> Long = { 0 }

        override suspend fun search(query: String, language: String, near: NominatimViewbox?): DavResult<List<NominatimPlace>> {
            searches += Triple(query, language, near)
            startTimes += clock()
            return searchAnswer
        }

        override suspend fun reverse(latitude: Double, longitude: Double, language: String): DavResult<NominatimPlace?> {
            reverses += Triple(latitude, longitude, language)
            startTimes += clock()
            return reverseAnswer
        }
    }

    private val api = FakeApi()
    private val connectivity = FakeConnectivity(true)
    private var now = 1_000L
    private var language = "de"

    private var store = InMemorySettingsStore()

    private fun lookup(spacer: RequestSpacer = RequestSpacer(0) { now }, clock: () -> Long = { now }) =
        PlaceLookup({ api }, connectivity, { language }, spacer, clock, store)

    private fun place(
        road: String = "Musterstraße",
        number: String = "12",
        lat: Double = 52.5,
        box: List<Double>? = listOf(52.4, 52.6, 13.3, 13.5),
    ) = NominatimPlace(
        latitude = lat,
        longitude = 13.4,
        displayName = "$road $number, Mitte, Musterstadt, 12345, Deutschland",
        name = null,
        category = "place",
        type = "house",
        countryCode = "de",
        address = mapOf("road" to road, "house_number" to number, "postcode" to "12345", "city" to "Musterstadt"),
        boundingBox = box,
    )

    @Test
    fun `TE-03 a query under three characters finds nothing without a request`() = runTest {
        val lookup = lookup()

        assertEquals(PlaceResult.EMPTY, lookup.search("", null))
        assertEquals(PlaceResult.EMPTY, lookup.search("ab", null))
        assertEquals(PlaceResult.EMPTY, lookup.search("  ab  ", null))
        assertEquals(0, api.searches.size)
        lookup.search(" abc ", null)
        assertEquals(listOf("abc"), api.searches.map { it.first })
    }

    @Test
    fun `the query is trimmed and cut to 200 characters`() = runTest {
        lookup().search("  " + "a".repeat(300) + "  ", null)

        assertEquals("a".repeat(200), api.searches.single().first)
    }

    @Test
    fun `offline answers offline without a request`() = runTest {
        connectivity.set(false)
        val lookup = lookup()

        assertEquals(PlaceResult.OFFLINE, lookup.search("Musterstraße", null))
        assertEquals(PlaceResult.OFFLINE, lookup.reverse(GeoPoint(52.5, 13.4)))
        assertEquals(0, api.searches.size + api.reverses.size)
    }

    @Test
    fun `places become hits with short address, display name, point and box`() = runTest {
        api.searchAnswer = DavResult.Ok(listOf(place(), place(road = "Gartenweg", number = "3", box = null)))

        val result = lookup().search("Muster", null)

        assertEquals(
            PlaceResult(
                listOf(
                    PlaceHit(
                        label = "Musterstraße 12, 12345 Musterstadt",
                        detail = "Musterstraße 12, Mitte, Musterstadt, 12345, Deutschland",
                        point = GeoPoint(52.5, 13.4),
                        bounds = GeoBounds(south = 52.4, west = 13.3, north = 52.6, east = 13.5),
                    ),
                    PlaceHit("Gartenweg 3, 12345 Musterstadt", "Gartenweg 3, Mitte, Musterstadt, 12345, Deutschland", GeoPoint(52.5, 13.4), null),
                ),
            ),
            result,
        )
    }

    @Test
    fun `hits with the same label appear once`() = runTest {
        api.searchAnswer = DavResult.Ok(listOf(place(lat = 52.5), place(lat = 52.51), place(road = "MUSTERSTRASSE"), place(road = "musterstraße")))

        val result = lookup().search("Muster", null)

        assertEquals(listOf("Musterstraße 12, 12345 Musterstadt", "MUSTERSTRASSE 12, 12345 Musterstadt"), result.hits.map { it.label })
        assertEquals(52.5, result.hits.first().point.latitude)
    }

    @Test
    fun `no hit is an empty result, not a failure`() = runTest {
        assertEquals(PlaceResult.EMPTY, lookup().search("Nirgendwo", null))
    }

    @Test
    fun `the box goes to the service`() = runTest {
        lookup().search("Muster", GeoBounds(south = 52.4, west = 13.3, north = 52.6, east = 13.5))

        assertEquals(NominatimViewbox(west = 13.3, south = 52.4, east = 13.5, north = 52.6), api.searches.single().third)
    }

    // ---- cache ----

    @Test
    fun `the same search again is answered from the cache`() = runTest {
        api.searchAnswer = DavResult.Ok(listOf(place()))
        val lookup = lookup()

        val first = lookup.search("Muster", null)
        val second = lookup.search("  Muster ", null)

        assertEquals(first, second)
        assertEquals(1, api.searches.size)
    }

    @Test
    fun `a nothing found answer is cached too`() = runTest {
        val lookup = lookup()
        lookup.search("Nirgendwo", null)
        lookup.search("Nirgendwo", null)

        assertEquals(1, api.searches.size)
    }

    @Test
    fun `another query, another language or another box is a new request, a box within two decimals is not`() = runTest {
        val lookup = lookup()
        lookup.search("Muster", null)
        lookup.search("Muster 2", null)
        language = "en"
        lookup.search("Muster", null)
        language = "de"
        val box = GeoBounds(52.401, 13.301, 52.601, 13.501)
        lookup.search("Muster", box)
        lookup.search("Muster", box.copy(south = 52.4012, east = 13.5014))
        lookup.search("Muster", box.copy(south = 52.43))

        assertEquals(5, api.searches.size)
        assertEquals(listOf("de", "de", "en", "de", "de"), api.searches.map { it.second })
    }

    @Test
    fun `reverse uses the coordinates rounded to five decimals and caches them`() = runTest {
        api.reverseAnswer = DavResult.Ok(place())
        val lookup = lookup()

        val first = lookup.reverse(GeoPoint(52.123456, 13.654321))
        val second = lookup.reverse(GeoPoint(52.1234561, 13.6543209))
        language = "en"
        lookup.reverse(GeoPoint(52.123456, 13.654321))

        assertEquals(first, second)
        assertEquals(listOf("Musterstraße 12, 12345 Musterstadt"), first.hits.map { it.label })
        assertEquals(listOf(Triple(52.12346, 13.65432, "de"), Triple(52.12346, 13.65432, "en")), api.reverses)
    }

    @Test
    fun `reverse without an address is an empty result and an invalid point sends nothing`() = runTest {
        val lookup = lookup()

        assertEquals(PlaceResult.EMPTY, lookup.reverse(GeoPoint(0.0, 0.0)))
        assertEquals(PlaceResult.EMPTY, lookup.reverse(GeoPoint(91.0, 0.0)))
        assertEquals(PlaceResult.EMPTY, lookup.reverse(GeoPoint(0.0, Double.NaN)))
        assertEquals(1, api.reverses.size)
    }

    @Test
    fun `the cache keeps the last 50 answers`() = runTest {
        val lookup = lookup()
        repeat(51) { lookup.search("query $it", null) }
        assertEquals(51, api.searches.size)

        lookup.search("query 50", null)
        assertEquals(51, api.searches.size)
        lookup.search("query 0", null)
        assertEquals(52, api.searches.size)
    }

    // ---- failures ----

    @Test
    fun `no connection is offline and is not cached`() = runTest {
        api.searchAnswer = DavResult.Failed(RemoteFailure.Unreachable)
        val lookup = lookup()

        assertEquals(PlaceResult.OFFLINE, lookup.search("Muster", null))
        assertEquals(PlaceResult.OFFLINE, lookup.search("Muster", null))
        assertEquals(2, api.searches.size)
        api.searchAnswer = DavResult.Ok(listOf(place()))
        assertEquals(1, lookup.search("Muster", null).hits.size)
    }

    @Test
    fun `another failure is failed, is not cached and does not pause`() = runTest {
        val lookup = lookup()
        for (failure in listOf(RemoteFailure.ServerError(500), RemoteFailure.Certificate, RemoteFailure.Protocol(ProtocolIssue.UNREADABLE), RemoteFailure.Rejected(400))) {
            api.searchAnswer = DavResult.Failed(failure)
            assertEquals(PlaceResult.FAILED, lookup.search("Muster", null), failure.toString())
        }

        assertEquals(4, api.searches.size)
    }

    @Test
    fun `a block pauses all requests for ten minutes`() = runTest {
        val blocks = listOf(
            DavResult.Failed(RemoteFailure.Throttled(null)),
            DavResult.Failed(RemoteFailure.Forbidden),
            DavResult.Failed(RemoteFailure.Rejected(418)),
            DavResult.Failed(RemoteFailure.ServerError(509)),
        )
        for (block in blocks) {
            api.searches.clear()
            api.reverses.clear()
            now = 1_000
            val lookup = lookup()
            api.searchAnswer = block

            assertEquals(PlaceResult.FAILED, lookup.search("Muster", null), block.toString())
            assertEquals(1, api.searches.size)

            now = 1_000 + 599_999
            assertEquals(PlaceResult.FAILED, lookup.search("Anderes", null))
            assertEquals(PlaceResult.FAILED, lookup.reverse(GeoPoint(1.0, 2.0)))
            assertEquals(1, api.searches.size + api.reverses.size, block.toString())

            now = 1_000 + 600_000
            api.searchAnswer = DavResult.Ok(listOf(place()))
            assertEquals(1, lookup.search("Anderes", null).hits.size, block.toString())
            assertEquals(2, api.searches.size)
        }
    }

    @Test
    fun `Retry-After longer than ten minutes extends the pause, a shorter one does not shorten it`() = runTest {
        api.searchAnswer = DavResult.Failed(RemoteFailure.Throttled(1_800))
        val lookup = lookup()
        lookup.search("Muster", null)

        now = 1_000 + 1_799_999
        assertEquals(PlaceResult.FAILED, lookup.search("Anderes", null))
        assertEquals(1, api.searches.size)
        now = 1_000 + 1_800_000
        api.searchAnswer = DavResult.Ok(listOf(place()))
        assertEquals(1, lookup.search("Anderes", null).hits.size)
        assertEquals(2, api.searches.size)
    }

    @Test
    fun `a short Retry-After still pauses for ten minutes`() = runTest {
        api.searchAnswer = DavResult.Failed(RemoteFailure.Throttled(5))
        val lookup = lookup()
        lookup.search("Muster", null)

        now = 1_000 + 599_999
        assertEquals(PlaceResult.FAILED, lookup.search("Anderes", null))
        assertEquals(1, api.searches.size)
    }

    @Test
    fun `the pause is at most 24 hours`() = runTest {
        api.searchAnswer = DavResult.Failed(RemoteFailure.Throttled(10_000_000))
        val lookup = lookup()
        lookup.search("Muster", null)

        now = 1_000 + 86_399_999
        assertEquals(PlaceResult.FAILED, lookup.search("Anderes", null))
        assertEquals(1, api.searches.size)
        now = 1_000 + 86_400_000
        api.searchAnswer = DavResult.Ok(listOf(place()))
        assertEquals(1, lookup.search("Anderes", null).hits.size)
    }

    @Test
    fun `a request that waited in the queue sees a pause that began meanwhile`() = runTest {
        val spacer = RequestSpacer(1_100) { currentTime }
        api.clock = { currentTime }
        api.searchAnswer = DavResult.Failed(RemoteFailure.Throttled(null))
        val lookup = lookup(spacer) { currentTime }
        val results = mutableListOf<PlaceResult>()

        val jobs = (1..3).map { n -> launch { results += lookup.search("query $n", null) } }
        jobs.forEach { it.join() }

        assertEquals(1, api.searches.size)
        assertEquals(List(3) { PlaceResult.FAILED }, results)
    }

    @Test
    fun `requests keep the gap of the spacer`() = runTest {
        val spacer = RequestSpacer(1_100) { currentTime }
        api.clock = { currentTime }
        val lookup = lookup(spacer) { currentTime }

        val jobs = (1..3).map { n -> launch { lookup.search("query $n", null) } }
        jobs.forEach { it.join() }

        assertEquals(listOf(0L, 1_100L, 2_200L), api.startTimes)
    }

    // ---- Cache before offline and pause, doubling pause kept in the settings (TE-03) ----

    @Test
    fun `a cached answer is given offline and during a pause`() = runTest {
        api.searchAnswer = DavResult.Ok(listOf(place()))
        val lookup = lookup()
        val first = lookup.search("Muster", null)
        assertEquals(1, api.searches.size)

        connectivity.set(false)
        assertEquals(first, lookup.search("Muster", null))
        assertEquals(PlaceResult.OFFLINE, lookup.search("Anderes", null))

        connectivity.set(true)
        api.searchAnswer = DavResult.Failed(RemoteFailure.Throttled(null))
        assertEquals(PlaceResult.FAILED, lookup.search("Noch eins", null))
        assertEquals(first, lookup.search("Muster", null))
        assertEquals(2, api.searches.size)
    }

    @Test
    fun `a repeated refusal doubles the pause up to 24 hours and a success resets it`() = runTest {
        api.searchAnswer = DavResult.Failed(RemoteFailure.Forbidden)
        val lookup = lookup()
        var length = 600_000L
        repeat(9) { n ->
            lookup.search("Muster $n", null)
            assertEquals(length, store.settings.value.placePauseMillis, "refusal $n")
            assertEquals(now + length, store.settings.value.placePausedUntil)
            // Still blocked inside the pause, and a second refusal during it does not double again.
            now += length - 1
            assertEquals(PlaceResult.FAILED, lookup.search("Muster x$n", null))
            assertEquals(length, store.settings.value.placePauseMillis)
            now += 1
            length = (length * 2).coerceAtMost(PlaceLookup.MAX_PAUSE_MILLIS)
        }
        assertEquals(PlaceLookup.MAX_PAUSE_MILLIS, store.settings.value.placePauseMillis)

        api.searchAnswer = DavResult.Ok(listOf(place()))
        now = store.settings.value.placePausedUntil!!
        assertEquals(1, lookup.search("Erfolg", null).hits.size)
        assertEquals(0L, store.settings.value.placePauseMillis)
        assertEquals(null, store.settings.value.placePausedUntil)

        api.searchAnswer = DavResult.Failed(RemoteFailure.Forbidden)
        lookup.search("Wieder", null)
        assertEquals(PlaceLookup.PAUSE_MILLIS, store.settings.value.placePauseMillis)
    }

    @Test
    fun `the pause survives a new lookup on the same settings`() = runTest {
        api.searchAnswer = DavResult.Failed(RemoteFailure.Throttled(null))
        lookup().search("Muster", null)
        assertEquals(1, api.searches.size)

        // A restart: new lookup object, same stored settings.
        now += 599_999
        assertEquals(PlaceResult.FAILED, lookup().search("Anderes", null))
        assertEquals(1, api.searches.size)

        // Doubling continues after the restart.
        now += 1
        lookup().search("Anderes", null)
        assertEquals(1_200_000L, store.settings.value.placePauseMillis)
    }

    @Test
    fun `a pause that ends more than 24 hours ahead means the clock was set back and no longer counts`() = runTest {
        store.update { it.copy(placePausedUntil = now + 10 * PlaceLookup.MAX_PAUSE_MILLIS, placePauseMillis = 600_000L) }

        lookup().search("Muster", null)

        assertEquals(1, api.searches.size)
    }
}
