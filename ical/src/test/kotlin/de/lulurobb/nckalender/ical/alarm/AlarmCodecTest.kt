package de.lulurobb.nckalender.ical.alarm

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.IcsFixtures
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.KeptTrigger
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ER-01, ER-02, ER-10, ES-05, ES-06, 6.9: mapping of VALARM to ReminderSpec, alarm keys, time arithmetic. */
class AlarmCodecTest {

    private val berlin = Cal.berlin

    /** The VEVENT of a calendar text with the given alarm blocks (each alarm given as lines). */
    private fun eventWithAlarms(vararg alarms: List<String>): IcsComponent {
        val lines = ArrayList<String>()
        lines.add("DTSTART:20261215T080000Z")
        lines.add("DTEND:20261215T100000Z")
        for (alarm in alarms) {
            lines.add("BEGIN:VALARM")
            lines.addAll(alarm)
            lines.add("END:VALARM")
        }
        return IcsParser.parse(Cal.calendar(Cal.vevent(*lines.toTypedArray()))).events.single()
    }

    private fun display(trigger: String, vararg extra: String) = listOf("ACTION:DISPLAY", "DESCRIPTION:Reminder", trigger) + extra

    private fun readSpecs(event: IcsComponent, allDay: Boolean = false): List<ReminderSpec> =
        AlarmCodec.read(event, allDay, berlin).map { it.spec }

    private fun triggerOf(spec: ReminderSpec): String =
        AlarmCodec.build(spec)!!.property("TRIGGER")!!.let { it.paramValue("VALUE").orEmpty() + "|" + it.value }

    // ---- ES-05 and ES-06: every value reads and writes ----

    @Test
    fun `ES-05 every default for timed events writes its trigger and reads back as the same spec`() {
        val expected = mapOf(
            DefaultTimedReminder.AT_START to "PT0S",
            DefaultTimedReminder.MINUTES_5 to "-PT5M",
            DefaultTimedReminder.MINUTES_10 to "-PT10M",
            DefaultTimedReminder.MINUTES_15 to "-PT15M",
            DefaultTimedReminder.MINUTES_30 to "-PT30M",
            DefaultTimedReminder.HOUR_1 to "-PT1H",
            DefaultTimedReminder.DAY_1 to "-P1D",
        )
        assertNull(AlarmCodec.defaultFor(DefaultTimedReminder.NONE))
        for ((setting, trigger) in expected) {
            val spec = AlarmCodec.defaultFor(setting)!!
            val alarm = AlarmCodec.build(spec)!!
            assertEquals(trigger, alarm.property("TRIGGER")!!.value, "trigger of $setting")
            val read = AlarmCodec.read(IcsComponent("VEVENT", listOf(alarm)), allDay = false, deviceZone = berlin).single()
            assertEquals(spec, read.spec, "round trip of $setting")
        }
    }

    @Test
    fun `ES-06 every default for all-day events writes its trigger and reads back as the same spec`() {
        val expected = mapOf(
            DefaultAllDayReminder.SAME_DAY_9 to ("PT9H" to ReminderSpec.AllDayAt(0, LocalTime.of(9, 0))),
            DefaultAllDayReminder.DAY_BEFORE_9 to ("-PT15H" to ReminderSpec.AllDayAt(1, LocalTime.of(9, 0))),
            DefaultAllDayReminder.DAY_BEFORE_18 to ("-PT6H" to ReminderSpec.AllDayAt(1, LocalTime.of(18, 0))),
        )
        assertNull(AlarmCodec.defaultFor(DefaultAllDayReminder.NONE))
        for ((setting, pair) in expected) {
            val spec = AlarmCodec.defaultFor(setting)!!
            assertEquals(pair.second, spec)
            val alarm = AlarmCodec.build(spec)!!
            assertEquals(pair.first, alarm.property("TRIGGER")!!.value, "trigger of $setting")
            val read = AlarmCodec.read(IcsComponent("VEVENT", listOf(alarm)), allDay = true, deviceZone = berlin).single()
            assertEquals(spec, read.spec, "round trip of $setting")
        }
    }

    @Test
    fun `ER-10 a new alarm is always a display alarm with the fixed description`() {
        val text = IcsWriter.writeComponent(AlarmCodec.build(ReminderSpec.BeforeStart(15))!!)
        assertEquals("BEGIN:VALARM\r\nACTION:DISPLAY\r\nDESCRIPTION:Reminder\r\nTRIGGER:-PT15M\r\nEND:VALARM\r\n", text)
        assertEquals("|PT0S", triggerOf(ReminderSpec.BeforeStart(0)))
        assertEquals("|-PT90M", triggerOf(ReminderSpec.BeforeStart(90)))
        assertEquals("|-PT2H", triggerOf(ReminderSpec.BeforeStart(120)))
        assertEquals("|-P2D", triggerOf(ReminderSpec.BeforeStart(2880)))
        assertEquals("|-PT63H", triggerOf(ReminderSpec.AllDayAt(3, LocalTime.of(9, 0))))
        assertEquals("DATE-TIME|20261214T170000Z", triggerOf(ReminderSpec.Absolute(Instant.parse("2026-12-14T17:00:00Z"))))
        assertNull(AlarmCodec.build(ReminderSpec.Kept("abc", visible = true)))
        assertFailsWith<IllegalArgumentException> { AlarmCodec.build(ReminderSpec.BeforeStart(-1)) }
        assertFailsWith<IllegalArgumentException> { AlarmCodec.build(ReminderSpec.AllDayAt(-1, LocalTime.NOON)) }
    }

    @Test
    fun `other whole-minute offsets before the start are shown as before-start reminders`() {
        val event = eventWithAlarms(
            display("TRIGGER:-PT45M"), display("TRIGGER:-PT90M"), display("TRIGGER:-PT24H"), display("TRIGGER:-P1W"),
            display("TRIGGER;RELATED=START:-PT15M"), listOf("ACTION:AUDIO", "TRIGGER:-PT10M"),
        )
        assertEquals(
            listOf(45, 90, 1440, 10080, 15, 10).map { ReminderSpec.BeforeStart(it) },
            readSpecs(event),
        )
    }

    // ---- kept alarms ----

    @Test
    fun `fixture alarms - two equal, repeating audio, absolute and email`() {
        val event = IcsParser.parse(IcsFixtures.read("05-alarms.ics")).events.single()
        val infos = AlarmCodec.read(event, allDay = false, deviceZone = berlin)
        assertEquals(5, infos.size)
        assertEquals(ReminderSpec.BeforeStart(15), infos[0].spec)
        assertEquals(ReminderSpec.BeforeStart(15), infos[1].spec)
        assertEquals(ReminderSpec.Kept(infos[2].key, visible = true, KeptTrigger.Relative(600, relatedToEnd = true)), infos[2].spec)
        assertEquals(ReminderSpec.Absolute(Instant.parse("2026-12-14T17:00:00Z")), infos[3].spec)
        assertEquals(ReminderSpec.Kept(infos[4].key, visible = false), infos[4].spec)
        assertTrue(infos[0].firesReminder)
        assertTrue(infos[2].firesReminder)
        assertTrue(!infos[4].firesReminder)
        assertEquals(3, infos[2].repeatCount)
    }

    @Test
    fun `an alarm the form cannot edit but that fires is kept visible`() {
        val event = eventWithAlarms(
            display("TRIGGER;RELATED=END:-PT5M"),
            display("TRIGGER:PT30M"),
            display("TRIGGER:-PT15M", "REPEAT:2", "DURATION:PT5M"),
            display("TRIGGER:-PT30S"),
        )
        val infos = AlarmCodec.read(event, allDay = false, deviceZone = berlin)
        val triggers = listOf(
            KeptTrigger.Relative(-300, relatedToEnd = true), KeptTrigger.Relative(1800, relatedToEnd = false),
            KeptTrigger.Relative(-900, relatedToEnd = false), KeptTrigger.Relative(-30, relatedToEnd = false),
        )
        infos.forEachIndexed { i, info -> assertEquals(ReminderSpec.Kept(info.key, visible = true, triggers[i]), info.spec, info.toString()) }
    }

    @Test
    fun `a kept alarm carries its trigger, days and hours as signed seconds, absolute as an instant`() {
        val infos = AlarmCodec.read(
            eventWithAlarms(
                display("TRIGGER;RELATED=END:-P1DT2H"), display("TRIGGER;RELATED=END:-PT15M"), display("TRIGGER:PT10M"),
                display("TRIGGER;VALUE=DATE-TIME:20261212T080000Z", "REPEAT:1", "DURATION:PT5M"),
            ),
            allDay = false, deviceZone = berlin,
        )
        val kept = infos.map { (it.spec as ReminderSpec.Kept).trigger }
        assertEquals(
            listOf(
                KeptTrigger.Relative(-93_600, relatedToEnd = true), KeptTrigger.Relative(-900, relatedToEnd = true),
                KeptTrigger.Relative(600, relatedToEnd = false), KeptTrigger.Absolute(Instant.parse("2026-12-12T08:00:00Z")),
            ),
            kept,
        )
    }

    @Test
    fun `an alarm that cannot fire or cannot be read is kept silently`() {
        val event = eventWithAlarms(
            listOf("ACTION:EMAIL", "TRIGGER:-PT15M", "SUMMARY:Mail", "ATTENDEE:mailto:user@example.org"),
            listOf("ACTION:PROCEDURE", "TRIGGER:-PT15M"),
            listOf("ACTION:DISPLAY", "TRIGGER:soon"),
            listOf("ACTION:DISPLAY"),
            listOf("TRIGGER:-PT15M"),
            listOf("ACTION:DISPLAY", "TRIGGER;VALUE=DATE-TIME:garbage"),
        )
        val infos = AlarmCodec.read(event, allDay = false, deviceZone = berlin)
        assertEquals(6, infos.size)
        for (info in infos) assertEquals(ReminderSpec.Kept(info.key, visible = false), info.spec, info.toString())
    }

    @Test
    fun `REPEAT without a usable duration is ignored and a huge REPEAT is clamped`() {
        val event = eventWithAlarms(
            display("TRIGGER:-PT15M", "REPEAT:3"),
            display("TRIGGER:-PT15M", "REPEAT:3", "DURATION:PT0S"),
            display("TRIGGER:-PT15M", "REPEAT:1000000", "DURATION:PT1M"),
            display("TRIGGER:-PT15M", "REPEAT:x", "DURATION:PT1M"),
        )
        val infos = AlarmCodec.read(event, allDay = false, deviceZone = berlin)
        assertEquals(listOf(0, 0, AlarmCodec.MAX_REPEAT, 0), infos.map { it.repeatCount })
        assertEquals(ReminderSpec.BeforeStart(15), infos[0].spec)
        assertEquals(ReminderSpec.Kept(infos[2].key, visible = true, KeptTrigger.Relative(-900, relatedToEnd = false)), infos[2].spec)
    }

    @Test
    fun `an all-day event maps offsets from the start of the first day`() {
        val event = eventWithAlarms(
            display("TRIGGER:PT9H"), display("TRIGGER:-P1D"), display("TRIGGER:-PT15M"), display("TRIGGER:-P1DT6H"),
            display("TRIGGER:P1D"), display("TRIGGER:-PT15H30S"), display("TRIGGER;RELATED=END:-PT1H"),
        )
        val specs = readSpecs(event, allDay = true)
        assertEquals(ReminderSpec.AllDayAt(0, LocalTime.of(9, 0)), specs[0])
        assertEquals(ReminderSpec.AllDayAt(1, LocalTime.MIDNIGHT), specs[1])
        assertEquals(ReminderSpec.AllDayAt(1, LocalTime.of(23, 45)), specs[2])
        assertEquals(ReminderSpec.AllDayAt(2, LocalTime.of(18, 0)), specs[3])
        // After the first day, with seconds, or related to the end: not a form value.
        for (i in 4..6) assertTrue(specs[i] is ReminderSpec.Kept && (specs[i] as ReminderSpec.Kept).visible, "alarm $i")
    }

    @Test
    fun `an absolute trigger without Z is read in the device zone`() {
        val event = eventWithAlarms(
            display("TRIGGER;VALUE=DATE-TIME:20261214T170000"),
            display("TRIGGER;VALUE=DATE-TIME;TZID=America/New_York:20261214T170000"),
            display("TRIGGER;VALUE=DATE-TIME:20261214T170000Z"),
        )
        assertEquals(
            listOf("2026-12-14T16:00:00Z", "2026-12-14T22:00:00Z", "2026-12-14T17:00:00Z").map { ReminderSpec.Absolute(Instant.parse(it)) },
            readSpecs(event),
        )
    }

    // ---- alarm key (m7) ----

    @Test
    fun `m7 two equal alarms of one event get different keys, the key of an alarm is stable`() {
        val event = eventWithAlarms(display("TRIGGER:-PT15M"), display("TRIGGER:-PT15M"), display("TRIGGER:-PT30M"))
        val keys = AlarmCodec.read(event, false, berlin).map { it.key }
        assertEquals(3, keys.toSet().size)
        val again = AlarmCodec.read(eventWithAlarms(display("TRIGGER:-PT15M"), display("TRIGGER:-PT15M"), display("TRIGGER:-PT30M")), false, berlin).map { it.key }
        assertEquals(keys, again)
        assertEquals(listOf(0, 1, 2), AlarmCodec.read(event, false, berlin).map { it.position })
    }

    @Test
    fun `m7 the key does not depend on folding, property order or the event time zone arguments`() {
        val a = eventWithAlarms(listOf("ACTION:DISPLAY", "DESCRIPTION:A rather long description that will be folded by another program", "TRIGGER:-PT15M"))
        val b = eventWithAlarms(listOf("TRIGGER:-PT15M", "DESCRIPTION:A rather long description that will be folded by another program", "ACTION:DISPLAY"))
        assertEquals(AlarmCodec.read(a, false, berlin).single().key, AlarmCodec.read(b, false, Cal.newYork).single().key)
        val c = eventWithAlarms(listOf("ACTION:DISPLAY", "DESCRIPTION:A rather long description that will be folded by another program", "TRIGGER:-PT16M"))
        assertNotEquals(AlarmCodec.read(a, false, berlin).single().key, AlarmCodec.read(c, false, berlin).single().key)
    }

    @Test
    fun `m7 repeat keys extend the alarm key`() {
        val info = AlarmCodec.read(eventWithAlarms(display("TRIGGER:-PT15M", "REPEAT:2", "DURATION:PT5M")), false, berlin).single()
        assertEquals(info.key, info.keyForRepeat(0))
        assertEquals(info.key + ".1", info.keyForRepeat(1))
        assertEquals(info.key + ".2", info.keyForRepeat(2))
    }

    @Test
    fun `the key of a kept alarm in the spec is the alarm key`() {
        val info = AlarmCodec.read(eventWithAlarms(display("TRIGGER;RELATED=END:-PT5M")), false, berlin).single()
        assertEquals(ReminderSpec.Kept(info.key, true, KeptTrigger.Relative(-300, relatedToEnd = true)), info.spec)
        assertEquals(16, info.key.length)
    }

    // ---- time arithmetic (m5) ----

    private fun allDay(day: String) = LocalDate.parse(day).let { EventTime.AllDay(it, it) }

    private fun fire(spec: ReminderSpec, time: EventTime): Instant {
        val alarm = AlarmCodec.read(IcsComponent("VEVENT", listOf(AlarmCodec.build(spec)!!)), time is EventTime.AllDay, berlin).single()
        return AlarmCodec.triggerInstant(alarm, time, berlin)!!
    }

    @Test
    fun `m5 the day before at 18 o'clock is right on the day of the change to summer time`() {
        // Sunday 2026-03-29, clocks go forward at 02:00. The day before 18:00 CET is 17:00Z.
        assertEquals(Instant.parse("2026-03-28T17:00:00Z"), fire(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)), allDay("2026-03-29")))
        // Same day 09:00 after the change is 09:00 CEST = 07:00Z; counting 9 hours from midnight CET would give 08:00Z.
        assertEquals(Instant.parse("2026-03-29T07:00:00Z"), fire(ReminderSpec.AllDayAt(0, LocalTime.of(9, 0)), allDay("2026-03-29")))
        // The day after: the day before is the change day, 18:00 is already CEST.
        assertEquals(Instant.parse("2026-03-29T16:00:00Z"), fire(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)), allDay("2026-03-30")))
    }

    @Test
    fun `m5 the day before at 18 o'clock is right on the day of the change to winter time`() {
        // Sunday 2026-10-25, clocks go back at 03:00. Same day 09:00 CET is 08:00Z (not 07:00Z).
        assertEquals(Instant.parse("2026-10-25T08:00:00Z"), fire(ReminderSpec.AllDayAt(0, LocalTime.of(9, 0)), allDay("2026-10-25")))
        assertEquals(Instant.parse("2026-10-24T16:00:00Z"), fire(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)), allDay("2026-10-25")))
        assertEquals(Instant.parse("2026-10-25T17:00:00Z"), fire(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)), allDay("2026-10-26")))
    }

    @Test
    fun `m5 a trigger of a timed event counts days in the event zone and time exactly`() {
        // Berlin 2026-03-29 14:00 CEST = 12:00Z. -P1D is a calendar day (14:00 CET the day before = 13:00Z), -PT24H is exact.
        val time = EventTime.Timed(Instant.parse("2026-03-29T12:00:00Z"), Instant.parse("2026-03-29T13:00:00Z"), "Europe/Berlin")
        fun at(trigger: String): Instant {
            val event = eventWithAlarms(display("TRIGGER:$trigger"))
            return AlarmCodec.triggerInstant(AlarmCodec.read(event, false, Cal.newYork).single(), time, Cal.newYork)!!
        }
        assertEquals(Instant.parse("2026-03-28T13:00:00Z"), at("-P1D"))
        assertEquals(Instant.parse("2026-03-28T12:00:00Z"), at("-PT24H"))
        assertEquals(Instant.parse("2026-03-29T11:45:00Z"), at("-PT15M"))
        assertEquals(Instant.parse("2026-03-29T12:00:00Z"), at("PT0S"))
    }

    @Test
    fun `a trigger related to the end starts from the end, also for all-day events`() {
        val timed = EventTime.Timed(Instant.parse("2026-12-15T08:00:00Z"), Instant.parse("2026-12-15T10:00:00Z"), "UTC")
        val event = eventWithAlarms(display("TRIGGER;RELATED=END:-PT10M"))
        val alarm = AlarmCodec.read(event, false, berlin).single()
        assertEquals(Instant.parse("2026-12-15T09:50:00Z"), AlarmCodec.triggerInstant(alarm, timed, berlin))
        // All-day 24th to 27th inclusive: the end is 0:00 of the 28th (Berlin).
        val days = EventTime.AllDay(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 27))
        assertEquals(Instant.parse("2026-12-27T22:50:00Z"), AlarmCodec.triggerInstant(alarm, days, berlin))
    }

    @Test
    fun `repeated firings add the repeat interval, an absolute trigger ignores the time`() {
        val time = EventTime.Timed(Instant.parse("2026-12-15T08:00:00Z"), Instant.parse("2026-12-15T10:00:00Z"), "UTC")
        val repeating = AlarmCodec.read(eventWithAlarms(display("TRIGGER;RELATED=END:PT10M", "REPEAT:3", "DURATION:PT5M")), false, berlin).single()
        val times = (0..3).map { AlarmCodec.triggerInstant(repeating, time, berlin, it) }
        assertEquals(listOf("10:10", "10:15", "10:20", "10:25").map { Instant.parse("2026-12-15T${it}:00Z") }, times)
        assertNull(AlarmCodec.triggerInstant(repeating, time, berlin, 4))
        val absolute = AlarmCodec.read(eventWithAlarms(display("TRIGGER;VALUE=DATE-TIME:20261214T170000Z")), false, berlin).single()
        assertEquals(Instant.parse("2026-12-14T17:00:00Z"), AlarmCodec.triggerInstant(absolute, time, berlin))
    }

    @Test
    fun `an alarm without a trigger gives no time and a huge offset does not fail`() {
        val time = EventTime.Timed(Instant.parse("2026-12-15T08:00:00Z"), Instant.parse("2026-12-15T10:00:00Z"), "UTC")
        val none = AlarmCodec.read(eventWithAlarms(listOf("ACTION:DISPLAY")), false, berlin).single()
        assertNull(AlarmCodec.triggerInstant(none, time, berlin))
        val huge = AlarmCodec.read(eventWithAlarms(display("TRIGGER:-P1000000000D")), false, berlin).single()
        assertEquals(ReminderSpec.Kept(huge.key, visible = true, KeptTrigger.Relative(-86_400_000_000_000L, relatedToEnd = false)), huge.spec)
        // About 2.7 million years back is still inside the range of java.time: a far instant, no exception.
        assertTrue(AlarmCodec.triggerInstant(huge, time, berlin)!!.isBefore(time.start))
    }
}
