package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.event.EditorTestSupport.assertOnlyTouched
import de.lulurobb.nckalender.ical.event.EditorTestSupport.berlin
import de.lulurobb.nckalender.ical.event.EditorTestSupport.changed
import de.lulurobb.nckalender.ical.event.EditorTestSupport.editor
import de.lulurobb.nckalender.ical.event.EditorTestSupport.fieldsOf
import de.lulurobb.nckalender.ical.event.EditorTestSupport.line
import de.lulurobb.nckalender.ical.event.EditorTestSupport.now
import de.lulurobb.nckalender.ical.event.EditorTestSupport.reader
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.SeriesScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** TE-05, TE-06, TE-10, TE-13: own colour, visibility and the share file, with synthetic events. */
class EventComfortTest {

    private fun event(vararg extra: String): String =
        (
            listOf(
                "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Test//EN", "BEGIN:VEVENT", "UID:comfort-1", "DTSTAMP:20261201T100000Z",
                "DTSTART:20261215T090000Z", "DTEND:20261215T100000Z", "SUMMARY:Planung", "SEQUENCE:1",
            ) + extra + listOf("END:VEVENT", "END:VCALENDAR")
            ).joinToString("\r\n") + "\r\n"

    private fun edit(ics: String, fields: de.lulurobb.nckalender.model.event.EventFields) =
        editor.apply(ics, "", fields, SeriesScope.ALL, now, berlin, emptyList())

    @Test
    fun `the reader gives colour and visibility, unknown class counts as public`() {
        fun content(ics: String): EventContent {
            val parsed = reader.parse(IcsParser.parse(ics), berlin)!!
            return reader.readOccurrence(parsed, "", berlin, emptyList())!!
        }
        val coloured = content(event("COLOR:seagreen", "CLASS:CONFIDENTIAL"))
        assertEquals("seagreen", coloured.color)
        assertEquals(EventVisibility.BUSY, coloured.visibility)
        val plain = content(event())
        assertNull(plain.color)
        assertEquals(EventVisibility.PUBLIC, plain.visibility)
        assertEquals(EventVisibility.PRIVATE, content(event("CLASS:private")).visibility)
        assertEquals(EventVisibility.PUBLIC, content(event("CLASS:X-SECRET")).visibility)
        assertEquals("seagreen", coloured.toDetail(de.lulurobb.nckalender.model.OccurrenceRef(de.lulurobb.nckalender.model.ObjectId(1), ""), de.lulurobb.nckalender.model.CalendarId(1), true, true).color)
    }

    @Test
    fun `setting a colour writes only COLOR and the stamps`() {
        val ics = event()
        val result = changed(edit(ics, fieldsOf(ics).copy(color = "crimson")))
        assertOnlyTouched(ics, result, "COLOR", "DTSTAMP", "LAST-MODIFIED")
        assertEquals("COLOR:crimson", line(result, "COLOR"))
        assertEquals("SEQUENCE:1", line(result, "SEQUENCE"))
    }

    @Test
    fun `removing the colour deletes the line, changing it replaces the value`() {
        val ics = event("COLOR:teal")
        val changedColor = changed(edit(ics, fieldsOf(ics).copy(color = "sienna")))
        assertEquals("COLOR:sienna", line(changedColor, "COLOR"))
        val removed = changed(edit(ics, fieldsOf(ics).copy(color = null)))
        assertNull(line(removed, "COLOR"))
        assertOnlyTouched(ics, removed, "COLOR", "DTSTAMP", "LAST-MODIFIED")
    }

    @Test
    fun `visibility writes CLASS for busy and private and drops it for public`() {
        val ics = event()
        val busy = changed(edit(ics, fieldsOf(ics).copy(visibility = EventVisibility.BUSY)))
        assertEquals("CLASS:CONFIDENTIAL", line(busy, "CLASS"))
        val priv = changed(edit(busy, fieldsOf(busy).copy(visibility = EventVisibility.PRIVATE)))
        assertEquals("CLASS:PRIVATE", line(priv, "CLASS"))
        val back = changed(edit(priv, fieldsOf(priv).copy(visibility = EventVisibility.PUBLIC)))
        assertNull(line(back, "CLASS"))
        assertOnlyTouched(ics, back, "DTSTAMP", "LAST-MODIFIED")
    }

    @Test
    fun `TE-13 unknown colour and class values are kept when something else changes`() {
        val ics = event("COLOR:#12ab9f", "CLASS:X-SECRET")
        assertEquals(EditResult.Unchanged, edit(ics, fieldsOf(ics)))
        val result = changed(edit(ics, fieldsOf(ics).copy(title = "Planung 2")))
        assertOnlyTouched(ics, result, "SUMMARY", "DTSTAMP", "LAST-MODIFIED")
        assertEquals("COLOR:#12ab9f", line(result, "COLOR"))
        assertEquals("CLASS:X-SECRET", line(result, "CLASS"))
    }

    @Test
    fun `a form that does not know colour and visibility leaves them as they are`() {
        // A gesture move builds its fields from the stored event; the defaults of EventFields are not used for stored values by the service,
        // but the editor itself writes what it is given: equal values are a no-op.
        val ics = event("COLOR:seagreen", "CLASS:PRIVATE")
        assertEquals(EditResult.Unchanged, edit(ics, fieldsOf(ics)))
    }

    @Test
    fun `a new event carries colour and visibility, public writes no CLASS`() {
        val base = fieldsOf(event()).copy(recurrence = RecurrenceChoice.None)
        val builder = NewEventBuilder(newUid = { "new-uid" })
        val coloured = builder.build(base.copy(color = "royalblue", visibility = EventVisibility.BUSY), now, berlin).text
        assertTrue(coloured.contains("COLOR:royalblue\r\n"))
        assertTrue(coloured.contains("CLASS:CONFIDENTIAL\r\n"))
        val plain = builder.build(base, now, berlin).text
        assertFalse(plain.contains("COLOR:"))
        assertFalse(plain.contains("CLASS:"))
    }

    // ---- share file (TE-10) ----

    private val shareSource = listOf(
        "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Test//EN",
        "BEGIN:VTIMEZONE", "TZID:Europe/Berlin", "BEGIN:STANDARD", "DTSTART:19701025T030000", "TZOFFSETFROM:+0200", "TZOFFSETTO:+0100", "END:STANDARD", "END:VTIMEZONE",
        "BEGIN:VTIMEZONE", "TZID:America/New_York", "BEGIN:STANDARD", "DTSTART:19701101T020000", "TZOFFSETFROM:-0400", "TZOFFSETTO:-0500", "END:STANDARD", "END:VTIMEZONE",
        "BEGIN:VEVENT", "UID:series-1", "DTSTAMP:20261201T100000Z", "DTSTART;TZID=Europe/Berlin:20261215T090000", "DTEND;TZID=Europe/Berlin:20261215T100000",
        "RRULE:FREQ=WEEKLY;COUNT=3", "SUMMARY:Jour fixe", "ORGANIZER:mailto:boss@example.org", "ATTENDEE;CN=Test:mailto:me@example.org",
        "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT15M", "DESCRIPTION:x", "END:VALARM", "END:VEVENT",
        "BEGIN:VEVENT", "UID:series-1", "DTSTAMP:20261201T100000Z", "RECURRENCE-ID;TZID=Europe/Berlin:20261222T090000", "DTSTART;TZID=Europe/Berlin:20261222T110000",
        "DTEND;TZID=Europe/Berlin:20261222T120000", "SUMMARY:Jour fixe verschoben",
        "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT5M", "DESCRIPTION:y", "END:VALARM", "END:VEVENT",
        "BEGIN:VEVENT", "UID:other", "DTSTAMP:20261201T100000Z", "DTSTART;TZID=America/New_York:20261215T090000", "SUMMARY:Fremd", "END:VEVENT",
        "END:VCALENDAR",
    ).joinToString("\r\n") + "\r\n"

    @Test
    fun `the share file holds the series with its override, the used zone, the attendees and no alarms`() {
        val text = EventSharing.icsFor(shareSource)!!
        assertFalse(text.contains("VALARM"))
        assertTrue(text.contains("RRULE:FREQ=WEEKLY;COUNT=3"))
        assertTrue(text.contains("SUMMARY:Jour fixe verschoben"))
        assertTrue(text.contains("ATTENDEE;CN=Test:mailto:me@example.org"))
        assertTrue(text.contains("ORGANIZER:mailto:boss@example.org"))
        assertTrue(text.contains("TZID:Europe/Berlin"))
        assertFalse(text.contains("America/New_York"), "a zone nobody uses is left out")
        assertFalse(text.contains("Fremd"), "an event of another UID is not part of the share")
        val parsed = IcsParser.parse(text)
        assertEquals(2, parsed.events.size)
        assertEquals(1, parsed.root.components("VTIMEZONE").size)
    }

    @Test
    fun `the share file of unreadable or event free text is null`() {
        assertNull(EventSharing.icsFor("no calendar"))
        assertNull(EventSharing.icsFor("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n"))
    }
}
