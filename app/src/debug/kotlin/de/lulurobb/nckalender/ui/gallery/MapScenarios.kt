package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.model.place.GeoBounds
import de.lulurobb.nckalender.model.place.GeoPoint
import de.lulurobb.nckalender.model.place.PlaceHit
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.ui.map.LocationPickerActions
import de.lulurobb.nckalender.ui.map.LocationPickerModel
import de.lulurobb.nckalender.ui.map.LocationPickerScreen
import de.lulurobb.nckalender.ui.map.LocationPickerState
import de.lulurobb.nckalender.ui.map.PickerMessage
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * Gallery scenarios of the map screen "Ort wählen" (TE-03). The real map needs the network and a GPU surface, so the gallery draws
 * a fixed grid in its place ([GalleryMapPlaceholder]); everything around it is the real screen. Fixed states show every look of
 * the screen, "map-candidate" runs the real model on the fake platform.
 */
internal object MapScenarios {

    private const val GROUP = "Karte: Ort wählen"

    private val town = GeoPoint(49.4, 8.7)
    private val hits = listOf(
        PlaceHit("Marktplatz 1, Musterstadt", "Marktplatz 1, Altstadt, Musterstadt, Beispielkreis, 12345, Deutschland", town, null),
        PlaceHit("Marktplatzweg, Musterdorf", "Marktplatzweg, Musterdorf, Beispielkreis, 12399, Deutschland", GeoPoint(49.41, 8.72), null),
        PlaceHit(
            "Marktplatz, Musterhausen",
            "Marktplatz, Zentrum, Musterhausen, Beispielkreis mit einem sehr langen Namen, 12401, Deutschland",
            GeoPoint(49.2, 8.4),
            GeoBounds(49.19, 8.39, 49.21, 8.41),
        ),
    )

    private val start = LocationPickerState(camera = LocationPickerModel.OVERVIEW)
    private val picked = start.copy(candidate = "Marktplatz 1, Musterstadt")

    val all: List<Scenario> = listOf(
        Scenario("map-empty", GROUP, "Karte: ohne Auswahl, Hinweis zum Verschieben") { back -> Fixed(start, back) },
        Scenario("map-search-hits", GROUP, "Karte: Suchtreffer als Liste über der Karte") { back ->
            Fixed(start.copy(query = "Marktplatz", hits = hits, showHits = true), back)
        },
        Scenario("map-candidate", GROUP, "Karte: Adresse am Pin, Übernehmen (echtes Modell, Fake-Plattform)") { back -> Driven(back) },
        Scenario("map-zoom-in", GROUP, "Karte: zu weit herausgezoomt") { back -> Fixed(start.copy(zoomTooLow = true), back) },
        Scenario("map-resolving", GROUP, "Karte: Adresse wird gesucht") { back -> Fixed(picked.copy(resolving = true), back) },
        Scenario("map-offline", GROUP, "Karte: offline") { back ->
            Fixed(start.copy(offline = true, message = PickerMessage.ADDRESS_FAILED), back)
        },
        Scenario("map-search-failed", GROUP, "Karte: Suche nicht möglich") { back ->
            Fixed(picked.copy(query = "Marktplatz", message = PickerMessage.SEARCH_FAILED), back)
        },
        Scenario("map-location-denied", GROUP, "Karte: Standortfreigabe dauerhaft abgelehnt") { back ->
            Fixed(picked.copy(message = PickerMessage.LOCATION_DENIED_FOREVER), back)
        },
        Scenario("map-map-failed", GROUP, "Karte: Karte konnte nicht geladen werden") { back ->
            Fixed(start.copy(mapFailed = true), back)
        },
    )

    @Composable
    private fun Fixed(state: LocationPickerState, onBack: () -> Unit) {
        LocationPickerScreen(
            state = state,
            actions = LocationPickerActions(onBack = onBack),
            map = { GalleryMapPlaceholder(it) },
        )
    }

    /**
     * The map screen for a route without a session of the app (the demo of the route stack): the real model on the fake platform and
     * the placeholder map. The app code itself draws nothing for a route that has no session.
     */
    @Composable
    internal fun Standalone(onBack: () -> Unit) = Driven(onBack)

    @Composable
    private fun Driven(onBack: () -> Unit) {
        val scope = rememberCoroutineScope()
        val model = remember {
            val platform = FakeAppPlatform().apply { places = hits }
            LocationPickerModel(platform, scope, initialText = "Marktplatz 1 Musterstadt")
        }
        val state by model.state.collectAsState()
        LocationPickerScreen(
            state = state,
            actions = LocationPickerActions(onBack = onBack, onQuery = model::onQuery, onSubmit = model::submitSearch, onChooseHit = model::chooseHit),
            map = { GalleryMapPlaceholder(it) },
        )
    }
}

/** Stands in for the map in the gallery: a deterministic grid of streets, no network, no GPU surface. */
@Composable
private fun GalleryMapPlaceholder(modifier: Modifier) {
    val colors = NcTheme.colors
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val step = 48.dp.toPx()
            val line = Stroke(width = 2.dp.toPx())
            var x = step / 2
            while (x < size.width) {
                drawLine(colors.sep, Offset(x, 0f), Offset(x, size.height), strokeWidth = line.width)
                x += step
            }
            var y = step / 2
            while (y < size.height) {
                drawLine(colors.sep, Offset(0f, y), Offset(size.width, y), strokeWidth = line.width)
                y += step
            }
            drawLine(Color(0x33808080), Offset(0f, size.height), Offset(size.width, 0f), strokeWidth = 8.dp.toPx())
        }
    }
}
