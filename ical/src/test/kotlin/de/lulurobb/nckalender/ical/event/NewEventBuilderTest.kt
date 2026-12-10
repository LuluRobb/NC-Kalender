package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.MonthlyMode
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import de.lulurobb.nckalender.model.event.ReminderSpec
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** TE-01 to TE-03, TE-07, TE-12, WH-01 to WH-04, ER-01, ER-02, ER-10, 6.10: new events. */
class NewEventBuilderTest {

    private val berlin = Cal.berlin
    private val uid = "11111111-2222-4333-8444-555555555555"
    private val builder = NewEventBuilder("0.1.0") { uid }
    private val now = Instant.parse("2026-12-09T10:15:30.789Z")
    private val reader = EventReader(Cal.resolver)

    private fun timed(start: String = "2026-12-09T13:00:00Z", end: String = "2026-12-09T14:00:00Z", zoneId: String? = null) =
        EventTime.Timed(Instant.parse(start), Instant.parse(end), zoneId)

    private fun fields(
        time: EventTime = timed(),
        title: String = "Team meeting",
        location: String? = null,
        description: String? = null,
        reminders: List<ReminderSpec> = emptyList(),
        recurrence: RecurrenceChoice = RecurrenceChoice.None,
    ) = EventFields(title, time, CalendarId(1), description, location, reminders, recurrence)

    private fun lines(text: String): List<String> = text.removeSuffix("\r\n").split("\r\n")

    @Test
    fun `6_10 a timed event is written in the device zone with the fixed header`() {
        val event = builder.build(
            fields(
                location = "Room 4, Building A",
                description = "Line 1\nLine 2; done",
                reminders = listOf(ReminderSpec.BeforeStart(15)),
                recurrence = RecurrenceChoice.Set(RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.WEDNESDAY), end = RecurrenceEnd.Count(5))),
            ),
            now, berlin,
        )
        val expectedHead = listOf(
            "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//NC Kalender//NC Kalender 0.1.0//DE", "CALSCALE:GREGORIAN",
            "BEGIN:VTIMEZONE", "TZID:Europe/Berlin",
        )
        val expectedEvent = listOf(
            "BEGIN:VEVENT", "UID:$uid", "DTSTAMP:20261209T101530Z", "CREATED:20261209T101530Z", "LAST-MODIFIED:20261209T101530Z",
            "SEQUENCE:0", "SUMMARY:Team meeting",
            "DTSTART;TZID=Europe/Berlin:20261209T140000", "DTEND;TZID=Europe/Berlin:20261209T150000",
            "LOCATION:Room 4\\, Building A", "DESCRIPTION:Line 1\\nLine 2\\; done",
            "RRULE:FREQ=WEEKLY;BYDAY=WE;COUNT=5",
            "BEGIN:VALARM", "ACTION:DISPLAY", "DESCRIPTION:Reminder", "TRIGGER:-PT15M", "END:VALARM",
            "END:VEVENT", "END:VCALENDAR",
        )
        val written = lines(event.text)
        assertEquals(expectedHead, written.take(expectedHead.size))
        assertEquals(expectedEvent, written.takeLast(expectedEvent.size))
        assertTrue("END:VTIMEZONE" in written && written.indexOf("END:VTIMEZONE") < written.indexOf("BEGIN:VEVENT"), "the VTIMEZONE comes first")
        assertEquals(uid, event.uid)
        assertEquals("$uid.ics", event.fileName)
        assertTrue(event.text.endsWith("\r\n"))
        assertFalse(event.text.replace("\r\n", "").contains('\n'), "only CRLF line ends")
    }

    @Test
    fun `the timed event brings a VTIMEZONE that matches the platform zone`() {
        val event = builder.build(fields(), now, berlin)
        val vtimezone = event.document.root.component("VTIMEZONE")!!
        assertEquals("Europe/Berlin", vtimezone.property("TZID")!!.value)
        assertEquals(setOf("DAYLIGHT", "STANDARD"), vtimezone.components().map { it.name }.toSet())
        val noDst = builder.build(fields(), now, ZoneId.of("Asia/Kolkata")).document.root.component("VTIMEZONE")!!
        assertEquals(listOf("STANDARD"), noDst.components().map { it.name })
        assertEquals("+0530", noDst.component("STANDARD")!!.property("TZOFFSETTO")!!.value)
    }

    @Test
    fun `TE-01 an all-day event has a date start and an exclusive end and no VTIMEZONE`() {
        val event = builder.build(
            fields(
                time = EventTime.AllDay(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 27)),
                reminders = listOf(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0))),
            ),
            now, berlin,
        )
        val written = lines(event.text)
        assertTrue("DTSTART;VALUE=DATE:20261224" in written)
        assertTrue("DTEND;VALUE=DATE:20261228" in written)
        assertTrue("TRIGGER:-PT6H" in written)
        assertNull(event.document.root.component("VTIMEZONE"))
        assertFalse(written.any { it.startsWith("TZID") || it.contains("TZID=") })
    }

    @Test
    fun `a one-day all-day event ends on the next day`() {
        val written = lines(builder.build(fields(time = EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 9))), now, berlin).text)
        assertTrue("DTSTART;VALUE=DATE:20261209" in written)
        assertTrue("DTEND;VALUE=DATE:20261210" in written)
    }

    @Test
    fun `TE-12 times are converted to the device zone also on the day of the change to summer time`() {
        val written = lines(builder.build(fields(timed("2026-03-29T12:00:00Z", "2026-03-29T13:30:00Z")), now, berlin).text)
        assertTrue("DTSTART;TZID=Europe/Berlin:20260329T140000" in written)
        assertTrue("DTEND;TZID=Europe/Berlin:20260329T153000" in written)
        val newYork = lines(builder.build(fields(timed("2026-12-09T13:00:00Z", "2026-12-09T14:00:00Z", zoneId = "Europe/Berlin")), now, Cal.newYork).text)
        assertTrue("DTSTART;TZID=America/New_York:20261209T080000" in newYork, "the zone of the form value is not used")
    }

    @Test
    fun `a UTC device zone writes UTC times without a VTIMEZONE`() {
        for (zone in listOf(ZoneId.of("UTC"), ZoneId.of("Z"), ZoneId.of("Etc/GMT"), ZoneId.of("+02:00"))) {
            val event = builder.build(fields(), now, zone)
            val written = lines(event.text)
            assertTrue("DTSTART:20261209T130000Z" in written, zone.id)
            assertTrue("DTEND:20261209T140000Z" in written, zone.id)
            assertNull(event.document.root.component("VTIMEZONE"), zone.id)
        }
    }

    @Test
    fun `optional fields are only written if set`() {
        // The VTIMEZONE has RRULE lines of its own, so look at the VEVENT only.
        val bare = builder.build(fields(title = "", location = "", description = null), now, berlin).document.events.single()
        for (name in listOf("SUMMARY", "LOCATION", "DESCRIPTION", "RRULE")) assertNull(bare.property(name), name)
        assertTrue(bare.components("VALARM").isEmpty())
        val unchanged = builder.build(fields(recurrence = RecurrenceChoice.Unchanged), now, berlin).document.events.single()
        assertNull(unchanged.property("RRULE"))
    }

    @Test
    fun `ER-10 every reminder kind is written as a display alarm, a kept one is not written`() {
        val event = builder.build(
            fields(
                reminders = listOf(
                    ReminderSpec.BeforeStart(0), ReminderSpec.BeforeStart(60), ReminderSpec.BeforeStart(1440),
                    ReminderSpec.Absolute(Instant.parse("2026-12-08T17:00:00Z")), ReminderSpec.Kept("abc", visible = true),
                    ReminderSpec.BeforeStart(15), ReminderSpec.BeforeStart(15),
                ),
            ),
            now, berlin,
        )
        val alarms = event.document.events.single().components("VALARM")
        assertEquals(6, alarms.size)
        assertTrue(alarms.all { it.property("ACTION")!!.value == "DISPLAY" })
        assertEquals(
            listOf("PT0S", "-PT1H", "-P1D", "20261208T170000Z", "-PT15M", "-PT15M"),
            alarms.map { it.property("TRIGGER")!!.value },
        )
        assertEquals("DATE-TIME", alarms[3].property("TRIGGER")!!.paramValue("VALUE"))
    }

    @Test
    fun `the text parses and writes back unchanged and reads back as the fields`() {
        val spec = RecurrenceSpec(Frequency.MONTHLY, 2, monthlyMode = MonthlyMode.ByNthWeekday(-1, DayOfWeek.FRIDAY), end = RecurrenceEnd.Until(LocalDate.of(2027, 12, 31)))
        val event = builder.build(
            fields(
                title = "Planning, \"Q1\"; with notes",
                location = "Straße der Gemütlichkeit 7, Beispielstadt",
                description = "A long description that has to be folded because it is much longer than seventy-five octets, with Äpfel and Süßes.\nSecond line",
                reminders = listOf(ReminderSpec.BeforeStart(30), ReminderSpec.BeforeStart(1440)),
                recurrence = RecurrenceChoice.Set(spec),
            ),
            now, berlin,
        )
        assertEquals(event.text, IcsWriter.write(IcsParser.parse(event.text)))
        assertTrue(lines(event.text).all { it.toByteArray(Charsets.UTF_8).size <= 75 }, "folded to 75 octets")

        val parsed = reader.parse(IcsParser.parse(event.text), berlin)!!
        assertEquals(uid, parsed.uid)
        val content = reader.readOccurrence(parsed, "20261209T140000", berlin, emptyList())!!
        assertEquals("Planning, \"Q1\"; with notes", content.title)
        assertEquals("Straße der Gemütlichkeit 7, Beispielstadt", content.location)
        assertTrue(content.description!!.endsWith("Äpfel and Süßes.\nSecond line"))
        assertEquals(timed(zoneId = "Europe/Berlin"), content.time)
        assertEquals(listOf(ReminderSpec.BeforeStart(30), ReminderSpec.BeforeStart(1440)), content.reminders)
        assertEquals(RecurrenceInfo.Representable(spec), content.recurrence)
        assertFalse(content.isInvitation)
    }

    @Test
    fun `an all-day event reads back as the same fields`() {
        val time = EventTime.AllDay(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 26))
        val event = builder.build(fields(time = time, reminders = listOf(ReminderSpec.AllDayAt(0, LocalTime.of(9, 0)))), now, berlin)
        val parsed = reader.parse(IcsParser.parse(event.text), berlin)!!
        val content = reader.readOccurrence(parsed, "", berlin, emptyList())!!
        assertEquals(time, content.time)
        assertEquals(listOf(ReminderSpec.AllDayAt(0, LocalTime.of(9, 0))), content.reminders)
    }

    @Test
    fun `time stamps are in UTC with whole seconds and the same for the three properties`() {
        val written = lines(builder.build(fields(), Instant.parse("2027-01-31T23:59:59.999Z"), berlin).text)
        for (name in listOf("DTSTAMP", "CREATED", "LAST-MODIFIED")) assertTrue("$name:20270131T235959Z" in written, name)
        val event = builder.build(fields(time = EventTime.Timed(Instant.parse("2026-12-09T13:00:00.900Z"), Instant.parse("2026-12-09T13:00:00.900Z"), null)), now, berlin)
        assertTrue("DTSTART;TZID=Europe/Berlin:20261209T140000" in lines(event.text))
        assertTrue("DTEND;TZID=Europe/Berlin:20261209T140000" in lines(event.text), "an event without length is allowed")
    }

    @Test
    fun `a random UUID is used by default and differs per event`() {
        val plain = NewEventBuilder()
        val a = plain.build(fields(), now, berlin)
        val b = plain.build(fields(), now, berlin)
        assertNotEquals(a.uid, b.uid)
        assertTrue(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}").matches(a.uid))
        assertNotNull(a.document.events.single().property("UID"))
        assertEquals("-//NC Kalender//NC Kalender 0.1.0//DE", plain.prodId())
        assertEquals("-//NC Kalender//NC Kalender 2.3.4//DE", NewEventBuilder("2.3.4").prodId())
    }

    @Test
    fun `an end before the start is refused`() {
        assertFailsWith<IllegalArgumentException> { builder.build(fields(timed("2026-12-09T14:00:00Z", "2026-12-09T13:00:00Z")), now, berlin) }
        assertFailsWith<IllegalArgumentException> {
            builder.build(fields(EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 8))), now, berlin)
        }
    }
}
