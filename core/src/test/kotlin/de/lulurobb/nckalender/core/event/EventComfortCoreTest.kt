package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.calendar.CalendarPalette
import de.lulurobb.nckalender.core.occurrence.calendarText
import de.lulurobb.nckalender.core.occurrence.eventText
import de.lulurobb.nckalender.core.occurrence.utc
import de.lulurobb.nckalender.core.occurrence.vevent
import de.lulurobb.nckalender.core.occurrence.withOcc
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** TE-04 to TE-06, TE-09, TE-10, TE-13 in the core: colours in the lists, suggestions, the share file, duplicate and lossless edits. */
class EventComfortCoreTest {

    private val march = utc("2026-03-01T00:00:00Z") to utc("2026-04-01T00:00:00Z")
    private fun timed(day: Int, vararg extra: String) = arrayOf("DTSTART:202603${day}T090000Z", "DTEND:202603${day}T100000Z", "SUMMARY:E$day", *extra)

    // ---- TE-05 colours in the views ----

    @Test
    fun `TE-05 an event colour shows in the list as the nearest palette colour, an event without one keeps the calendar colour`() = runTest {
        withOcc { occ ->
            val coloured = occ.server(eventText("c", *timed(10, "COLOR:seagreen")))
            val unknown = occ.server(eventText("u", *timed(11, "COLOR:#1e90ff")))
            val plain = occ.server(eventText("p", *timed(12)))
            val garbage = occ.server(eventText("g", *timed(13, "COLOR:not-a-colour")))
            val list = occ.queries.occurrencesOnce(march.first, march.second).associateBy { it.ref.objectId }
            assertEquals(0xFF23824A.toInt(), list.getValue(coloured).color)
            assertEquals(0xFF2D6FD6.toInt(), list.getValue(unknown).color, "dodgerblue is shown as the nearest palette colour")
            val calendarColor = list.getValue(plain).color
            assertEquals(calendarColor, list.getValue(garbage).color, "an unreadable value falls back to the calendar colour")
            assertTrue(CalendarPalette.COLORS.contains(calendarColor) || calendarColor != 0)
        }
    }

    @Test
    fun `TE-05 an override without its own colour shows the colour of the series, one with its own shows that`() = runTest {
        withOcc { occ ->
            val text = calendarText(
                vevent("s", "DTSTART:20260310T090000Z", "DTEND:20260310T100000Z", "SUMMARY:Series", "RRULE:FREQ=DAILY;COUNT=3", "COLOR:crimson"),
                vevent("s", "RECURRENCE-ID:20260311T090000Z", "DTSTART:20260311T110000Z", "DTEND:20260311T120000Z", "SUMMARY:Moved", "COLOR:teal"),
                vevent("s", "RECURRENCE-ID:20260312T090000Z", "DTSTART:20260312T090000Z", "DTEND:20260312T100000Z", "SUMMARY:Same colour"),
            )
            occ.server(text)
            val colours = occ.queries.occurrencesOnce(march.first, march.second).sortedBy { it.title }.associate { it.title to it.color }
            assertEquals(0xFFD6336C.toInt(), colours["Series"])
            assertEquals(0xFF0F7C84.toInt(), colours["Moved"])
            assertEquals(0xFFD6336C.toInt(), colours["Same colour"])
        }
    }

    @Test
    fun `TE-05 rows written before the colour column get it in one full pass, old events, parameters and file objects included`() = runTest {
        withOcc(largeObjectBytes = 300) { occ ->
            val id = occ.server(eventText("c", *timed(10, "COLOR;X-NAME=a:seagreen")))
            val old = occ.server(eventText("o", "DTSTART:20150310T090000Z", "DTEND:20150310T100000Z", "SUMMARY:Old", "COLOR:crimson"))
            val big = occ.server(eventText("b", *timed(11, "COLOR:teal", "X-FILL:" + "x".repeat(600))))
            assertTrue(occ.store.storedObject(big)!!.largeContent)
            occ.server(eventText("p", *timed(12)))
            occ.env.driver.execute(null, "UPDATE occurrence SET event_color = NULL", 0)
            assertEquals(3, occ.materializer.backfillEventColors())
            val now = occ.queries.occurrencesOnce(march.first, march.second).associateBy { it.ref.objectId }
            assertEquals(0xFF23824A.toInt(), now.getValue(id).color)
            assertEquals(0xFF0F7C84.toInt(), now.getValue(big).color)
            val past = occ.queries.occurrencesOnce(utc("2015-03-01T00:00:00Z"), utc("2015-04-01T00:00:00Z"))
            assertEquals(0xFFD6336C.toInt(), past.single { it.ref.objectId == old }.color)
        }
    }

    @Test
    fun `TE-05 an override form shows the inherited colour and a change of the title does not copy it`() = runTest {
        withEvents { e ->
            val text = seriesIcs("ov-1", "FREQ=WEEKLY;COUNT=6", "COLOR:seagreen", "CLASS:PRIVATE").replace(
                "END:VEVENT",
                "END:VEVENT\r\nBEGIN:VEVENT\r\nUID:ov-1\r\nDTSTAMP:20260101T000000Z\r\nRECURRENCE-ID;TZID=Europe/Berlin:20260112T100000\r\nDTSTART;TZID=Europe/Berlin:20260112T100000\r\nDTEND;TZID=Europe/Berlin:20260112T110000\r\nSUMMARY:Override\r\nEND:VEVENT",
            )
            val id = e.server(text)
            val ref = e.ref(id, SECOND)
            val form = assertNotNull(e.service.fieldsForEdit(ref, SeriesScope.THIS))
            assertEquals("seagreen", form.color)
            assertEquals(EventVisibility.PRIVATE, form.visibility)
            e.service.updateEvent(ref, SeriesScope.THIS, form.copy(title = "Override 2"))
            val result = e.text(id)
            assertContains(result, "SUMMARY:Override 2")
            assertEquals(1, Regex("COLOR:").findAll(result).count(), "only the series has a COLOR line")
            assertEquals(1, Regex("CLASS:").findAll(result).count())
        }
    }

    @Test
    fun `TE-05 TE-06 the detail carries colour and visibility`() = runTest {
        withOcc { occ ->
            val id = occ.server(eventText("c", *timed(10, "COLOR:sienna", "CLASS:PRIVATE")))
            val detail = assertNotNull(occ.queries.detail(OccurrenceRef(id, "")))
            assertEquals("sienna", detail.color)
            assertEquals(EventVisibility.PRIVATE, detail.visibility)
        }
    }

    // ---- TE-04 suggestions ----

    @Test
    fun `TE-04 suggestions come from stored locations, most used first, with prefix before word match`() = runTest {
        withOcc { occ ->
            occ.server(eventText("a", *timed(10, "LOCATION:Berlin Mitte")))
            occ.server(eventText("b", *timed(11, "LOCATION:Berlin Mitte")))
            occ.server(eventText("c", *timed(12, "LOCATION:Berlin Hauptbahnhof")))
            occ.server(eventText("d", *timed(13, "LOCATION:Cafe Berlin")))
            occ.server(eventText("e", *timed(14, "LOCATION:Hamburg")))
            assertEquals(listOf("Berlin Mitte", "Berlin Hauptbahnhof", "Cafe Berlin"), occ.queries.locationSuggestions("ber"))
            assertEquals(emptyList(), occ.queries.locationSuggestions("  "))
            assertEquals(listOf("Hamburg"), occ.queries.locationSuggestions("ham"))
        }
    }

    @Test
    fun `TE-04 a deleted event no longer gives its location`() = runTest {
        withOcc { occ ->
            val id = occ.server(eventText("a", *timed(10, "LOCATION:Rathaus")))
            assertEquals(listOf("Rathaus"), occ.queries.locationSuggestions("rat"))
            occ.db.calendarObjectQueries.markObjectDeleted(updatedAt = 1L, id = id.value)
            assertEquals(emptyList(), occ.queries.locationSuggestions("rat"))
        }
    }

    // ---- TE-10 the share file ----

    @Test
    fun `TE-10 the share file of a stored event has no personal alarms and keeps the attendees`() = runTest {
        withOcc { occ ->
            val text = calendarText(
                vevent(
                    "s", *timed(10, "ATTENDEE:mailto:a@example.org", "ORGANIZER:mailto:o@example.org"),
                ).replace("END:VEVENT", "BEGIN:VALARM\r\nACTION:DISPLAY\r\nTRIGGER:-PT10M\r\nDESCRIPTION:x\r\nEND:VALARM\r\nEND:VEVENT"),
            )
            val id = occ.server(text)
            val ics = assertNotNull(occ.queries.shareIcs(OccurrenceRef(id, "")))
            assertFalse(ics.contains("VALARM"))
            assertContains(ics, "ATTENDEE:mailto:a@example.org")
            assertContains(ics, "SUMMARY:E10")
            assertNull(occ.queries.shareIcs(OccurrenceRef(de.lulurobb.nckalender.model.ObjectId(9999), "")))
        }
    }

    // ---- TE-09 duplicate and TE-13 lossless edits (service) ----

    @Test
    fun `TE-09 the copy of an event keeps recurrence, reminders, colour and visibility and is not saved`() = runTest {
        withEvents { e ->
            val id = e.server(
                seriesIcs(
                    "dup-1", "FREQ=WEEKLY;COUNT=6", "COLOR:seagreen", "CLASS:CONFIDENTIAL", "LOCATION:Raum 1", "ATTENDEE:mailto:x@example.org", "ORGANIZER:mailto:o@example.org",
                ).replace("END:VEVENT", "BEGIN:VALARM\r\nACTION:DISPLAY\r\nTRIGGER:-PT15M\r\nDESCRIPTION:x\r\nEND:VALARM\r\nEND:VEVENT"),
            )
            val before = e.allObjects()
            val copy = assertNotNull(e.service.fieldsForDuplicate(e.ref(id, SECOND)))
            assertEquals("Weekly", copy.title)
            assertEquals("seagreen", copy.color)
            assertEquals(EventVisibility.BUSY, copy.visibility)
            assertEquals("Raum 1", copy.location)
            assertEquals(listOf<ReminderSpec>(ReminderSpec.BeforeStart(15)), copy.reminders)
            assertTrue(copy.recurrence is RecurrenceChoice.Set)
            assertEquals(e.work, copy.calendarId)
            assertEquals(before, e.allObjects(), "nothing is saved by asking for the copy")

            val saved = e.service.createEvent(copy)
            assertTrue(saved is de.lulurobb.nckalender.model.event.ChangeResult.Saved)
            val created = e.allObjects().single { it != id }
            val text = e.text(created)
            assertContains(text, "COLOR:seagreen")
            assertContains(text, "CLASS:CONFIDENTIAL")
            assertContains(text, "RRULE:")
            assertFalse(text.contains("ATTENDEE"))
            assertFalse(text.contains("ORGANIZER"))
            assertTrue(!text.contains("UID:dup-1"), "a new UID")
        }
    }

    @Test
    fun `TE-09 the copy of an event in a read-only calendar goes to a writable one, nothing for a missing event`() = runTest {
        withEvents { e ->
            val readOnly = e.readOnlyCalendar("shared")
            val id = e.server(singleIcs("ro-1"), readOnly)
            val copy = assertNotNull(e.service.fieldsForDuplicate(e.ref(id)))
            assertEquals(e.work, copy.calendarId)
            assertNull(e.service.fieldsForDuplicate(e.ref(de.lulurobb.nckalender.model.ObjectId(9999))))
        }
    }

    @Test
    fun `TE-05 TE-06 the form changes colour and visibility, and a gesture move keeps them`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("c-1", "COLOR:teal", "CLASS:PRIVATE"))
            val ref = e.ref(id)
            val form = assertNotNull(e.service.fieldsForEdit(ref, SeriesScope.ALL))
            assertEquals("teal", form.color)
            assertEquals(EventVisibility.PRIVATE, form.visibility)

            // Moving by gesture: neither colour nor class is touched.
            val newTime = e.berlin("2026-02-10T14:00", "2026-02-10T15:00")
            e.service.moveEvent(ref, SeriesScope.ALL, newTime)
            assertContains(e.text(id), "COLOR:teal")
            assertContains(e.text(id), "CLASS:PRIVATE")

            val edit = assertNotNull(e.service.fieldsForEdit(ref, SeriesScope.ALL))
            e.service.updateEvent(ref, SeriesScope.ALL, edit.copy(color = "crimson", visibility = EventVisibility.PUBLIC))
            assertContains(e.text(id), "COLOR:crimson")
            assertFalse(e.text(id).contains("CLASS:"))

            val again = assertNotNull(e.service.fieldsForEdit(ref, SeriesScope.ALL))
            e.service.updateEvent(ref, SeriesScope.ALL, again.copy(color = null))
            assertFalse(e.text(id).contains("COLOR:"))
        }
    }

    @Test
    fun `TE-13 a form that did not touch colour and visibility leaves a foreign value alone`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("f-1", "COLOR:#12ab9f", "CLASS:X-SECRET"))
            val ref = e.ref(id)
            val form = assertNotNull(e.service.fieldsForEdit(ref, SeriesScope.ALL))
            e.service.updateEvent(ref, SeriesScope.ALL, form.copy(title = "Renamed"))
            assertContains(e.text(id), "COLOR:#12ab9f")
            assertContains(e.text(id), "CLASS:X-SECRET")
            assertContains(e.text(id), "SUMMARY:Renamed")
        }
    }
}
