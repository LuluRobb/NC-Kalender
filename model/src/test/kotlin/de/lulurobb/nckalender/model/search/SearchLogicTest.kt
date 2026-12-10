package de.lulurobb.nckalender.model.search

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SU-01: matching and the cap of the hit list. */
class SearchLogicTest {

    private val today = Instant.parse("2026-06-01T00:00:00Z")

    private fun hit(id: Long, day: Int, month: Int = 6): Occurrence {
        val start = Instant.parse("2026-%02d-%02dT09:00:00Z".format(month, day))
        return Occurrence(
            OccurrenceRef(ObjectId(id), ""), CalendarId(1), "T$id", null,
            EventTime.Timed(start, start.plusSeconds(3600), "UTC"), 0, false, false, false,
        )
    }

    @Test
    fun `matching ignores case including umlauts and checks all three fields`() {
        val needle = SearchLogic.normalize("\u00dcBUNG")
        assertTrue(SearchLogic.matches(needle, "Gesangs\u00fcbung", null, null))
        assertTrue(SearchLogic.matches(needle, null, "Halle", "Chor \u00fcbung"))
        assertFalse(SearchLogic.matches(needle, "Ubung", null, null))
        assertFalse(SearchLogic.matches(needle, null, null, null))
    }

    @Test
    fun `a short list is kept whole and the first upcoming hit is marked`() {
        val result = SearchLogic.limit(listOf(hit(1, 1, 5), hit(2, 2), hit(3, 3)), today)
        assertEquals(3, result.hits.size)
        assertEquals(1, result.firstUpcomingIndex)
        assertFalse(result.truncated)
    }

    @Test
    fun `no upcoming hit scrolls to the latest hit`() {
        assertEquals(1, SearchLogic.limit(listOf(hit(1, 1, 5), hit(2, 2, 5)), today).firstUpcomingIndex)
    }

    @Test
    fun `a long list keeps the latest past hits and the next upcoming ones`() {
        val past = (1..10).map { hit(it.toLong(), it, 5) }
        val future = (1..10).map { hit(100L + it, it, 7) }
        val result = SearchLogic.limit(past + future, today, maxHits = 8, maxPast = 3)
        assertTrue(result.truncated)
        assertEquals(8, result.hits.size)
        assertEquals(listOf(8L, 9L, 10L, 101L, 102L, 103L, 104L, 105L), result.hits.map { it.ref.objectId.value })
        assertEquals(3, result.firstUpcomingIndex)
    }

    @Test
    fun `few upcoming hits leave room for more past hits`() {
        val past = (1..10).map { hit(it.toLong(), it, 5) }
        val future = listOf(hit(101, 1, 7))
        val result = SearchLogic.limit(past + future, today, maxHits = 8, maxPast = 3)
        assertEquals(8, result.hits.size)
        assertEquals(7, result.firstUpcomingIndex)
    }

    @Test
    fun `an empty list has no scroll index`() {
        assertEquals(-1, SearchLogic.limit(emptyList(), today).firstUpcomingIndex)
    }

    @Test
    fun `an all-day event of today counts as upcoming in the device zone`() {
        val zone = java.time.ZoneId.of("America/New_York")
        val startOfToday = java.time.LocalDate.of(2026, 6, 1).atStartOfDay(zone).toInstant()
        val allDay = Occurrence(
            OccurrenceRef(ObjectId(9), ""), CalendarId(1), "T", null,
            EventTime.AllDay(java.time.LocalDate.of(2026, 6, 1), java.time.LocalDate.of(2026, 6, 1)), 0, false, false, false,
        )
        assertEquals(1, SearchLogic.limit(listOf(hit(1, 1, 5), allDay), startOfToday, zone).firstUpcomingIndex)
    }

    @Test
    fun `decomposed and composed umlauts match each other`() {
        assertTrue(SearchLogic.matches(SearchLogic.normalize("\u00fcbung"), "U\u0308bung", null, null))
    }
}
