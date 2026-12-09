package de.lulurobb.nckalender.core.search

import de.lulurobb.nckalender.core.occurrence.calendarText
import de.lulurobb.nckalender.core.occurrence.eventText
import de.lulurobb.nckalender.core.occurrence.vevent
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
            val search = EventSearch(occ.store, occ.reader)

            assertEquals(listOf("Sonstiges", "Zahnarzt"), search.search("zahnarzt") { today }.first().hits.map { it.title })
            assertEquals(listOf("Urlaub planen"), search.search("PRAXIS") { today }.first().hits.map { it.title })
        }
    }

    @Test
    fun `a legacy colour override from older builds is ignored in the hits`() = runTest {
        withOcc { occ ->
            occ.server(event("c", "20260320", "Zahnarzt"))
            occ.db.calendarQueries.updateCalendarColorOverride(0xFFD6336CL, occ.calendar.value)
            val hit = EventSearch(occ.store, occ.reader).search("zahnarzt") { today }.first().hits.single()
            assertEquals(0xFF3366CC.toInt(), hit.color)
        }
    }

    @Test
    fun `SU-01 past events are found and the first upcoming hit is marked`() = runTest {
        withOcc { occ ->
            occ.server(event("p", "20251201", "Treffen alt"))
            occ.server(event("q", "20260301", "Treffen neu"))
            val result = EventSearch(occ.store, occ.reader).search("treffen") { today }.first()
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
            val search = EventSearch(occ.store, occ.reader)
            assertEquals(listOf("\u00c4rztin Besuch"), search.search("\u00e4rztin") { today }.first().hits.map { it.title })
            assertEquals(listOf("Arzt Besuch"), search.search("arzt") { today }.first().hits.map { it.title })
        }
    }

    @Test
    fun `a text shorter than two characters gives no hits`() = runTest {
        withOcc { occ ->
            occ.server(event("a", "20260301", "Abc"))
            assertTrue(EventSearch(occ.store, occ.reader).search(" a ") { today }.first().hits.isEmpty())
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
            assertEquals(listOf("Treffen sichtbar"), EventSearch(occ.store, occ.reader).search("treffen") { today }.first().hits.map { it.title })
        }
    }

    @Test
    fun `a series lists every occurrence in the window`() = runTest {
        withOcc { occ ->
            occ.server(eventText("s", "DTSTART:20260105T090000Z", "DTEND:20260105T100000Z", "SUMMARY:Montagsrunde", "RRULE:FREQ=WEEKLY;COUNT=6"))
            val result = EventSearch(occ.store, occ.reader).search("montags") { today }.first()
            assertEquals(6, result.hits.size)
            assertEquals(2, result.firstUpcomingIndex)
        }
    }

    @Test
    fun `a series beyond the window is listed once at its first start with the outside mark`() = runTest {
        withOcc { occ ->
            occ.server(eventText("f", "DTSTART:20450105T090000Z", "DTEND:20450105T100000Z", "SUMMARY:Ferne Serie", "RRULE:FREQ=WEEKLY"))
            val result = EventSearch(occ.store, occ.reader).search("ferne") { today }.first()
            assertEquals(1, result.hits.size)
            assertTrue(result.hits.single().ref in result.outsideWindow)
            assertEquals(utc("2045-01-05T09:00:00Z"), (result.hits.single().time as de.lulurobb.nckalender.model.EventTime.Timed).start)
        }
    }

    @Test
    fun `an override is searched by its own description and only its row matches`() = runTest {
        withOcc { occ ->
            occ.server(
                calendarText(
                    vevent("o", "DTSTART:20260105T090000Z", "DTEND:20260105T100000Z", "SUMMARY:Runde", "RRULE:FREQ=WEEKLY;COUNT=4"),
                    vevent(
                        "o", "RECURRENCE-ID:20260112T090000Z", "DTSTART:20260112T090000Z", "DTEND:20260112T100000Z",
                        "SUMMARY:Runde", "DESCRIPTION:Sondergast Mueller",
                    ),
                ),
            )
            val result = EventSearch(occ.store, occ.reader).search("sondergast") { today }.first()
            assertEquals(listOf(utc("2026-01-12T09:00:00Z")), result.hits.map { (it.time as de.lulurobb.nckalender.model.EventTime.Timed).start })
        }
    }

    @Test
    fun `a decomposed umlaut in the text matches the composed one typed`() = runTest {
        withOcc { occ ->
            occ.server(event("n", "20260301", "Cafe\u0301 Treffen"))
            assertEquals(1, EventSearch(occ.store, occ.reader).search("caf\u00e9") { today }.first().hits.size)
        }
    }

    @Test
    fun `a hit takes the own event colour`() = runTest {
        withOcc { occ ->
            occ.server(event("k", "20260301", "Farbig", "COLOR:red"))
            val hit = EventSearch(occ.store, occ.reader).search("farbig") { today }.first().hits.single()
            assertEquals(de.lulurobb.nckalender.model.event.EventColors.displayArgb("red"), hit.color)
        }
    }
}
