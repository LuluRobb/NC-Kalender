package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.core.TestEnv
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.occurrence.BERLIN
import de.lulurobb.nckalender.core.occurrence.NEW_YORK
import de.lulurobb.nckalender.core.occurrence.OccurrenceMaterializer
import de.lulurobb.nckalender.core.occurrence.calendarText
import de.lulurobb.nckalender.core.occurrence.eventText
import de.lulurobb.nckalender.core.occurrence.vevent
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.ical.alarm.AlarmCodec
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.WindowsZoneMapper
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Reminder rows from VALARMs (ER-01, ER-02, ER-05, ER-06, ER-10 to ER-12, docs/architektur.md 6.9, 8.2). Time and zone only through the clock. */
class ReminderPlannerTest {

    private val t0 = "2026-01-15T10:00:00Z"

    // ---- trigger kinds ----

    @Test
    fun `ER-01 a relative alarm gives one row with trigger, occurrence times and planned_at now`() = withRem { env ->
        val id = env.sync(timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M")))
        val row = env.rows(id).single()
        assertEquals("", row.recurrence_key)
        assertEquals(ms("2026-01-16T08:45:00Z"), row.trigger_utc)
        assertEquals(ms("2026-01-16T09:00:00Z"), row.occurrence_start_utc)
        assertEquals(ms("2026-01-16T10:00:00Z"), row.occurrence_end_utc)
        assertEquals(ms("2026-01-01T00:00:00Z"), row.planned_at, "from the server: the DTSTAMP of the event, the moment it was made elsewhere")
        val created = env.occ.local(timed("b", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M")))
        assertEquals(ms(t0), env.rows(created).single().planned_at, "created here: now")
    }

    @Test
    fun `ES-05 every default of a timed event gives the trigger the form promises`() = withRem { env ->
        val expected = mapOf(
            DefaultTimedReminder.AT_START to "2026-01-20T12:00:00Z",
            DefaultTimedReminder.MINUTES_5 to "2026-01-20T11:55:00Z",
            DefaultTimedReminder.MINUTES_10 to "2026-01-20T11:50:00Z",
            DefaultTimedReminder.MINUTES_15 to "2026-01-20T11:45:00Z",
            DefaultTimedReminder.MINUTES_30 to "2026-01-20T11:30:00Z",
            DefaultTimedReminder.HOUR_1 to "2026-01-20T11:00:00Z",
            DefaultTimedReminder.DAY_1 to "2026-01-19T12:00:00Z",
        )
        for ((setting, trigger) in expected) {
            val value = AlarmCodec.build(AlarmCodec.defaultFor(setting)!!)!!.property("TRIGGER")!!.value
            val id = env.sync(timed("t-$setting", "20260120T120000Z", "20260120T130000Z", alarm("TRIGGER:$value")))
            assertEquals(listOf(trigger), env.triggers(id), setting.name)
        }
        assertEquals(null, AlarmCodec.defaultFor(DefaultTimedReminder.NONE))
    }

    @Test
    fun `ER-01 an absolute alarm fires at its fixed time`() = withRem { env ->
        val id = env.sync(timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER;VALUE=DATE-TIME:20260116T080000Z")))
        assertEquals(listOf("2026-01-16T08:00:00Z"), env.triggers(id))
    }

    @Test
    fun `ER-01 alarms related to the END count from the end of the occurrence`() = withRem { env ->
        val id = env.sync(
            timed(
                "a", "20260116T090000Z", "20260116T100000Z",
                alarm("TRIGGER;RELATED=END:-PT10M"), alarm("TRIGGER;RELATED=END:PT0S"), alarm("TRIGGER;RELATED=END:PT30M"),
            ),
        )
        assertEquals(listOf("2026-01-16T09:50:00Z", "2026-01-16T10:00:00Z", "2026-01-16T10:30:00Z"), env.triggers(id))
    }

    @Test
    fun `ER-01 REPEAT and DURATION give one row per firing with the repeat keys`() = withRem { env ->
        val id = env.sync(timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT30M", "REPEAT:2", "DURATION:PT10M")))
        val rows = env.rows(id)
        assertEquals(listOf("2026-01-16T08:30:00Z", "2026-01-16T08:40:00Z", "2026-01-16T08:50:00Z"), env.triggers(id))
        val first = rows[0].alarm_key
        assertEquals(listOf(first, "$first.1", "$first.2"), rows.map { it.alarm_key })
    }

    @Test
    fun `two identical alarms of one event get two rows`() = withRem { env ->
        val id = env.sync(timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M"), alarm("TRIGGER:-PT15M")))
        assertEquals(2, env.rows(id).size)
    }

    // ---- all-day ----

    @Test
    fun `ES-06 every default of an all-day event counts from 0 00 of the first day in the device zone`() = withRem(BERLIN) { env ->
        val expected = mapOf(
            DefaultAllDayReminder.SAME_DAY_9 to "2026-01-20T08:00:00Z",
            DefaultAllDayReminder.DAY_BEFORE_9 to "2026-01-19T08:00:00Z",
            DefaultAllDayReminder.DAY_BEFORE_18 to "2026-01-19T17:00:00Z",
        )
        for ((setting, trigger) in expected) {
            val value = AlarmCodec.build(AlarmCodec.defaultFor(setting)!!)!!.property("TRIGGER")!!.value
            val ics = eventText("d-$setting", "DTSTART;VALUE=DATE:20260120", "DTEND;VALUE=DATE:20260121", "SUMMARY:Holiday", alarm("TRIGGER:$value"))
            val id = env.sync(ics)
            val row = env.rows(id).single()
            assertEquals(trigger, java.time.Instant.ofEpochMilli(row.trigger_utc).toString(), setting.name)
            assertEquals(ms("2026-01-19T23:00:00Z"), row.occurrence_start_utc)
            assertEquals(ms("2026-01-20T23:00:00Z"), row.occurrence_end_utc)
        }
        assertEquals(null, AlarmCodec.defaultFor(DefaultAllDayReminder.NONE))
        val none = env.sync(eventText("none", "DTSTART;VALUE=DATE:20260120", "DTEND;VALUE=DATE:20260121", "SUMMARY:Holiday"))
        assertTrue(env.rows(none).isEmpty())
    }

    @Test
    fun `a multi day all-day event has its occurrence end after the last day`() = withRem(BERLIN) { env ->
        val id = env.sync(eventText("m", "DTSTART;VALUE=DATE:20260120", "DTEND;VALUE=DATE:20260123", "SUMMARY:Trip", alarm("TRIGGER:PT0S")))
        val row = env.rows(id).single()
        assertEquals(ms("2026-01-19T23:00:00Z"), row.trigger_utc)
        assertEquals(ms("2026-01-22T23:00:00Z"), row.occurrence_end_utc)
    }

    // ---- series, overrides ----

    private fun weekly(vararg lines: String) =
        calendarText(
            vevent(
                "series", "DTSTART:20260120T090000Z", "DTEND:20260120T100000Z", "RRULE:FREQ=WEEKLY", "SUMMARY:Standup",
                *lines,
            ),
        )

    @Test
    fun `WH-01 a series has a row per occurrence in the window, none for occurrences that ended before yesterday`() = withRem { env ->
        env.at("2026-02-10T10:00:00Z")
        val id = env.sync(weekly(alarm("TRIGGER:-PT15M")))
        val occurrenceStarts = env.occ.rows(id).map { it.start_utc }
        val rows = env.rows(id)
        val horizon = ms("2026-02-09T10:00:00Z")
        val expected = occurrenceStarts.filter { it + 3_600_000 > horizon }
        assertTrue(expected.size > 100, "about two years of weekly occurrences")
        assertEquals(expected.map { it - 15 * 60_000 }, rows.map { it.trigger_utc })
        assertEquals(expected.map { it + 3_600_000 }, rows.map { it.occurrence_end_utc })
        assertTrue(rows.all { it.recurrence_key.isNotEmpty() })
    }

    @Test
    fun `WH-01 an absolute alarm of a series is planned once, not once per occurrence`() = withRem { env ->
        val id = env.sync(weekly(alarm("TRIGGER;VALUE=DATE-TIME:20260122T080000Z")))
        val rows = env.rows(id)
        assertEquals(1, rows.size)
        assertEquals(ms("2026-01-22T08:00:00Z"), rows.single().trigger_utc)
    }

    @Test
    fun `WH-05 an override uses its own alarms and moves with its own times`() = withRem { env ->
        val master = vevent(
            "s", "DTSTART:20260120T090000Z", "DTEND:20260120T100000Z", "RRULE:FREQ=WEEKLY;COUNT=3", "SUMMARY:Standup",
            alarm("TRIGGER:-PT15M"),
        )
        val moved = vevent(
            "s", "RECURRENCE-ID:20260127T090000Z", "DTSTART:20260127T120000Z", "DTEND:20260127T130000Z", "SUMMARY:Moved",
            alarm("TRIGGER:-PT5M"),
        )
        val bare = vevent("s", "RECURRENCE-ID:20260203T090000Z", "DTSTART:20260203T090000Z", "DTEND:20260203T100000Z", "SUMMARY:Without alarm")
        val id = env.sync(calendarText(master, moved, bare))
        val rows = env.rows(id)
        assertEquals(listOf("2026-01-20T08:45:00Z", "2026-01-27T11:55:00Z"), env.triggers(id))
        assertEquals(ms("2026-01-27T12:00:00Z"), rows[1].occurrence_start_utc)
        assertTrue(rows.none { it.recurrence_key.startsWith("20260203") }, "an override without VALARM has no reminder, the master alarm is not inherited")
    }

    @Test
    fun `WH-05 occurrences shifted by a THISANDFUTURE override take the alarms of that override`() = withRem { env ->
        val master = vevent(
            "s", "DTSTART:20260120T090000Z", "DTEND:20260120T100000Z", "RRULE:FREQ=WEEKLY;COUNT=4", "SUMMARY:Standup",
            alarm("TRIGGER:-PT15M"),
        )
        val range = vevent(
            "s", "RECURRENCE-ID;RANGE=THISANDFUTURE:20260203T090000Z", "DTSTART:20260203T100000Z", "DTEND:20260203T110000Z",
            "SUMMARY:Later", alarm("TRIGGER:-PT5M"),
        )
        val id = env.sync(calendarText(master, range))
        assertEquals(
            listOf("2026-01-20T08:45:00Z", "2026-01-27T08:45:00Z", "2026-02-03T09:55:00Z", "2026-02-10T09:55:00Z"),
            env.triggers(id),
        )
    }

    @Test
    fun `an excluded occurrence and a cancelled override give no row`() = withRem { env ->
        val master = vevent(
            "s", "DTSTART:20260120T090000Z", "DTEND:20260120T100000Z", "RRULE:FREQ=WEEKLY;COUNT=4", "EXDATE:20260127T090000Z", "SUMMARY:Standup",
            alarm("TRIGGER:-PT15M"),
        )
        val cancelled = vevent("s", "RECURRENCE-ID:20260203T090000Z", "DTSTART:20260203T090000Z", "DTEND:20260203T100000Z", "STATUS:CANCELLED", alarm("TRIGGER:-PT15M"))
        val id = env.sync(calendarText(master, cancelled))
        assertEquals(listOf("2026-01-20T08:45:00Z", "2026-02-10T08:45:00Z"), env.triggers(id))
    }

    // ---- what does not fire ----

    @Test
    fun `ER-10 only DISPLAY and AUDIO alarms with a trigger fire`() = withRem { env ->
        val id = env.sync(
            timed(
                "a", "20260116T090000Z", "20260116T100000Z",
                alarm("TRIGGER:-PT15M"),
                rawAlarm("ACTION:AUDIO", "TRIGGER:-PT20M"),
                rawAlarm("ACTION:EMAIL", "SUMMARY:Mail", "DESCRIPTION:x", "TRIGGER:-PT25M"),
                rawAlarm("ACTION:NONE", "TRIGGER:-PT30M"),
                rawAlarm("ACTION:DISPLAY", "DESCRIPTION:no trigger"),
                rawAlarm("ACTION:DISPLAY", "DESCRIPTION:garbage", "TRIGGER:soon"),
            ),
        )
        assertEquals(listOf("2026-01-16T08:40:00Z", "2026-01-16T08:45:00Z"), env.triggers(id))
    }

    @Test
    fun `RFC 9074 an alarm dismissed on another device is not planned again`() = withRem { env ->
        val acknowledged = alarm("TRIGGER:-PT15M", "ACKNOWLEDGED:20260116T084500Z")
        val partly = alarm("TRIGGER:-PT30M", "REPEAT:2", "DURATION:PT10M", "ACKNOWLEDGED:20260116T084000Z")
        val id = env.sync(timed("a", "20260116T090000Z", "20260116T100000Z", acknowledged, partly))
        assertEquals(listOf("2026-01-16T08:50:00Z"), env.triggers(id))
    }

    @Test
    fun `an acknowledgement time before the trigger does not hide the alarm`() = withRem { env ->
        val id = env.sync(timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M", "ACKNOWLEDGED:20260116T084400Z")))
        assertEquals(listOf("2026-01-16T08:45:00Z"), env.triggers(id))
    }

    @Test
    fun `6-4 a cancelled event gives no reminder`() = withRem { env ->
        val id = env.sync(eventText("c", "DTSTART:20260116T090000Z", "DTEND:20260116T100000Z", "STATUS:CANCELLED", alarm("TRIGGER:-PT15M")))
        assertTrue(env.rows(id).isEmpty())
    }

    @Test
    fun `an occurrence that ended more than a day ago gets no row, one that is still running does`() = withRem { env ->
        val old = env.sync(timed("old", "20260113T090000Z", "20260113T100000Z", alarm("TRIGGER:-PT15M")))
        val running = env.sync(timed("run", "20260114T090000Z", "20260115T120000Z", alarm("TRIGGER:-PT15M")))
        assertTrue(env.rows(old).isEmpty())
        assertEquals(1, env.rows(running).size)
    }

    @Test
    fun `an object that is not an event or cannot be read has no rows and never throws`() = withRem { env ->
        val todo = env.occ.server(
            calendarText("BEGIN:VTODO\r\nUID:t\r\nDUE:20260116T090000Z\r\n" + alarm("TRIGGER:-PT15M") + "\r\nEND:VTODO"),
            component = ComponentType.VTODO,
        )
        val garbage = env.occ.server("this is no calendar")
        val noStart = env.occ.server(eventText("n", "SUMMARY:No start", alarm("TRIGGER:-PT15M")))
        assertEquals(3, env.planner.rebuild(listOf(todo, garbage, noStart)))
        for (id in listOf(todo, garbage, noStart)) assertTrue(env.rows(id).isEmpty())
    }

    // ---- hidden calendars ----

    @Test
    fun `ER-06 rows exist for a hidden calendar, the queries filter them`() = withRem { env ->
        val hidden = env.occ.addCalendar("hidden")
        env.occ.db.calendarQueries.updateCalendarHidden(true, hidden.value)
        val id = env.sync(timed("h", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M")), hidden)
        assertEquals(1, env.rows(id).size)
        assertEquals(null, env.occ.db.reminderQueries.nextTrigger(ms(t0)).executeAsOneOrNull())
        assertTrue(env.occ.db.reminderQueries.selectDue(ms("2026-01-17T00:00:00Z"), ms("2026-01-16T08:50:00Z"), 0L).executeAsList().isEmpty())
    }

    // ---- replacing rows ----

    @Test
    fun `8-2 rebuilding keeps planned_at of an unchanged trigger and resets it when the trigger moves`() = withRem { env ->
        val id = env.sync(timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M"), alarm("TRIGGER:-PT30M")))
        env.at("2026-01-15T12:00:00Z")
        env.edit(id, timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M"), alarm("TRIGGER:-PT30M"), summary = "Renamed"))
        val stamp = ms("2026-01-01T00:00:00Z")
        assertEquals(listOf(stamp, stamp), env.rows(id).map { it.planned_at })

        env.at("2026-01-15T13:00:00Z")
        env.edit(id, timed("a", "20260116T093000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M"), alarm("TRIGGER:-PT30M")))
        assertEquals(listOf("2026-01-16T09:00:00Z", "2026-01-16T09:15:00Z"), env.triggers(id))
        assertEquals(listOf(ms("2026-01-15T13:00:00Z"), ms("2026-01-15T13:00:00Z")), env.rows(id).map { it.planned_at })
    }

    @Test
    fun `8-2 a removed alarm loses its row, a removed object loses all`() = withRem { env ->
        val id = env.sync(timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M"), alarm("TRIGGER:-PT30M")))
        env.edit(id, timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT30M")))
        assertEquals(listOf("2026-01-16T08:30:00Z"), env.triggers(id))
        env.occ.store.removeObject(id)
        assertEquals(0L, env.occ.env.count("reminder"))
    }

    @Test
    fun `a tombstone keeps its rows for an undo, and the object write listener plans inside the write`() {
        lateinit var materializer: OccurrenceMaterializer
        lateinit var planner: ReminderPlanner
        TestEnv(listener = chainListeners({ id, ics -> materializer.objectWritten(id, ics) }, { id, ics -> planner.objectWritten(id, ics) })).use { env ->
            val resolver = TimeZoneResolver(WindowsZoneMapper.NONE)
            val reader = EventReader(resolver)
            materializer = OccurrenceMaterializer(env.db, env.clock, reader, resolver) { env.store.objectContent(it) }
            planner = ReminderPlanner(env.db, env.clock, reader, resolver) { env.store.objectContent(it) }
            val calendar = CalendarId(env.db.addCalendar())
            val ics = timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M"))
            val id = env.store.insertServerObject(calendar, "/cal/a.ics", "uid-a", ComponentType.VEVENT, "\"e\"", ics, ObjectDerived(), env.clock.now())
            assertEquals(1, env.db.reminderQueries.selectRemindersOfObject(id.value).executeAsList().size, "planned by the listener")

            env.store.deleteLocally(id, env.clock.now())
            planner.rebuild(listOf(id))
            assertEquals(1, env.db.reminderQueries.selectRemindersOfObject(id.value).executeAsList().size, "the tombstone keeps its row")
            assertEquals(null, env.db.reminderQueries.nextTrigger(env.clock.now().toEpochMilli()).executeAsOneOrNull(), "but the query hides it")
        }
    }

    // ---- DST and zones ----

    @Test
    fun `m5 DST days of an offset are calendar days, hours are exact time`() = withRem(BERLIN) { env ->
        env.at("2026-03-20T10:00:00Z")
        val timedEvent = eventText(
            "dst", "DTSTART;TZID=Europe/Berlin:20260329T100000", "DTEND;TZID=Europe/Berlin:20260329T110000", "SUMMARY:Sunday",
            alarm("TRIGGER:-P1D"), alarm("TRIGGER:-PT24H"),
        )
        val id = env.sync(timedEvent)
        // The event starts at 08:00Z (CEST). One calendar day before is Saturday 10:00 CET = 09:00Z, 24 exact hours before is 08:00Z.
        assertEquals(listOf("2026-03-28T08:00:00Z", "2026-03-28T09:00:00Z"), env.triggers(id))
    }

    @Test
    fun `m5 an all-day reminder at 9 00 on the day the clocks change is 9 00 local time`() = withRem(BERLIN) { env ->
        env.at("2026-03-20T10:00:00Z")
        val sameDay = env.sync(eventText("d1", "DTSTART;VALUE=DATE:20260329", "DTEND;VALUE=DATE:20260330", "SUMMARY:Switch", alarm("TRIGGER:PT9H")))
        val dayBefore = env.sync(eventText("d2", "DTSTART;VALUE=DATE:20260330", "DTEND;VALUE=DATE:20260331", "SUMMARY:After", alarm("TRIGGER:-PT6H")))
        assertEquals(listOf("2026-03-29T07:00:00Z"), env.triggers(sameDay), "09:00 CEST, not 08:00Z")
        assertEquals(listOf("2026-03-29T16:00:00Z"), env.triggers(dayBefore), "18:00 CEST on the day before")
    }

    @Test
    fun `ER-05 a zone change moves the all-day and floating triggers and keeps the ones with a fixed zone`() = withRem(BERLIN) { env ->
        val allDay = env.sync(eventText("ad", "DTSTART;VALUE=DATE:20260210", "DTEND;VALUE=DATE:20260211", "SUMMARY:Day", alarm("TRIGGER:PT9H")))
        val floating = env.sync(eventText("fl", "DTSTART:20260210T090000", "DTEND:20260210T100000", "SUMMARY:Local", alarm("TRIGGER:-PT15M")))
        val fixed = env.sync(timed("fx", "20260210T090000Z", "20260210T100000Z", alarm("TRIGGER:-PT15M")))
        assertEquals(listOf("2026-02-10T08:00:00Z"), env.triggers(allDay))
        assertEquals(listOf("2026-02-10T07:45:00Z"), env.triggers(floating))

        env.at("2026-01-15T11:00:00Z")
        env.clock.setZone(NEW_YORK)
        env.service.refreshAndSchedule()

        assertEquals(listOf("2026-02-10T14:00:00Z"), env.triggers(allDay))
        assertEquals(listOf("2026-02-10T13:45:00Z"), env.triggers(floating))
        assertEquals(listOf("2026-02-10T08:45:00Z"), env.triggers(fixed))
        assertEquals(ms("2026-01-01T00:00:00Z"), env.rows(allDay).single().planned_at, "a moved trigger counts as new, known since the DTSTAMP")
        assertEquals(ms("2026-01-01T00:00:00Z"), env.rows(fixed).single().planned_at, "an unchanged trigger keeps planned_at")
    }

    @Test
    fun `ER-05 the window moving forward adds the rows of the new months for series`() = withRem { env ->
        val id = env.sync(weekly(alarm("TRIGGER:-PT15M")))
        env.at("2027-07-01T10:00:00Z") // the window then ends in a later month, the materializer extends it by 12 months
        env.service.refreshAndSchedule()
        val rows = env.rows(id)
        assertTrue(rows.isNotEmpty())
        val windowEnd = env.occ.materializer.window()!!.to.toEpochMilli()
        assertTrue(rows.last().occurrence_start_utc < windowEnd)
        assertTrue(rows.last().occurrence_start_utc > ms("2029-01-01T00:00:00Z"), "rows reach into the new part of the window")
    }
}
