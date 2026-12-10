package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.search.SearchLogic
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.components.NavItem
import de.lulurobb.nckalender.ui.components.NcNavigationBar
import de.lulurobb.nckalender.ui.components.navigationBarHeight
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.search.SearchModel
import de.lulurobb.nckalender.ui.search.SearchRoute
import de.lulurobb.nckalender.ui.search.SearchScreen
import de.lulurobb.nckalender.ui.search.SearchState
import java.time.Clock
import java.time.Instant
import java.time.ZonedDateTime
import java.time.LocalDate
import java.time.LocalTime

/** Gallery scenarios of the search tab (SU-01, SU-02): empty field, typing on the fake platform, hits, no hits. */
internal object SearchScenarios {

    val all: List<Scenario> = listOf(
        Scenario("search-empty", "Suche", "Suche: leeres Feld mit Hinweis") { Fixed(query = "", state = null) },
        Scenario("search-short", "Suche", "Suche: ein Zeichen (zu kurz)") { Fixed(query = "z", state = null) },
        Scenario("search-hits", "Suche", "Suche: Treffer nach Tagen, vergangene abgeschwächt") {
            Fixed(query = "zahn", state = SearchState("zahn", SearchLogic.limit(hits().sortedBy { start(it) }, startOfToday(), zone)))
        },
        Scenario("search-none", "Suche", "Suche: keine Treffer") {
            Fixed(query = "qwxyz", state = SearchState("qwxyz", de.lulurobb.nckalender.model.search.SearchResult.EMPTY))
        },
        Scenario("search-typing", "Suche", "Suche: tippen mit Modell und FakeAppPlatform (Entprellen, Treffer, Tippen)") { Typing() },
    )

    private val zone = FakeWeek.zone

    private fun startOfToday(): Instant = FakeWeek.now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()

    private fun start(o: Occurrence): Instant = (o.time as EventTime.Timed).start

    private fun occ(id: Long, day: LocalDate, from: String, title: String, location: String?, color: Int): Occurrence {
        val s = ZonedDateTime.of(day, LocalTime.parse(from), zone).toInstant()
        return Occurrence(
            OccurrenceRef(ObjectId(id), ""), CalendarId(color + 1L), title, location,
            EventTime.Timed(s, s.plusSeconds(3600), zone.id), de.lulurobb.nckalender.viewlogic.color.CalendarPalette.colorAt(color),
            false, false, false,
        )
    }

    private fun hits(): List<Occurrence> = listOf(
        occ(1, LocalDate.of(2026, 3, 4), "08:30", "Zahnarzt Kontrolle", "Praxis Dr. Meier", 0),
        occ(2, LocalDate.of(2026, 12, 3), "10:00", "Zahnarzt: Reinigung", null, 1),
        occ(3, LocalDate.of(2026, 12, 9), "14:00", "Termin vereinbaren", "Zahnarztpraxis am Markt", 2),
        occ(4, LocalDate.of(2026, 12, 9), "16:00", "Zahnarzt Nachsorge mit einem sehr langen Titel, der umbrechen muss", null, 0),
        occ(5, LocalDate.of(2027, 1, 14), "09:00", "Zahnarzt Kontrolle", "Praxis Dr. Meier", 1),
    )

    @Composable
    private fun Fixed(query: String, state: SearchState?) {
        val bar = navigationBarHeight()
        Box(Modifier.fillMaxSize()) {
            SearchScreen(
                query = query,
                state = state,
                zone = zone,
                now = FakeWeek.now,
                bottomBarHeight = bar,
                onQueryChange = {},
                onClear = {},
                onOpenDetail = {},
            )
            Box(Modifier.align(Alignment.BottomCenter)) { NcNavigationBar(tabs(), 1, {}) }
        }
    }

    @Composable
    private fun Typing() {
        val scope = rememberCoroutineScope()
        val model = remember {
            val time = TimeSource(Clock.fixed(FakeWeek.now, zone)) { zone }
            val platform = FakeAppPlatform(time)
            platform.occurrenceList.value = hits()
            SearchModel(platform, scope)
        }
        var probe by remember { mutableStateOf<String?>(null) }
        val bar: Dp = navigationBarHeight()
        Box(Modifier.fillMaxSize()) {
            SearchRoute(model, zone, FakeWeek.now, bar, onOpenDetail = { probe = "Detail: Termin ${it.objectId.value}" })
            Box(Modifier.align(Alignment.BottomCenter)) { NcNavigationBar(tabs(), 1, {}) }
            ProbeBanner(probe, Modifier.align(Alignment.BottomStart).padding16(bar))
        }
    }

    private fun Modifier.padding16(bar: Dp): Modifier = this.padding(start = 16.dp, bottom = bar + 16.dp)

    @Composable
    private fun tabs(): List<NavItem> = listOf(
        NavItem(NcIcons.Calendar, stringResource(R.string.nav_calendar)),
        NavItem(NcIcons.Search, stringResource(R.string.nav_search)),
        NavItem(NcIcons.Settings, stringResource(R.string.nav_settings)),
    )
}
