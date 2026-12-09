package de.lulurobb.nckalender.core.search

import de.lulurobb.nckalender.core.occurrence.eventText
import de.lulurobb.nckalender.core.occurrence.utc
import de.lulurobb.nckalender.core.occurrence.withOcc
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** SU-01 and SU-02 on the real store: matching, past events, hidden calendars, ordering, series. */
class EventSearchTest {

    private val today = utc("2026-01-15T00:00:00Z")

    private fun event(uid: String, day: String, summary: String, vararg more: String) =
        eventText(uid, "DTSTART:${day}T090000Z", "DTEND:${day}T100000Z", "SUMMARY:$summary", *more)

    @Test
    fun `SU-01 finds title, location and description, case-insensitive, and orders by date`() = runTest {
        withOcc { occ ->
            occ.server(event("c", "20260320", "Zahnarzt"))
            occ.server(event("a", "20260110", "Urlaub planen", "LOCATION:Praxis Dr. Meier"))
            occ.server(event("b", "20260210", "Sonstiges", "DESCRIPTION:Beim ZAHNARZT anrufen"))
            occ.server(event("d", "20260211", "Nichts"))
            val search = EventSearch(occ.store)

            assertEquals(listOf("Sonstiges", "Zahnarzt"), search.search("zahnarzt") { today }.first().hits.map { it.title })
            assertEquals(listOf("Urlaub planen"), search.search("PRAXIS") { today }.first().hits.map { it.title })
        }
    }

    @Test
    fun `SU-01 past events are found and the first upcoming hit is marked`() = runTest {
        withOcc { occ ->
            occ.server(event("p", "20251201", "Treffen alt"))
            occ.server(event("q", "20260301", "Treffen neu"))
            val result = EventSearch(occ.store).search("treffen") { today }.first()
            assertEquals(listOf("Treffen alt", "Treffen neu"), result.hits.map { it.title })
            assertEquals(1, result.firstUpcomingIndex)
            assertEquals(false, result.truncated)
        }
    }

    @Test
    fun `German umlauts match case-insensitively but are not folded to plain letters`() = runTest {
        withOcc { occ ->
            occ.server(event("u", "20260301", "\u00c4rztin Besuch"))
            occ.server(event("v", "20260302", "Arzt Besuch"))
            val search = EventSearch(occ.store)
            assertEquals(listOf("\u00c4rztin Besuch"), search.search("\u00e4rztin") { today }.first().hits.map { it.title })
            assertEquals(listOf("Arzt Besuch"), search.search("arzt") { today }.first().hits.map { it.title })
        }
    }

    @Test
    fun `a text shorter than two characters gives no hits`() = runTest {
        withOcc { occ ->
            occ.server(event("a", "20260301", "Abc"))
            assertTrue(EventSearch(occ.store).search(" a ") { today }.first().hits.isEmpty())
        }
    }

    @Test
    fun `hidden calendars and deleted events are not searched`() = runTest {
        withOcc { occ ->
            val other = occ.addCalendar("Versteckt")
            occ.server(event("a", "20260301", "Treffen sichtbar"))
            occ.server(event("b", "20260302", "Treffen versteckt"), other)
            val gone = occ.server(event("c", "20260303", "Treffen gel\u00f6scht"))
            occ.db.calendarQueries.updateCalendarHidden(true, other.value)
            occ.store.removeObject(gone)
            assertEquals(listOf("Treffen sichtbar"), EventSearch(occ.store).search("treffen") { today }.first().hits.map { it.title })
        }
    }

    @Test
    fun `a series lists every occurrence in the window`() = runTest {
        withOcc { occ ->
            occ.server(eventText("s", "DTSTART:20260105T090000Z", "DTEND:20260105T100000Z", "SUMMARY:Montagsrunde", "RRULE:FREQ=WEEKLY;COUNT=6"))
            val result = EventSearch(occ.store).search("montags") { today }.first()
            assertEquals(6, result.hits.size)
            assertEquals(2, result.firstUpcomingIndex)
        }
    }
}
