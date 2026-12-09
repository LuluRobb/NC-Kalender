package de.lulurobb.nckalender.ui.search

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.search.SearchResult
import de.lulurobb.nckalender.state.FakeAppPlatform
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** SU-01, SU-02: debounce, states and grouping of the search tab. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchModelTest {

    private fun occ(id: Long, title: String, start: String, location: String? = null) = Occurrence(
        OccurrenceRef(ObjectId(id), ""), CalendarId(1), title, location,
        EventTime.Timed(Instant.parse(start), Instant.parse(start).plusSeconds(3600), "UTC"), 0, false, false, false,
    )

    private fun withModel(block: suspend kotlinx.coroutines.test.TestScope.(SearchModel, FakeAppPlatform) -> Unit) =
        runTest(StandardTestDispatcher()) {
            val platform = FakeAppPlatform()
            platform.occurrenceList.value = listOf(
                occ(1, "Zahnarzt", "2026-12-10T09:00:00Z"),
                occ(2, "Treffen", "2026-12-10T12:00:00Z", "Zahnarztpraxis"),
                occ(3, "Urlaub", "2026-12-12T09:00:00Z"),
            )
            val model = SearchModel(platform, backgroundScope)
            backgroundScope.launch { model.results.collect { } }
            runCurrent()
            block(model, platform)
        }

    /** Lets the debounce run out and the platform flow deliver. */
    private suspend fun kotlinx.coroutines.test.TestScope.settle() {
        advanceTimeBy(SearchModel.DEBOUNCE_MS + 50)
        runCurrent()
    }

    @Test
    fun `nothing is searched below two characters`() = withModel { model, _ ->
        model.onQueryChange("z")
        settle()
        assertNull(model.results.value)
    }

    @Test
    fun `the result comes after the debounce, not before`() = withModel { model, _ ->
        model.onQueryChange("zahn")
        advanceTimeBy(SearchModel.DEBOUNCE_MS - 50)
        runCurrent()
        assertNull(model.results.value)
        advanceTimeBy(100)
        runCurrent()
        val state = model.results.value!!
        assertEquals("zahn", state.term)
        assertEquals(listOf("Zahnarzt", "Treffen"), state.result.hits.map { it.title })
    }

    @Test
    fun `typing on only searches for the last text`() = withModel { model, _ ->
        model.onQueryChange("za")
        advanceTimeBy(100)
        model.onQueryChange("urla")
        settle()
        assertEquals("urla", model.results.value!!.term)
        assertEquals(listOf("Urlaub"), model.results.value!!.result.hits.map { it.title })
    }

    @Test
    fun `no hits gives an empty result and clearing drops it`() = withModel { model, _ ->
        model.onQueryChange("xyz")
        settle()
        assertTrue(model.results.value!!.result.hits.isEmpty())
        model.clear()
        settle()
        assertNull(model.results.value)
        assertEquals("", model.query.value)
    }

    @Test
    fun `the result follows a change of the data`() = withModel { model, platform ->
        model.onQueryChange("urlaub")
        settle()
        assertEquals(1, model.results.value!!.result.hits.size)
        platform.occurrenceList.value = platform.occurrenceList.value + occ(4, "Urlaub 2", "2026-12-20T09:00:00Z")
        settle()
        assertEquals(2, model.results.value!!.result.hits.size)
    }

    @Test
    fun `hits are grouped by day with the scroll position at the first upcoming hit`() {
        val hits = listOf(occ(1, "A", "2026-12-08T09:00:00Z"), occ(2, "B", "2026-12-10T09:00:00Z"), occ(3, "C", "2026-12-10T12:00:00Z"))
        val items = buildSearchItems(SearchResult(hits, false, 1), ZoneOffset.UTC)
        assertEquals(
            listOf(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 10)),
            items.items.filterIsInstance<SearchItem.Header>().map { it.day },
        )
        assertEquals(5, items.items.size)
        assertEquals(2, items.scrollIndex)
    }
}
