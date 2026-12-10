package de.lulurobb.nckalender.ui.map

import de.lulurobb.nckalender.core.place.PlaceLookup
import de.lulurobb.nckalender.core.place.RequestSpacer
import de.lulurobb.nckalender.core.sync.NoOpConnectivityMonitor
import de.lulurobb.nckalender.model.place.DeviceFix
import de.lulurobb.nckalender.model.place.GeoBounds
import de.lulurobb.nckalender.model.place.GeoPoint
import de.lulurobb.nckalender.model.place.PlaceHit
import de.lulurobb.nckalender.model.place.PlaceResult
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.place.NominatimPlace
import de.lulurobb.nckalender.remote.place.NominatimViewbox
import de.lulurobb.nckalender.remote.place.PlaceApi
import de.lulurobb.nckalender.state.FakeAppPlatform
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** TE-03: start, search, hit list, address lookup with pause, "Mein Standort" and the messages of the map screen. */
@OptIn(ExperimentalCoroutinesApi::class)
class LocationPickerModelTest {

    private val town = GeoPoint(49.4, 8.7)
    private val townBounds = GeoBounds(49.39, 8.69, 49.41, 8.71)
    private val hit = PlaceHit("Marktplatz 1, Musterstadt", "Marktplatz 1, Altstadt, Musterstadt, Deutschland", town, townBounds)
    private val other = PlaceHit("Hauptstraße 5, Musterdorf", "Hauptstraße 5, Musterdorf, Deutschland", GeoPoint(49.5, 8.9), null)

    /** The fake platform that also records the search area, and holds a search back while [gate] is set. */
    private class Recording(val fake: FakeAppPlatform) : AppPlatform by fake {
        val near = mutableListOf<GeoBounds?>()
        var gate: CompletableDeferred<Unit>? = null

        /** Answers of [placeAt], one per call in order: the call waits for its deferred (null: answers at once). */
        val reverseGates = ArrayDeque<CompletableDeferred<PlaceResult>>()
        var locationReads = 0

        override suspend fun searchPlaces(query: String, near: GeoBounds?): PlaceResult {
            this.near += near
            gate?.await()
            return fake.searchPlaces(query, near)
        }

        override suspend fun placeAt(point: GeoPoint): PlaceResult {
            val own = reverseGates.removeFirstOrNull() ?: return fake.placeAt(point)
            fake.reversePoints += point
            return own.await()
        }

        override suspend fun currentLocation(): DeviceFix {
            locationReads++
            return fake.currentLocation()
        }
    }

    private fun TestScope.model(
        platform: Recording,
        text: String = "",
        debounce: Long = 600,
    ): LocationPickerModel = LocationPickerModel(platform, backgroundScope, text, debounce, clock = { testScheduler.currentTime })

    private fun withModel(
        text: String = "",
        prepare: FakeAppPlatform.() -> Unit = {},
        block: suspend TestScope.(LocationPickerModel, Recording) -> Unit,
    ) = runTest(StandardTestDispatcher()) {
        val fake = FakeAppPlatform().apply(prepare)
        val platform = Recording(fake)
        val model = model(platform, text)
        runCurrent()
        block(model, platform)
    }

    private suspend fun TestScope.pause(millis: Long = 650) {
        advanceTimeBy(millis)
        runCurrent()
    }

    /** The user moved the map to [point] at [zoom]. */
    private fun LocationPickerModel.pan(point: GeoPoint, zoom: Double = 17.0) = onCameraIdle(MapCamera(point, zoom), null, byUser = true)

    // ---- start ----

    @Test
    fun `text in the form is searched once and the map jumps to the first hit`() = withModel(
        text = "Marktplatz 1 Musterstadt",
        prepare = { places = listOf(hit, other) },
    ) { model, platform ->
        assertEquals(listOf("Marktplatz 1 Musterstadt"), platform.fake.placeQueries)
        val state = model.state.value
        assertEquals("Marktplatz 1 Musterstadt", state.query)
        val move = assertNotNull(state.move)
        assertEquals(townBounds, move.bounds)
        assertEquals(MapCamera(town, 16.0), move.camera)
        assertEquals(hit.label, state.candidate)
        assertFalse(state.showHits)
        assertFalse(state.searching)
        assertTrue(state.canApply)
        pause()
        assertTrue(platform.fake.reversePoints.isEmpty())
    }

    @Test
    fun `a hit without bounds is shown at zoom 16`() = withModel(text = "Hauptstraße 5", prepare = { places = listOf(other) }) { model, _ ->
        val move = assertNotNull(model.state.value.move)
        assertNull(move.bounds)
        assertEquals(16.0, move.camera.zoom)
        assertEquals(other.point, move.camera.center)
    }

    @Test
    fun `a web address, short text and empty text are not searched`() {
        for (text in listOf("https://example.org/ort", "ftp://example.org", "www.example.org", "ab", "", "   ", "x".repeat(201))) {
            withModel(text = text, prepare = { places = listOf(hit) }) { model, platform ->
                assertTrue(platform.fake.placeQueries.isEmpty(), "searched: '$text'")
                assertNull(model.state.value.move)
                // The field holds at most the 200 characters that could go out.
                assertEquals(text.take(200), model.state.value.query)
            }
        }
    }

    @Test
    fun `the longest text of 200 characters is still searched`() = withModel(text = "x".repeat(200), prepare = { places = listOf(hit) }) { _, platform ->
        assertEquals(1, platform.fake.placeQueries.size)
    }

    @Test
    fun `without text the map stays on the overview of Germany and the position is not read`() = withModel { model, platform ->
        val state = model.state.value
        assertNull(state.move)
        assertNull(state.candidate)
        assertEquals(LocationPickerModel.OVERVIEW, state.camera)
        assertEquals(MapCamera(GeoPoint(51.16, 10.45), 5.0), state.camera)
        pause()
        assertEquals(0, platform.locationReads)
        assertTrue(platform.fake.reversePoints.isEmpty())
    }

    @Test
    fun `text without a hit leaves the map on the overview`() = withModel(text = "Nirgendwo", prepare = { places = emptyList() }) { model, platform ->
        assertEquals(1, platform.fake.placeQueries.size)
        assertNull(model.state.value.move)
        assertNull(model.state.value.candidate)
        assertEquals(0, platform.locationReads)
    }

    @Test
    fun `the first move of the start does not animate, a chosen hit does`() = withModel(
        text = "Marktplatz 1",
        prepare = { places = listOf(hit, other) },
    ) { model, _ ->
        assertFalse(assertNotNull(model.state.value.move).animate)
        model.chooseHit(other)
        assertTrue(assertNotNull(model.state.value.move).animate)
    }

    @Test
    fun `offline at the start sets the flag`() = withModel(text = "Marktplatz 1", prepare = { placesOffline = true }) { model, _ ->
        assertTrue(model.state.value.offline)
        assertNull(model.state.value.move)
    }

    // ---- connectivity: the device's Internet, not the sync state ----

    @Test
    fun `a Nextcloud server out of reach does not make the map offline`() = withModel(
        prepare = { syncOverview.value = syncOverview.value.copy(offline = true) },
    ) { model, _ ->
        assertFalse(model.state.value.offline)
    }

    @Test
    fun `no Internet at the start and later changes follow the platform flag`() = withModel(
        prepare = { internetAvailable.value = false },
    ) { model, platform ->
        assertTrue(model.state.value.offline)
        platform.fake.internetAvailable.value = true
        runCurrent()
        assertFalse(model.state.value.offline)
        platform.fake.internetAvailable.value = false
        runCurrent()
        assertTrue(model.state.value.offline)
    }

    @Test
    fun `a request that found no connection keeps the offline flag until a request works or the network returns`() = withModel(
        prepare = { placesOffline = true },
    ) { model, platform ->
        model.pan(town)
        pause()
        assertTrue(model.state.value.offline)
        // The platform flag says "online" meanwhile: the failed request still counts until the connection is reported again.
        platform.fake.internetAvailable.value = false
        runCurrent()
        platform.fake.internetAvailable.value = true
        runCurrent()
        assertFalse(model.state.value.offline)
    }

    @Test
    fun `a map that failed loads again when the connection is back`() = withModel(
        prepare = { internetAvailable.value = false },
    ) { model, platform ->
        model.onMapFailed()
        assertTrue(model.state.value.mapFailed)
        platform.fake.internetAvailable.value = true
        runCurrent()
        assertFalse(model.state.value.mapFailed)
        assertFalse(model.state.value.offline)
    }

    // ---- search ----

    @Test
    fun `typing sends no request`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        model.onQuery("Mark")
        model.onQuery("Marktplatz")
        pause(5_000)
        assertTrue(platform.fake.placeQueries.isEmpty())
        assertEquals("Marktplatz", model.state.value.query)
    }

    @Test
    fun `submitting fewer than 3 characters only shows a message`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        model.onQuery(" ab ")
        model.submitSearch()
        runCurrent()
        assertTrue(platform.fake.placeQueries.isEmpty())
        assertEquals(PickerMessage.SEARCH_SHORT, model.state.value.message)
        model.onQuery("abc")
        assertNull(model.state.value.message)
    }

    @Test
    fun `a submitted search shows the hits`() = withModel(prepare = { places = listOf(hit, other) }) { model, platform ->
        model.onQuery("  Marktplatz ")
        model.submitSearch()
        assertTrue(model.state.value.searching)
        runCurrent()
        val state = model.state.value
        assertEquals(listOf("Marktplatz"), platform.fake.placeQueries)
        assertEquals(listOf(hit, other), state.hits)
        assertTrue(state.showHits)
        assertFalse(state.searching)
        assertNull(state.message)
    }

    @Test
    fun `the visible area goes along with the search only when the map is zoomed in`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        val area = GeoBounds(49.0, 8.0, 50.0, 9.0)
        model.onQuery("Marktplatz")
        model.onCameraIdle(MapCamera(town, 12.0), area, byUser = false)
        model.submitSearch()
        runCurrent()
        model.onCameraIdle(MapCamera(town, 5.0), area, byUser = false)
        model.submitSearch()
        runCurrent()
        assertEquals(listOf<GeoBounds?>(area, null), platform.near)
    }

    @Test
    fun `a second submit while a search runs is ignored`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        val gate = CompletableDeferred<Unit>()
        platform.gate = gate
        model.onQuery("Marktplatz")
        model.submitSearch()
        runCurrent()
        model.submitSearch()
        runCurrent()
        assertEquals(1, platform.near.size)
        assertTrue(model.state.value.searching)
        gate.complete(Unit)
        runCurrent()
        assertFalse(model.state.value.searching)
        assertEquals(1, platform.fake.placeQueries.size)
        // Afterwards a new search works again.
        model.submitSearch()
        runCurrent()
        assertEquals(2, platform.fake.placeQueries.size)
    }

    @Test
    fun `no hits, a failed search and no network are told apart`() {
        withModel(prepare = { places = emptyList() }) { model, _ ->
            model.onQuery("Nirgendwo")
            model.submitSearch()
            runCurrent()
            assertEquals(PickerMessage.NO_HITS, model.state.value.message)
            assertFalse(model.state.value.showHits)
        }
        withModel(prepare = { placesFailed = true }) { model, _ ->
            model.onQuery("Marktplatz")
            model.submitSearch()
            runCurrent()
            assertEquals(PickerMessage.SEARCH_FAILED, model.state.value.message)
            assertFalse(model.state.value.offline)
        }
        withModel(prepare = { placesOffline = true }) { model, _ ->
            model.onQuery("Marktplatz")
            model.submitSearch()
            runCurrent()
            assertTrue(model.state.value.offline)
            assertNull(model.state.value.message)
            assertFalse(model.state.value.showHits)
        }
    }

    @Test
    fun `clearing the query empties the field and hides the hits`() = withModel(prepare = { places = listOf(hit) }) { model, _ ->
        model.onQuery("Marktplatz")
        model.submitSearch()
        runCurrent()
        model.clearQuery()
        val state = model.state.value
        assertEquals("", state.query)
        assertTrue(state.hits.isEmpty())
        assertFalse(state.showHits)
    }

    @Test
    fun `a tap on the map hides the hit list and dismissing clears the message`() = withModel(prepare = { places = listOf(hit) }) { model, _ ->
        model.onQuery("Marktplatz")
        model.submitSearch()
        runCurrent()
        assertTrue(model.state.value.showHits)
        model.onMapTap()
        assertFalse(model.state.value.showHits)
        model.onQuery("a")
        model.submitSearch()
        assertEquals(PickerMessage.SEARCH_SHORT, model.state.value.message)
        model.dismissMessage()
        assertNull(model.state.value.message)
    }

    @Test
    fun `choosing a hit sets the address and the move without a lookup`() = withModel(prepare = { places = listOf(hit, other) }) { model, platform ->
        model.onQuery("Marktplatz")
        model.submitSearch()
        runCurrent()
        model.chooseHit(other)
        var state = model.state.value
        assertFalse(state.showHits)
        assertEquals(other.label, state.candidate)
        assertTrue(state.canApply)
        val move = assertNotNull(state.move)
        assertEquals(MapCamera(other.point, 16.0), move.camera)
        assertNull(move.bounds)
        // The map arrives; its idle report is no gesture, so no lookup follows.
        model.onCameraIdle(MapCamera(other.point, 16.0), null, byUser = false)
        model.onMoveDone(move.id)
        pause()
        assertTrue(platform.fake.reversePoints.isEmpty())
        state = model.state.value
        assertNull(state.move)
        assertEquals(other.label, model.applyText())

        model.chooseHit(hit)
        assertEquals(townBounds, model.state.value.move?.bounds)
    }

    // ---- address lookup ----

    @Test
    fun `two quick moves of the map make one lookup`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        model.pan(GeoPoint(49.40, 8.70))
        assertTrue(model.state.value.resolving)
        advanceTimeBy(300)
        runCurrent()
        model.pan(GeoPoint(49.41, 8.71))
        advanceTimeBy(300)
        runCurrent()
        assertTrue(platform.fake.reversePoints.isEmpty())
        pause(400)
        assertEquals(listOf(GeoPoint(49.41, 8.71)), platform.fake.reversePoints)
        val state = model.state.value
        assertFalse(state.resolving)
        assertEquals(hit.label, state.candidate)
        assertTrue(state.canApply)
        assertEquals(hit.label, model.applyText())
    }

    @Test
    fun `while the address is looked up nothing can be applied`() = withModel(prepare = { places = listOf(hit) }) { model, _ ->
        model.chooseHit(other)
        assertTrue(model.state.value.canApply)
        model.pan(GeoPoint(49.60, 8.70))
        val state = model.state.value
        assertTrue(state.resolving)
        assertFalse(state.canApply)
        assertNull(model.applyText())
    }

    @Test
    fun `below zoom 15 there is no lookup and the hint asks to zoom in`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        model.chooseHit(hit)
        model.pan(GeoPoint(49.5, 8.5), zoom = 14.0)
        pause()
        val state = model.state.value
        assertTrue(platform.fake.reversePoints.isEmpty())
        assertTrue(state.zoomTooLow)
        assertNull(state.candidate)
        assertFalse(state.resolving)
        assertFalse(state.canApply)
        // Zooming in again at the same place looks the address up.
        model.pan(GeoPoint(49.5, 8.5), zoom = 16.0)
        pause()
        assertEquals(listOf(GeoPoint(49.5, 8.5)), platform.fake.reversePoints)
        assertFalse(model.state.value.zoomTooLow)
        assertEquals(hit.label, model.state.value.candidate)
    }

    @Test
    fun `a move of less than 10 metres makes no new lookup, a longer one does`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        model.pan(GeoPoint(49.40000, 8.70000))
        pause()
        assertEquals(1, platform.fake.reversePoints.size)
        // About 5 m north.
        model.pan(GeoPoint(49.40005, 8.70000))
        pause()
        assertEquals(1, platform.fake.reversePoints.size)
        assertEquals(hit.label, model.state.value.candidate)
        // About 55 m north.
        model.pan(GeoPoint(49.40050, 8.70000))
        pause()
        assertEquals(2, platform.fake.reversePoints.size)
    }

    @Test
    fun `a move that the screen ordered makes no lookup`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        model.onCameraIdle(MapCamera(town, 17.0), null, byUser = false)
        pause()
        assertTrue(platform.fake.reversePoints.isEmpty())
        assertEquals(MapCamera(town, 17.0), model.state.value.camera)
    }

    @Test
    fun `no address at the pin removes the candidate`() = withModel(prepare = { places = emptyList() }) { model, _ ->
        model.pan(town)
        pause()
        val state = model.state.value
        assertNull(state.candidate)
        assertFalse(state.canApply)
        assertEquals(PickerMessage.NO_ADDRESS, state.message)
        assertNull(model.applyText())
    }

    @Test
    fun `a failed or offline lookup disables apply and the next move tries again`() {
        withModel(prepare = { placesFailed = true }) { model, platform ->
            model.chooseHit(hit)
            model.pan(GeoPoint(49.6, 8.6))
            pause()
            assertNull(model.state.value.candidate)
            assertFalse(model.state.value.canApply)
            assertEquals(PickerMessage.ADDRESS_FAILED, model.state.value.message)
            assertFalse(model.state.value.offline)
            // The same place again (a tiny move) is looked up once more, because the last attempt failed.
            platform.fake.placesFailed = false
            platform.fake.places = listOf(other)
            model.pan(GeoPoint(49.6, 8.60001))
            pause()
            assertEquals(2, platform.fake.reversePoints.size)
            assertEquals(other.label, model.state.value.candidate)
            assertNull(model.state.value.message)
        }
        withModel(prepare = { placesOffline = true }) { model, _ ->
            model.pan(GeoPoint(49.6, 8.6))
            pause()
            assertTrue(model.state.value.offline)
            assertFalse(model.state.value.canApply)
            assertEquals(PickerMessage.ADDRESS_FAILED, model.state.value.message)
        }
    }

    // ---- "Mein Standort" ----

    @Test
    fun `a precise position moves the map to zoom 17 and then looks up the address`() = withModel(
        prepare = {
            deviceFix = DeviceFix.Found(town, approximate = false)
            places = listOf(hit)
        },
    ) { model, platform ->
        model.locate()
        assertTrue(model.state.value.locating)
        runCurrent()
        val state = model.state.value
        assertFalse(state.locating)
        val move = assertNotNull(state.move)
        assertEquals(MapCamera(town, 17.0), move.camera)
        assertNull(state.message)
        pause()
        assertTrue(platform.fake.reversePoints.isEmpty())
        model.onMoveDone(move.id)
        assertNull(model.state.value.move)
        pause()
        assertEquals(listOf(town), platform.fake.reversePoints)
        assertEquals(hit.label, model.state.value.candidate)
    }

    @Test
    fun `an approximate position moves to zoom 13 with a hint and asks to zoom in`() = withModel(
        prepare = { deviceFix = DeviceFix.Found(town, approximate = true) },
    ) { model, platform ->
        model.locate()
        runCurrent()
        val move = assertNotNull(model.state.value.move)
        assertEquals(MapCamera(town, 13.0), move.camera)
        assertEquals(PickerMessage.LOCATION_APPROXIMATE, model.state.value.message)
        model.onMoveDone(move.id)
        pause()
        assertTrue(platform.fake.reversePoints.isEmpty())
        assertTrue(model.state.value.zoomTooLow)
        assertEquals(PickerMessage.LOCATION_APPROXIMATE, model.state.value.message)
    }

    @Test
    fun `location off, no position and a lost permission give a message and no move`() {
        val cases = mapOf(
            DeviceFix.LocationOff to PickerMessage.LOCATION_OFF,
            DeviceFix.Unavailable to PickerMessage.LOCATION_UNAVAILABLE,
            DeviceFix.NoPermission to PickerMessage.LOCATION_DENIED,
        )
        for ((fix, message) in cases) {
            withModel(prepare = { deviceFix = fix }) { model, _ ->
                model.locate()
                runCurrent()
                assertEquals(message, model.state.value.message, fix.toString())
                assertNull(model.state.value.move)
                assertFalse(model.state.value.locating)
            }
        }
    }

    @Test
    fun `the permission answer starts the search for the position or tells what to do`() {
        withModel(prepare = { deviceFix = DeviceFix.Found(town, approximate = false) }) { model, _ ->
            model.onLocationPermission(granted = true, askAgainPossible = true)
            runCurrent()
            assertEquals(17.0, model.state.value.move?.camera?.zoom)
        }
        withModel { model, _ ->
            model.onLocationPermission(granted = false, askAgainPossible = true)
            assertEquals(PickerMessage.LOCATION_DENIED, model.state.value.message)
            model.onLocationPermission(granted = false, askAgainPossible = false)
            assertEquals(PickerMessage.LOCATION_DENIED_FOREVER, model.state.value.message)
            assertNull(model.state.value.move)
        }
    }

    // ---- map and apply ----

    @Test
    fun `a failed map can be tried again`() = withModel { model, _ ->
        assertFalse(model.state.value.mapFailed)
        model.onMapFailed()
        assertTrue(model.state.value.mapFailed)
        model.retryMap()
        assertFalse(model.state.value.mapFailed)
    }

    @Test
    fun `apply gives the address at the pin or nothing`() = withModel(prepare = { places = listOf(hit) }) { model, _ ->
        assertNull(model.applyText())
        model.chooseHit(hit)
        assertEquals(hit.label, model.applyText())
    }

    @Test
    fun `apply hands out the address only once`() = withModel(prepare = { places = listOf(hit) }) { model, _ ->
        model.chooseHit(hit)
        assertEquals(hit.label, model.applyText())
        assertTrue(model.state.value.applied)
        assertFalse(model.state.value.canApply)
        assertNull(model.applyText())
    }

    @Test
    fun `the style comes from the platform`() = withModel(prepare = { mapStyle = "https://tiles.openfreemap.org/styles/liberty" }) { model, _ ->
        assertEquals("https://tiles.openfreemap.org/styles/liberty", model.mapStyle())
    }

    @Test
    fun `only text that looks like an address is searchable`() {
        for (text in listOf("Marktplatz 1", "Hauptstraße 5, Musterdorf", "Raum 2.14", "Rathaus St.Gallen", "Berlin", "Unter den Linden 77, 10117 Berlin", "x".repeat(200))) {
            assertTrue(LocationPickerModel.isSearchable(text), text)
        }
        for (text in listOf("ab", "", "  ", "x".repeat(201), "Siehe HTTPS://example.org", "WWW.example.org")) {
            assertFalse(LocationPickerModel.isSearchable(text), text)
        }
    }

    @Test
    fun `links, meeting ids and phone numbers are never searched`() {
        val texts = listOf(
            "meet.google.com",
            "zoom.us",
            "Besprechung auf teams.microsoft.com",
            "jitsi.example.org",
            "https://meet.example.org/j/123456789",
            "zoom.us/j/123456789",
            "max@example.org",
            "Treffen mit max@example.org",
            "Raum?id=5",
            "a=b",
            "+49 30 1234567",
            "030 1234567",
            "123 456 7890",
            "Meeting-ID: 123 4567 8901",
            "12345678",
            "...---...",
            "mailto:max@example.org",
            "tel:+49301234567",
        )
        for (text in texts) {
            assertFalse(LocationPickerModel.isSearchable(text), text)
        }
    }

    @Test
    fun `the distance of two points is measured in metres`() {
        val d = LocationPickerModel.metersBetween(GeoPoint(49.0, 8.0), GeoPoint(49.001, 8.0))
        assertTrue(d in 110.0..112.0, "distance $d")
        assertEquals(0.0, LocationPickerModel.metersBetween(town, town))
    }

    // ---- races: start search, user actions, stale answers ----

    /** The model of [text] whose start search is held back at [Recording.gate]. */
    private fun withHeldStart(
        text: String = "Marktplatz 1 Musterstadt",
        block: suspend TestScope.(LocationPickerModel, Recording, CompletableDeferred<Unit>) -> Unit,
    ) = runTest(StandardTestDispatcher()) {
        val platform = Recording(FakeAppPlatform().apply { places = listOf(hit, other) })
        val gate = CompletableDeferred<Unit>()
        platform.gate = gate
        val model = model(platform, text)
        runCurrent()
        assertTrue(model.state.value.searching)
        block(model, platform, gate)
    }

    @Test
    fun `a hit chosen while the start search runs wins over its late answer`() = withHeldStart { model, _, gate ->
        model.chooseHit(other)
        assertFalse(model.state.value.searching)
        gate.complete(Unit)
        runCurrent()
        val state = model.state.value
        assertEquals(other.label, state.candidate)
        assertEquals(MapCamera(other.point, 16.0), state.move?.camera)
    }

    @Test
    fun `a search of the user while the start search runs wins over its late answer`() = withHeldStart { model, platform, gate ->
        gate.complete(Unit)
        runCurrent()
        // The start search is done; a second held search of the user must also not be overtaken by anything.
        val second = CompletableDeferred<Unit>()
        platform.gate = second
        model.onQuery("Hauptstraße")
        model.submitSearch()
        runCurrent()
        assertTrue(model.state.value.searching)
        second.complete(Unit)
        runCurrent()
        assertTrue(model.state.value.showHits)
    }

    @Test
    fun `moving the map while the start search runs drops its late answer`() = withHeldStart { model, platform, gate ->
        model.onUserMoveStart()
        model.pan(GeoPoint(49.7, 8.1))
        assertFalse(model.state.value.searching)
        gate.complete(Unit)
        runCurrent()
        pause()
        val state = model.state.value
        assertNull(state.move)
        assertEquals(listOf(GeoPoint(49.7, 8.1)), platform.fake.reversePoints)
        assertEquals(hit.label, state.candidate)
    }

    @Test
    fun `locating while the start search runs drops its late answer`() = runTest(StandardTestDispatcher()) {
        val platform = Recording(FakeAppPlatform().apply {
            places = listOf(hit)
            deviceFix = DeviceFix.Found(GeoPoint(48.0, 9.0), approximate = false)
        })
        val gate = CompletableDeferred<Unit>()
        platform.gate = gate
        val model = model(platform, "Marktplatz 1")
        runCurrent()
        model.locate()
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals(GeoPoint(48.0, 9.0), model.state.value.move?.camera?.center)
    }

    @Test
    fun `clearing the query and choosing a hit cancel the search that runs`() = withModel(prepare = { places = listOf(hit, other) }) { model, platform ->
        val gate = CompletableDeferred<Unit>()
        platform.gate = gate
        model.onQuery("Marktplatz")
        model.submitSearch()
        runCurrent()
        assertTrue(model.state.value.searching)
        model.clearQuery()
        assertFalse(model.state.value.searching)
        gate.complete(Unit)
        runCurrent()
        assertFalse(model.state.value.showHits)
        assertTrue(model.state.value.hits.isEmpty())

        val second = CompletableDeferred<Unit>()
        platform.gate = second
        model.onQuery("Hauptstraße")
        model.submitSearch()
        runCurrent()
        model.chooseHit(hit)
        second.complete(Unit)
        runCurrent()
        assertFalse(model.state.value.showHits)
        assertEquals(hit.label, model.state.value.candidate)
        // The search of the user can start again afterwards.
        platform.gate = null
        model.onQuery("Hauptstraße")
        model.submitSearch()
        runCurrent()
        assertTrue(model.state.value.showHits)
    }

    @Test
    fun `a gesture on the map disables apply at once and the old address does not come back`() = withModel(
        prepare = { places = listOf(hit) },
    ) { model, platform ->
        model.chooseHit(other)
        model.onCameraIdle(MapCamera(other.point, 16.0), null, byUser = false)
        assertTrue(model.state.value.canApply)
        model.onUserMoveStart()
        var state = model.state.value
        assertTrue(state.resolving)
        assertFalse(state.canApply)
        assertNull(model.applyText())
        // The user lets go at a place that is as good as the old one: the lookup still runs for the new pin.
        model.pan(GeoPoint(49.6, 8.6))
        pause()
        state = model.state.value
        assertEquals(1, platform.fake.reversePoints.size)
        assertEquals(hit.label, state.candidate)
        assertTrue(state.canApply)
    }

    @Test
    fun `a gesture back to the place of a finished lookup keeps its address`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        model.pan(GeoPoint(49.40000, 8.70000))
        pause()
        assertEquals(1, platform.fake.reversePoints.size)
        model.onUserMoveStart()
        assertFalse(model.state.value.canApply)
        model.pan(GeoPoint(49.40001, 8.70000))
        pause()
        assertEquals(1, platform.fake.reversePoints.size)
        assertTrue(model.state.value.canApply)
        assertEquals(hit.label, model.applyText())
    }

    @Test
    fun `an answer for a place the map has left is dropped`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        val first = CompletableDeferred<PlaceResult>()
        platform.reverseGates += first
        model.pan(GeoPoint(49.1, 8.1))
        pause()
        assertTrue(model.state.value.resolving)
        // The user takes the map again while the lookup is on its way, and the old answer arrives.
        model.onUserMoveStart()
        first.complete(PlaceResult(hits = listOf(other)))
        runCurrent()
        var state = model.state.value
        assertNull(state.candidate)
        assertTrue(state.resolving)
        assertFalse(state.canApply)
        // The map stops at a new place: its own lookup decides.
        model.pan(GeoPoint(49.3, 8.3))
        pause()
        state = model.state.value
        assertEquals(hit.label, state.candidate)
        assertEquals(listOf(GeoPoint(49.1, 8.1), GeoPoint(49.3, 8.3)), platform.fake.reversePoints)
    }

    @Test
    fun `an answer that arrives after a newer lookup started is dropped`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        val slow = CompletableDeferred<PlaceResult>()
        platform.reverseGates += slow
        model.pan(GeoPoint(49.1, 8.1))
        pause()
        model.pan(GeoPoint(49.3, 8.3))
        pause()
        assertEquals(hit.label, model.state.value.candidate)
        slow.complete(PlaceResult(hits = listOf(other)))
        runCurrent()
        assertEquals(hit.label, model.state.value.candidate)
    }

    @Test
    fun `a gesture ends a position move that waits for its lookup`() = withModel(
        prepare = { deviceFix = DeviceFix.Found(town, approximate = false); places = listOf(hit) },
    ) { model, platform ->
        model.locate()
        runCurrent()
        val move = assertNotNull(model.state.value.move)
        model.onUserMoveStart()
        model.onMoveDone(move.id)
        pause()
        // The lookup of the position move is gone, the gesture's own lookup comes with its idle.
        assertTrue(platform.fake.reversePoints.isEmpty())
        model.pan(GeoPoint(49.8, 8.8))
        pause()
        assertEquals(listOf(GeoPoint(49.8, 8.8)), platform.fake.reversePoints)
    }

    // ---- the real lookup with its spacing behind a fake service ----

    private class FakePlaceApi(val clock: () -> Long) : PlaceApi {
        val starts = mutableListOf<Long>()

        private val place = NominatimPlace(
            latitude = 52.5,
            longitude = 13.4,
            displayName = "Musterstraße 12, Mitte, Musterstadt, 12345, Deutschland",
            name = null,
            category = "place",
            type = "house",
            countryCode = "de",
            address = mapOf("road" to "Musterstraße", "house_number" to "12", "postcode" to "12345", "city" to "Musterstadt"),
            boundingBox = listOf(52.4, 52.6, 13.3, 13.5),
        )

        override suspend fun search(query: String, language: String, near: NominatimViewbox?): DavResult<List<NominatimPlace>> {
            starts += clock()
            return DavResult.Ok(listOf(place))
        }

        override suspend fun reverse(latitude: Double, longitude: Double, language: String): DavResult<NominatimPlace?> {
            starts += clock()
            return DavResult.Ok(place)
        }
    }

    @Test
    fun `the start search and the first lookup of the user keep the gap of the real request spacer`() = runTest(StandardTestDispatcher()) {
        val api = FakePlaceApi { currentTime }
        val lookup = PlaceLookup({ api }, NoOpConnectivityMonitor, { "de" }, RequestSpacer(1_100) { currentTime }, { currentTime })
        val fake = FakeAppPlatform()
        val platform = object : AppPlatform by fake {
            override suspend fun searchPlaces(query: String, near: GeoBounds?) = lookup.search(query, near)

            override suspend fun placeAt(point: GeoPoint) = lookup.reverse(point)
        }
        val model = LocationPickerModel(platform, backgroundScope, "Musterstraße 12", debounceMillis = 600)
        runCurrent()
        assertEquals(listOf(0L), api.starts)
        assertEquals("Musterstraße 12, 12345 Musterstadt", model.state.value.candidate)

        // The user moves the map right away: the lookup waits out the debounce and then the gap of the spacer.
        model.pan(GeoPoint(52.0, 13.0))
        advanceTimeBy(700)
        runCurrent()
        assertEquals(listOf(0L), api.starts)
        advanceTimeBy(500)
        runCurrent()
        assertEquals(listOf(0L, 1_100L), api.starts)
        assertTrue(model.state.value.canApply)
    }

    // ---- resolving must not get stuck; filter; retry spacing ----

    @Test
    fun `a position move that is never reported looks up the address after the timeout`() = withModel(
        prepare = { deviceFix = DeviceFix.Found(town, approximate = false); places = listOf(hit) },
    ) { model, platform ->
        model.locate()
        runCurrent()
        assertTrue(model.state.value.resolving)
        assertFalse(model.state.value.canApply)
        advanceTimeBy(2_900)
        runCurrent()
        assertTrue(platform.fake.reversePoints.isEmpty())
        assertTrue(model.state.value.resolving)
        // 3 s after the order the lookup runs at the target, then the debounce and the answer.
        advanceTimeBy(100)
        runCurrent()
        pause()
        assertEquals(listOf(town), platform.fake.reversePoints)
        assertEquals(hit.label, model.state.value.candidate)
        assertTrue(model.state.value.canApply)
        // A late report of the move makes no second lookup.
        model.onMoveDone(assertNotNull(model.state.value.move).id)
        pause()
        assertEquals(1, platform.fake.reversePoints.size)
    }

    @Test
    fun `a position move that is reported in time cancels the timeout`() = withModel(
        prepare = { deviceFix = DeviceFix.Found(town, approximate = false); places = listOf(hit) },
    ) { model, platform ->
        model.locate()
        runCurrent()
        model.onMoveDone(assertNotNull(model.state.value.move).id)
        pause()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(1, platform.fake.reversePoints.size)
    }

    @Test
    fun `a position at a low zoom does not stay resolving after the timeout`() = withModel(
        prepare = { deviceFix = DeviceFix.Found(town, approximate = true); places = listOf(hit) },
    ) { model, platform ->
        model.locate()
        runCurrent()
        assertTrue(model.state.value.resolving)
        advanceTimeBy(3_100)
        runCurrent()
        assertFalse(model.state.value.resolving)
        assertTrue(platform.fake.reversePoints.isEmpty())
    }

    @Test
    fun `a new map view after a rotation in the middle of a gesture looks up the address at the camera`() = withModel(
        prepare = { places = listOf(hit) },
    ) { model, platform ->
        model.onCameraIdle(MapCamera(town, 17.0), null, byUser = false)
        model.onUserMoveStart()
        assertTrue(model.state.value.resolving)
        // The view is gone before it reported an idle; the new one only tells that it is ready.
        model.onMapAttached()
        pause()
        assertEquals(listOf(town), platform.fake.reversePoints)
        assertFalse(model.state.value.resolving)
        assertEquals(hit.label, model.state.value.candidate)
        assertTrue(model.state.value.canApply)
    }

    @Test
    fun `a new map view changes nothing while the address is known or a lookup runs`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        model.chooseHit(other)
        model.onMapAttached()
        pause()
        assertTrue(platform.fake.reversePoints.isEmpty())
        assertEquals(other.label, model.state.value.candidate)
        model.pan(town)
        model.onMapAttached()
        pause()
        assertEquals(1, platform.fake.reversePoints.size)
    }

    @Test
    fun `a gesture below zoom 15 does not show the address as being looked up`() = withModel(prepare = { places = listOf(hit) }) { model, platform ->
        model.onCameraIdle(MapCamera(town, 12.0), null, byUser = false)
        model.onUserMoveStart()
        assertFalse(model.state.value.resolving)
        model.pan(GeoPoint(49.5, 8.5), zoom = 12.0)
        pause()
        assertTrue(platform.fake.reversePoints.isEmpty())
        assertTrue(model.state.value.zoomTooLow)
        // At zoom 15 and more the gesture does.
        model.onCameraIdle(MapCamera(town, 15.0), null, byUser = false)
        model.onUserMoveStart()
        assertTrue(model.state.value.resolving)
    }

    @Test
    fun `text with a code, an id or a password is not searched`() {
        val rejected = listOf(
            "Meeting-ID: 8912 3456 7890 Passwort: abcXYZ12",
            "abcXYZ12",
            "Raum 5 xk29Qw7",
            "Passwort: geheim",
            "Password 1234",
            "PWD: abc",
            "PIN 1234",
            "pin1234",
            "Code 77 Hauptstraße",
            "Meeting 5 Musterstadt",
            "ID: 5 Hauptstraße",
            "id5 Hauptstraße",
            "Hauptstraße ID 5",
        )
        for (text in rejected) assertFalse(LocationPickerModel.isSearchable(text), text)
        val accepted = listOf(
            "Raum 2.14",
            "Musterstraße 12, Musterstadt",
            "Haus B12",
            "Hauptstraße 12a, 12345 Musterstadt",
            "Barcode-Café Hauptstraße 3",
            "Pinguinhaus Zoo",
            "Idar-Oberstein",
            "Codelsdorf",
            "Meetingpoint am Bahnhof",
            "Bahnhofstr.12, Berlin",
            "A2 Raststätte Musterstadt",
        )
        for (text in accepted) assertTrue(LocationPickerModel.isSearchable(text), text)
    }

    @Test
    fun `automatic retries of a failed map keep a gap of 5 seconds`() = withModel { model, platform ->
        model.onMapFailed()
        platform.fake.internetAvailable.value = false
        runCurrent()
        platform.fake.internetAvailable.value = true
        runCurrent()
        assertFalse(model.state.value.mapFailed)

        // The map fails again right away and the connection flaps: no second automatic retry within 5 s.
        model.onMapFailed()
        advanceTimeBy(2_000)
        platform.fake.internetAvailable.value = false
        runCurrent()
        platform.fake.internetAvailable.value = true
        runCurrent()
        assertTrue(model.state.value.mapFailed)

        advanceTimeBy(3_000)
        platform.fake.internetAvailable.value = false
        runCurrent()
        platform.fake.internetAvailable.value = true
        runCurrent()
        assertFalse(model.state.value.mapFailed)
        // The button of the user is not limited.
        model.onMapFailed()
        model.retryMap()
        assertFalse(model.state.value.mapFailed)
    }
}
