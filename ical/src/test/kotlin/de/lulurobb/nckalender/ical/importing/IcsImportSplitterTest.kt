package de.lulurobb.nckalender.ical.importing

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.IcsFixtures
import de.lulurobb.nckalender.ical.event.EditorTestSupport.groups
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.importing.ImportProblem
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** IM-01, IM-02, IM-04, 6.11: splitting an import file into calendar objects. */
class IcsImportSplitterTest {

    private val berlin = Cal.berlin
    private val splitter = IcsImportSplitter(Cal.resolver, newUid = { "generated-uid-0001" })

    private fun split(text: String, users: List<String> = emptyList()) = splitter.split(text, berlin, users)

    private fun vevent(uid: String, vararg lines: String) =
        (listOf("BEGIN:VEVENT", "UID:$uid", "DTSTAMP:20261201T000000Z") + lines + "END:VEVENT").joinToString("\r\n")

    @Test
    fun `IM-02 one object per UID, METHOD and calendar extras are left out, event lines stay unchanged`() {
        val text = Cal.calendar(
            "METHOD:REQUEST", "X-WR-CALNAME:Imported",
            vevent("one@example.org", "DTSTART:20261210T100000Z", "DTEND:20261210T110000Z", "SUMMARY:First", "X-KEEP;A=\"b:c\":value"),
            vevent("two@example.org", "DTSTART;VALUE=DATE:20261211", "SUMMARY:Second"),
        )
        val result = split(text)
        assertNull(result.problem)
        assertEquals(listOf("one@example.org", "two@example.org"), result.candidates.map { it.uid })
        val first = result.candidates[0]
        assertEquals("First", first.title)
        assertEquals(EventTime.Timed(Instant.parse("2026-12-10T10:00:00Z"), Instant.parse("2026-12-10T11:00:00Z"), "UTC"), first.time)
        assertFalse(first.isSeries)
        assertNull(first.text.lines().firstOrNull { it.startsWith("METHOD") })
        assertTrue(first.text.contains("PRODID:-//Test//Test//EN"))
        assertTrue(!first.text.contains("X-WR-CALNAME"))
        // The event lines are the original ones.
        val originalLines = groups(text)
        for (line in groups(first.text).filter { it.startsWith("X-KEEP") || it.startsWith("SUMMARY") || it.startsWith("DTSTART") }) assertTrue(line in originalLines, line)
        assertEquals(first.text, IcsWriter.write(IcsParser.parse(first.text)))
    }

    @Test
    fun `a master and its overrides are one object`() {
        val result = split(IcsFixtures.read("04-series-with-override.ics"))
        val only = result.candidates.single()
        assertEquals(3, only.document.events.size)
        assertTrue(only.isSeries)
        assertEquals("Language course", only.title)
        assertEquals(EventTime.Timed(Instant.parse("2026-10-12T16:00:00Z"), Instant.parse("2026-10-12T17:30:00Z"), "Europe/Berlin"), only.time)
    }

    @Test
    fun `several VCALENDARs in one file and text around them`() {
        val result = split(IcsFixtures.read("18-lines-around-calendar.ics"))
        assertEquals(2, result.candidates.size)
        assertEquals(listOf("First calendar", "Second calendar in the same text"), result.candidates.map { it.title })
    }

    @Test
    fun `the same UID in two calendars is one object`() {
        val one = Cal.calendar(vevent("same@example.org", "DTSTART:20261210T100000Z", "SUMMARY:Master", "RRULE:FREQ=DAILY;COUNT=3"))
        val two = Cal.calendar(vevent("same@example.org", "RECURRENCE-ID:20261211T100000Z", "DTSTART:20261211T120000Z", "SUMMARY:Moved"))
        val result = split(one + two)
        assertEquals(1, result.candidates.size)
        assertEquals(2, result.candidates.single().document.events.size)
    }

    @Test
    fun `a VTIMEZONE comes along only for the events that use it`() {
        val result = split(IcsFixtures.read("16-multiple-events-timezones.ics"))
        assertEquals(2, result.candidates.size)
        val newYork = result.candidates[0]
        assertEquals(1, newYork.document.root.components("VTIMEZONE").size)
        assertEquals("America/New_York", newYork.document.root.component("VTIMEZONE")!!.property("TZID")!!.value)
        assertTrue(result.candidates[1].document.root.components("VTIMEZONE").isEmpty(), "an unknown zone without a VTIMEZONE has none to bring")
        val outlook = split(IcsFixtures.read("06-outlook-windows-zone.ics")).candidates.single()
        assertEquals("W. Europe Standard Time", outlook.document.root.component("VTIMEZONE")!!.property("TZID")!!.value)
        assertEquals(EventTime.Timed(Instant.parse("2026-11-18T09:00:00Z"), Instant.parse("2026-11-18T10:30:00Z"), "Europe/Berlin"), outlook.time)
    }

    @Test
    fun `tasks and journal entries are counted and skipped`() {
        val result = split(IcsFixtures.read("12-unknown-components-and-x-props.ics"))
        assertEquals(1, result.candidates.size)
        assertEquals(2, result.skippedTasks)
    }

    @Test
    fun `a file without events or without a calendar is a problem, not an exception`() {
        assertEquals(ImportProblem.UNREADABLE, split("this is not a calendar").problem)
        assertEquals(ImportProblem.UNREADABLE, splitter.split(ByteArray(0), berlin).problem)
        val tasksOnly = split(Cal.calendar("BEGIN:VTODO", "UID:t1", "SUMMARY:Task", "END:VTODO"))
        assertEquals(ImportProblem.NO_EVENTS, tasksOnly.problem)
        assertEquals(1, tasksOnly.skippedTasks)
        assertTrue(tasksOnly.candidates.isEmpty())
    }

    @Test
    fun `a missing UID gets a new one, a missing start or a cancelled event is skipped`() {
        val text = Cal.calendar(
            "BEGIN:VEVENT", "DTSTAMP:20261201T000000Z", "DTSTART:20261210T100000Z", "SUMMARY:No UID", "END:VEVENT",
            vevent("nostart@example.org", "SUMMARY:No start"),
            vevent("cancelled@example.org", "DTSTART:20261210T100000Z", "STATUS:CANCELLED"),
        )
        val result = split(text)
        assertEquals(listOf("generated-uid-0001"), result.candidates.map { it.uid })
        assertTrue(result.candidates.single().text.contains("UID:generated-uid-0001"))
        assertEquals(2, result.skippedEvents)
    }

    @Test
    fun `6_11 step 6 a foreign invitation is recognised with the user's addresses`() {
        val ics = IcsFixtures.read("07-invitation-attendees.ics").replace("BEGIN:VCALENDAR\n", "BEGIN:VCALENDAR\nMETHOD:REQUEST\n")
        assertTrue(split(ics, listOf("mailto:USER@example.org")).candidates.single().isInvitation)
        assertFalse(split(ics, listOf("jane.doe@example.org")).candidates.single().isInvitation)
        assertFalse(split(ics).candidates.single().isInvitation)
        assertNull(split(ics).candidates.single().document.root.property("METHOD"))
    }

    @Test
    fun `a file as bytes with folded UTF-8 is read`() {
        val bytes = IcsFixtures.read("13-folded-utf8.ics").toByteArray(Charsets.UTF_8)
        val only = splitter.split(bytes, berlin).candidates.single()
        assertTrue(only.title.startsWith("Gr\u00fcnkohlessen"))
        assertNotNull(only.location)
    }

    // ---- IM-04: update of an existing object ----

    private val stored = Cal.calendar(
        vevent(
            "one@example.org", "DTSTART:20261210T100000Z", "DTEND:20261210T110000Z", "SUMMARY:Old title", "LOCATION:Old place",
            "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT15M", "END:VALARM",
        ),
    )

    @Test
    fun `IM-04 the events of the file replace the old ones and the local alarms stay`() {
        val file = Cal.calendar(vevent("one@example.org", "DTSTART:20261210T120000Z", "DTEND:20261210T130000Z", "SUMMARY:New title", "SEQUENCE:4"))
        val candidate = split(file).candidates.single()
        val updated = splitter.replaceInto(stored, candidate)!!
        val event = IcsParser.parse(updated).events.single()
        assertEquals("New title", event.property("SUMMARY")!!.value)
        assertEquals("DTSTART:20261210T120000Z", IcsWriter.writeProperty(event.property("DTSTART")!!).trim())
        assertNull(event.property("LOCATION"))
        assertEquals("-PT15M", event.components("VALARM").single().property("TRIGGER")!!.value, "the local alarm stays")
    }

    @Test
    fun `IM-04 alarms of the file win over the local ones`() {
        val file = Cal.calendar(
            vevent("one@example.org", "DTSTART:20261210T120000Z", "SUMMARY:New", "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT1H", "END:VALARM"),
        )
        val updated = splitter.replaceInto(stored, split(file).candidates.single())!!
        assertEquals(listOf("-PT1H"), IcsParser.parse(updated).events.single().components("VALARM").map { it.property("TRIGGER")!!.value })
    }

    @Test
    fun `IM-04 a series with overrides replaces all events of the UID and adds a VTIMEZONE it lacked`() {
        val storedSeries = Cal.calendar(
            vevent("one@example.org", "DTSTART:20261210T100000Z", "RRULE:FREQ=DAILY;COUNT=3", "SUMMARY:Old"),
            vevent("one@example.org", "RECURRENCE-ID:20261211T100000Z", "DTSTART:20261211T110000Z", "SUMMARY:Old override"),
            vevent("other@example.org", "DTSTART:20261215T100000Z", "SUMMARY:Other object"),
        )
        val file = IcsFixtures.read("04-series-with-override.ics").replace("6f1c2d3e-0004-4a5b-8c9d-aaaaaaaaaa04", "one@example.org")
        val updated = splitter.replaceInto(storedSeries, split(file).candidates.single())!!
        val events = IcsParser.parse(updated).events
        assertEquals(4, events.size, "three of the file and the unrelated one")
        assertEquals("other@example.org", events.last().property("UID")!!.value)
        assertEquals(0, events.count { it.property("SUMMARY")?.value?.startsWith("Old") == true })
        assertNull(splitter.replaceInto("junk", split(file).candidates.single()))
    }
}
