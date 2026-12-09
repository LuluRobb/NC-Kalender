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

    private fun updated(result: ReplaceResult?): String {
        assertTrue(result is ReplaceResult.Updated, "expected Updated but was $result")
        return result.text
    }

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
        assertEquals(ImportProblem.UNREADABLE, splitter.split(ByteArray(0), berlin, emptyList()).problem)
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
        val only = splitter.split(bytes, berlin, emptyList()).candidates.single()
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
        val updated = updated(splitter.replaceInto(stored, candidate, emptyList()))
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
        val updated = updated(splitter.replaceInto(stored, split(file).candidates.single(), emptyList()))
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
        val updated = updated(splitter.replaceInto(storedSeries, split(file).candidates.single(), emptyList()))
        val events = IcsParser.parse(updated).events
        assertEquals(4, events.size, "three of the file and the unrelated one")
        assertEquals("other@example.org", events.last().property("UID")!!.value)
        assertEquals(0, events.count { it.property("SUMMARY")?.value?.startsWith("Old") == true })
        assertEquals(ReplaceResult.Unreadable, splitter.replaceInto("junk", split(file).candidates.single(), emptyList()))
    }

    // ---- review: first visible occurrence, versions, duplicates, METHOD, limits, reasons ----

    @Test
    fun `M5 a series whose first instance is excluded or cancelled is still imported`() {
        val excluded = Cal.calendar(vevent("ex@example.org", "DTSTART:20261210T100000Z", "DTEND:20261210T110000Z", "RRULE:FREQ=DAILY;COUNT=3", "EXDATE:20261210T100000Z", "SUMMARY:Series"))
        val only = split(excluded).candidates.single()
        assertEquals(Instant.parse("2026-12-11T10:00:00Z"), (only.time as EventTime.Timed).start)
        assertEquals("Series", only.title)

        val cancelledFirst = Cal.calendar(
            vevent("cf@example.org", "DTSTART:20261210T100000Z", "RRULE:FREQ=DAILY;COUNT=3", "SUMMARY:Series"),
            vevent("cf@example.org", "RECURRENCE-ID:20261210T100000Z", "DTSTART:20261210T100000Z", "STATUS:CANCELLED"),
        )
        assertEquals(Instant.parse("2026-12-11T10:00:00Z"), (split(cancelledFirst).candidates.single().time as EventTime.Timed).start)

        val allGone = Cal.calendar(vevent("gone@example.org", "DTSTART:20261210T100000Z", "RRULE:FREQ=DAILY;COUNT=2", "EXDATE:20261210T100000Z,20261211T100000Z"))
        val none = split(allGone)
        assertTrue(none.candidates.isEmpty())
        assertEquals(SkipReason.NO_OCCURRENCE, none.skipped.single().reason)
        val master = split(Cal.calendar(vevent("m@example.org", "DTSTART:20261210T100000Z", "RRULE:FREQ=DAILY;COUNT=2", "STATUS:CANCELLED")))
        assertEquals(SkipReason.CANCELLED, master.skipped.single().reason)
    }

    private fun versioned(uid: String, sequence: Int, stamp: String, vararg extra: String) =
        vevent(uid, "DTSTART:20261210T100000Z", "DTEND:20261210T110000Z", "SUMMARY:V$sequence", "SEQUENCE:$sequence", "DTSTAMP:$stamp", *extra).replace("DTSTAMP:20261201T000000Z\r\n", "")

    @Test
    fun `M6 a stored copy that is newer is not replaced, an equal version keeps the user's answer, a higher one replaces`() {
        val attendees = arrayOf("ORGANIZER:mailto:boss@example.org", "ATTENDEE;PARTSTAT=%s:mailto:me@example.org", "ATTENDEE;PARTSTAT=NEEDS-ACTION:mailto:other@example.org")
        fun object3(sequence: Int, stamp: String, partstat: String) = Cal.calendar(
            versioned("v@example.org", sequence, stamp, attendees[0], attendees[1].format(partstat), attendees[2]),
        )
        val stored = object3(3, "20261205T100000Z", "ACCEPTED")
        val users = listOf("me@example.org")

        // Lower SEQUENCE, or equal with an older DTSTAMP: not applied.
        val lower = split(object3(2, "20261206T100000Z", "NEEDS-ACTION")).candidates.single()
        assertEquals(2, lower.sequence)
        assertEquals(ReplaceResult.StoredIsNewer, splitter.replaceInto(stored, lower, users))
        val older = split(object3(3, "20261204T100000Z", "NEEDS-ACTION")).candidates.single()
        assertEquals(ReplaceResult.StoredIsNewer, splitter.replaceInto(stored, older, users))

        // Equal SEQUENCE, newer DTSTAMP: replaced, but the user's own PARTSTAT stays.
        val equal = split(object3(3, "20261206T100000Z", "NEEDS-ACTION")).candidates.single()
        val kept = updated(splitter.replaceInto(stored, equal, users))
        val keptAttendees = IcsParser.parse(kept).events.single().properties("ATTENDEE")
        assertEquals("ACCEPTED", keptAttendees.single { it.value.contains("me@") }.paramValue("PARTSTAT"))
        assertEquals("NEEDS-ACTION", keptAttendees.single { it.value.contains("other@") }.paramValue("PARTSTAT"))

        // Higher SEQUENCE: the organizer's update replaces, the answer is asked again.
        val higher = split(object3(4, "20261206T100000Z", "NEEDS-ACTION")).candidates.single()
        val replaced = updated(splitter.replaceInto(stored, higher, users))
        assertEquals("NEEDS-ACTION", IcsParser.parse(replaced).events.single().properties("ATTENDEE").single { it.value.contains("me@") }.paramValue("PARTSTAT"))
        assertEquals("V4", IcsParser.parse(replaced).events.single().property("SUMMARY")!!.value)
    }

    @Test
    fun `M7 per UID and RECURRENCE-ID only the best version is kept`() {
        val text = Cal.calendar(
            versioned("dup@example.org", 1, "20261201T100000Z"),
            versioned("dup@example.org", 2, "20261201T090000Z"),
            versioned("dup@example.org", 2, "20261202T090000Z"),
            vevent("dup@example.org", "RECURRENCE-ID:20261210T100000Z", "DTSTART:20261210T120000Z", "SUMMARY:Override A", "SEQUENCE:1"),
            vevent("dup@example.org", "RECURRENCE-ID:20261210T100000Z", "DTSTART:20261210T130000Z", "SUMMARY:Override B", "SEQUENCE:5"),
        )
        val result = split(text)
        val only = result.candidates.single()
        val events = only.document.events
        assertEquals(2, events.size, "one master and one override")
        assertEquals("V2", events.single { it.property("RECURRENCE-ID") == null }.property("SUMMARY")!!.value)
        assertEquals("20261202T090000Z", events.single { it.property("RECURRENCE-ID") == null }.property("DTSTAMP")!!.value)
        assertEquals("Override B", events.single { it.property("RECURRENCE-ID") != null }.property("SUMMARY")!!.value)
        assertEquals(3, result.skipped.count { it.reason == SkipReason.OLDER_DUPLICATE })
        assertEquals(3, result.skippedEvents, "events, not objects")
    }

    @Test
    fun `10 only events are imported - replies, counter proposals, refreshes and cancellations are not`() {
        fun file(method: String?) = Cal.calendar(*(listOfNotNull(method?.let { "METHOD:$it" }) + vevent("m@example.org", "DTSTART:20261210T100000Z", "SUMMARY:M")).toTypedArray())
        for (method in listOf(null, "PUBLISH", "REQUEST", "ADD")) assertEquals(1, split(file(method)).candidates.size, method.toString())
        for (method in listOf("REPLY", "COUNTER", "DECLINECOUNTER", "REFRESH")) {
            val result = split(file(method))
            assertTrue(result.candidates.isEmpty(), method)
            assertEquals(SkipReason.NOT_AN_EVENT_METHOD, result.skipped.single().reason, method)
            assertEquals(ImportProblem.NO_EVENTS, result.problem)
        }
        val cancel = split(file("CANCEL"))
        assertTrue(cancel.candidates.isEmpty())
        assertEquals(SkipReason.CANCELLATION, cancel.skipped.single().reason)
    }

    @Test
    fun `11 a hostile file is refused as too large`() {
        assertEquals(ImportProblem.TOO_LARGE, splitter.split(ByteArray(IcsImportSplitter.MAX_BYTES + 1), berlin, emptyList()).problem)
        val many = Cal.calendar(*(1..IcsImportSplitter.MAX_EVENTS + 1).map { vevent("u$it@example.org", "DTSTART:20261210T100000Z") }.toTypedArray())
        assertEquals(ImportProblem.TOO_LARGE, split(many).problem)
        val limit = Cal.calendar(*(1..IcsImportSplitter.MAX_EVENTS).map { vevent("u$it@example.org", "DTSTART:20261210T100000Z") }.toTypedArray())
        assertEquals(IcsImportSplitter.MAX_EVENTS, split(limit).candidates.size)
    }

    @Test
    fun `an empty UID line is replaced and a VTIMEZONE of another calendar of the file is found`() {
        val zone = arrayOf(
            "BEGIN:VTIMEZONE", "TZID:Shared Zone",
            "BEGIN:STANDARD", "DTSTART:19700101T000000", "TZOFFSETFROM:+0617", "TZOFFSETTO:+0617", "END:STANDARD", "END:VTIMEZONE",
        )
        val text = Cal.calendar(*zone) +
            Cal.calendar("BEGIN:VEVENT", "UID:", "DTSTAMP:20261201T000000Z", "DTSTART;TZID=Shared Zone:20261210T100000", "SUMMARY:Empty UID", "END:VEVENT")
        val only = split(text).candidates.single()
        assertEquals("generated-uid-0001", only.uid)
        assertEquals(1, only.text.lines().count { it.startsWith("UID:") }, "exactly one UID line")
        assertEquals(1, only.document.root.components("VTIMEZONE").size)
    }

    @Test
    fun `9 every skipped item has a reason and events are counted`() {
        val text = Cal.calendar(
            vevent("nostart@example.org", "SUMMARY:No start"),
            vevent("cancelled@example.org", "DTSTART:20261210T100000Z", "STATUS:CANCELLED"),
            vevent("fine@example.org", "DTSTART:20261210T100000Z", "SUMMARY:Fine"),
            "BEGIN:VTODO", "UID:t@example.org", "SUMMARY:Task", "END:VTODO",
        )
        val result = split(text)
        assertEquals(1, result.candidates.size)
        assertEquals(1, result.skippedTasks)
        assertEquals(2, result.skippedEvents)
        assertEquals(
            setOf(SkipReason.NO_START, SkipReason.CANCELLED, SkipReason.TASK_OR_JOURNAL),
            result.skipped.map { it.reason }.toSet(),
        )
    }
}
