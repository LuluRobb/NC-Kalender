package de.lulurobb.nckalender.ical.text

import de.lulurobb.nckalender.ical.IcsFixtures
import de.lulurobb.nckalender.ical.withCrlf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class IcsParserTest {

    private fun parseFixture(name: String): IcsDocument = IcsParser.parse(IcsFixtures.read(name))

    private fun wrap(vararg lines: String): String =
        (listOf("BEGIN:VCALENDAR", "VERSION:2.0") + lines + "END:VCALENDAR").joinToString("\r\n", postfix = "\r\n")

    @Test
    fun `parses the component tree of a simple event`() {
        val doc = parseFixture("01-webcal-simple.ics")
        assertEquals("VCALENDAR", doc.root.name)
        assertEquals("2.0", doc.root.property("VERSION")?.value)
        assertEquals(listOf("VTIMEZONE", "VEVENT"), doc.root.components().map { it.name })
        val event = doc.events.single()
        assertEquals("Team meeting", event.property("SUMMARY")?.value)
        val start = assertNotNull(event.property("DTSTART"))
        assertEquals("20261209T140000", start.value)
        assertEquals(listOf(IcsParameter("TZID", "Europe/Berlin")), start.params)
        val zone = doc.root.component("VTIMEZONE")!!
        assertEquals(listOf("DAYLIGHT", "STANDARD"), zone.components().map { it.name })
    }

    @Test
    fun `values stay raw and escaped`() {
        val event = parseFixture("01-webcal-simple.ics").events.single()
        assertEquals("Room 4.01\\, Building A", event.property("LOCATION")?.value)
    }

    @Test
    fun `property names and parameter names are upper case`() {
        val event = parseFixture("17-odd-formatting.ics").events.single()
        assertEquals("VEVENT", event.name)
        val start = assertNotNull(event.property("DTSTART"))
        assertEquals("DTSTART", start.name)
        assertEquals(listOf("TZID", "X-FLAG"), start.params.map { it.name })
        assertEquals("Europe/Berlin", start.paramValue("tzid"))
        assertEquals(emptyList(), start.param("X-FLAG")?.values)
    }

    @Test
    fun `quoted parameter values may contain separators`() {
        val event = parseFixture("07-invitation-attendees.ics").events.single()
        val organizer = event.property("ORGANIZER")!!
        assertEquals("Doe, Jane", organizer.paramValue("CN"))
        assertEquals("mailto:jane.doe@example.org", organizer.value)

        val delegated = event.properties("ATTENDEE").last()
        assertEquals(listOf("mailto:a@example.org", "mailto:b@example.org"), delegated.param("DELEGATED-FROM")?.values)
        assertEquals("mailto:user@example.org", delegated.value)
    }

    @Test
    fun `colon in a quoted TZID and in the value are not confused`() {
        val events = parseFixture("16-multiple-events-timezones.ics").events
        val start = events.last().property("DTSTART")!!
        assertEquals("Custom Zone: Test", start.paramValue("TZID"))
        assertEquals("20261216T090000", start.value)

        val custom = parseFixture("12-unknown-components-and-x-props.ics").events.single().property("X-CUSTOM-FIELD")!!
        assertEquals("one", custom.paramValue("X-PARAM"))
        assertEquals("two;three", custom.paramValue("X-OTHER"))
        assertEquals("custom value with : colon and ; semicolon", custom.value)
    }

    @Test
    fun `an empty value and a value with colons are kept`() {
        val doc = parseFixture("12-unknown-components-and-x-props.ics")
        assertEquals("", doc.events.single().property("X-EMPTY")?.value)
        val apple = parseFixture("08-apple-style.ics").events.single().property("X-APPLE-STRUCTURED-LOCATION")!!
        assertEquals("geo:52.520000,13.405000", apple.value)
        assertEquals("Example Street 1\\, 12345 Sample City", apple.paramValue("X-ADDRESS"))
    }

    @Test
    fun `folded lines are unfolded with exactly one space removed`() {
        val event = parseFixture("13-folded-utf8.ics").events.single()
        assertEquals("Grünkohlessen mit Familie Müller-Lüdenscheidt – Fußball & Glühwein", event.property("SUMMARY")?.value)
        val description = event.property("DESCRIPTION")!!.value
        assertTrue(description.startsWith("Bitte mitbringen: Äpfel, Öl, Süßigkeiten, Schokolade und viele weitere Köstlichkeiten"))
        assertTrue(description.contains("日本語のテキスト und 😀 Emoji am Zeilenanfang"), description)
        assertEquals(3, event.property("DESCRIPTION")!!.rawLines!!.size)
    }

    @Test
    fun `a tab continues the previous line`() {
        val event = parseFixture("17-odd-formatting.ics").events.single()
        assertEquals("First part of a long textcontinued after a tab", event.property("DESCRIPTION")?.value)
    }

    @Test
    fun `lines without colon and blank lines are kept as unparsed lines`() {
        val event = parseFixture("17-odd-formatting.ics").events.single()
        val unparsed = event.children.filterIsInstance<IcsUnparsed>()
        assertEquals(listOf(listOf("x-garbage line without colon"), listOf("")), unparsed.map { it.rawLines })
    }

    @Test
    fun `group prefix stays part of the name`() {
        val event = parseFixture("17-odd-formatting.ics").events.single()
        assertNotNull(event.property("ITEM1.X-GROUPED"))
    }

    @Test
    fun `unknown components nest and stay in the tree`() {
        val event = parseFixture("12-unknown-components-and-x-props.ics").events.single()
        val custom = event.component("X-CUSTOM-COMPONENT")!!
        assertEquals("1", custom.property("X-INNER")?.value)
        assertEquals("2", custom.component("X-NESTED")!!.property("X-DEEP")?.value)
        val root = parseFixture("12-unknown-components-and-x-props.ics").root
        assertEquals(listOf("VEVENT", "VTODO", "VJOURNAL", "VFREEBUSY"), root.components().map { it.name })
    }

    @Test
    fun `alarms are sub-components in order`() {
        val event = parseFixture("05-alarms.ics").events.single()
        assertEquals(5, event.components("VALARM").size)
        assertEquals("AUDIO", event.components("VALARM")[2].property("ACTION")?.value)
        assertEquals("END", event.components("VALARM")[2].property("TRIGGER")?.paramValue("RELATED"))
    }

    @Test
    fun `a missing END at the end is completed on write`() {
        val text = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:x\r\nSUMMARY:Open\r\n"
        val doc = IcsParser.parse(text)
        assertEquals("Open", doc.events.single().property("SUMMARY")?.value)
        assertEquals(text + "END:VEVENT\r\nEND:VCALENDAR\r\n", IcsWriter.write(doc))
    }

    @Test
    fun `an END of an outer component closes the open inner ones`() {
        val text = wrap("BEGIN:VEVENT", "UID:x", "BEGIN:VALARM", "ACTION:DISPLAY", "END:VEVENT", "BEGIN:VEVENT", "UID:y", "END:VEVENT")
        val doc = IcsParser.parse(text)
        assertEquals(2, doc.events.size)
        assertEquals(1, doc.events[0].components("VALARM").size)
        val expected = wrap("BEGIN:VEVENT", "UID:x", "BEGIN:VALARM", "ACTION:DISPLAY", "END:VALARM", "END:VEVENT", "BEGIN:VEVENT", "UID:y", "END:VEVENT")
        assertEquals(expected, IcsWriter.write(doc))
    }

    @Test
    fun `an END without a matching BEGIN is kept as an unparsed line`() {
        val text = wrap("BEGIN:VEVENT", "UID:x", "END:VTODO", "SUMMARY:After", "END:VEVENT")
        val doc = IcsParser.parse(text)
        val event = doc.events.single()
        assertEquals("After", event.property("SUMMARY")?.value)
        assertEquals(listOf(listOf("END:VTODO")), event.children.filterIsInstance<IcsUnparsed>().map { it.rawLines })
        assertEquals(text, IcsWriter.write(doc))
    }

    @Test
    fun `a BEGIN without a name stays unparsed and gets no invented END`() {
        val text = wrap("BEGIN:VEVENT", "BEGIN:", "UID:x", "END:", "END:VEVENT")
        val doc = IcsParser.parse(text)
        assertEquals(listOf("BEGIN:", "END:"), doc.events.single().children.filterIsInstance<IcsUnparsed>().map { it.rawLines.single() })
        assertEquals(text, IcsWriter.write(doc))
    }

    @Test
    fun `text without a VCALENDAR is rejected`() {
        assertFailsWith<IcsParseException> { IcsParser.parse("") }
        assertFailsWith<IcsParseException> { IcsParser.parse("hello world") }
        assertFailsWith<IcsParseException> { IcsParser.parse("BEGIN:VEVENT\r\nUID:x\r\nEND:VEVENT\r\n") }
    }

    @Test
    fun `a byte order mark is removed`() {
        val text = "\uFEFF" + wrap("BEGIN:VEVENT", "UID:x", "END:VEVENT")
        val doc = IcsParser.parse(text)
        assertEquals(wrap("BEGIN:VEVENT", "UID:x", "END:VEVENT"), IcsWriter.write(doc))
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + wrap("BEGIN:VEVENT", "END:VEVENT").toByteArray()
        assertEquals(1, IcsParser.parse(bytes).events.size)
    }

    @Test
    fun `bytes that are not UTF-8 fall back to windows-1252 without replacement characters`() {
        val latin1 = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nSUMMARY:Grüße\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
            .toByteArray(Charsets.ISO_8859_1)
        val doc = IcsParser.parse(latin1)
        assertEquals("Grüße", doc.events.single().property("SUMMARY")?.value)
    }

    @Test
    fun `lines before and after the calendar are kept`() {
        val doc = parseFixture("18-lines-around-calendar.ics")
        assertEquals(1, doc.events.size)
        assertEquals("First calendar", doc.events.single().property("SUMMARY")?.value)
        val text = IcsFixtures.read("18-lines-around-calendar.ics").withCrlf()
        assertEquals(text, IcsWriter.write(doc))
    }

    @Test
    fun `a missing final line break stays missing`() {
        val doc = parseFixture("19-no-final-line-break.ics")
        assertFalse(IcsWriter.write(doc).endsWith("\r\n"))
    }

    @Test
    fun `parsed properties keep their original lines`() {
        val event = parseFixture("13-folded-utf8.ics").events.single()
        assertTrue(event.property("SUMMARY")!!.isOriginal)
    }

    @Test
    fun `lookups are case-insensitive and return the same objects`() {
        val event = parseFixture("03-weekly-exdate.ics").events.single()
        assertSame(event.property("exdate"), event.properties("EXDATE").first())
        assertEquals(2, event.properties("EXDATE").size)
        assertNull(event.property("ATTENDEE"))
    }
}
