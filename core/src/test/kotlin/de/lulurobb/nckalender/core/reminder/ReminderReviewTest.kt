package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.core.occurrence.BERLIN
import de.lulurobb.nckalender.core.occurrence.NEW_YORK
import de.lulurobb.nckalender.core.occurrence.calendarText
import de.lulurobb.nckalender.core.occurrence.eventText
import de.lulurobb.nckalender.core.occurrence.vevent
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.ReplaceGuard
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The findings of the AP-16 review: horizon and markers, repair, zone changes, retries, flood, learned-late and housekeeping. */
class ReminderReviewTest {

    private fun at(text: String): Instant = Instant.parse(text)

    private fun weekly(vararg lines: String) =
        calendarText(vevent("series", "DTSTART:20260120T090000Z", "DTEND:20260120T100000Z", "RRULE:FREQ=WEEKLY", "SUMMARY:Standup", *lines))

    private fun meeting(summary: String = "Meeting") =
        timed("m", "20260115T110000Z", "20260115T120000Z", alarm("TRIGGER:-PT15M"), summary = summary)

    /** An event with its own stamp lines (the helper `vevent` always writes a DTSTAMP of its own). */
    private fun stamped(uid: String, start: String, end: String, vararg stampLines: String) =
        calendarText(
            (listOf("BEGIN:VEVENT", "UID:$uid", "DTSTART:$start", "DTEND:$end", "SUMMARY:Stamped") + stampLines + alarm("TRIGGER:-PT15M") + "END:VEVENT")
                .joinToString("\r\n"),
        )

    // ---- 1: horizon, window growth ----

    @Test
    fun `finding 1 a view that widens the window does not make the planner plan years, the clock moving on re-plans`() = withRem { env ->
        val id = env.sync(weekly(alarm("TRIGGER:-PT15M")))
        val firstEnd = env.rows(id).last().occurrence_start_utc
        assertTrue(firstEnd < ms("2028-03-01T00:00:00Z"), "planned up to 25 months after the start of January 2026")

        env.occ.materializer.ensureCovered(at("2031-01-01T00:00:00Z"), at("2034-01-01T00:00:00Z"))
        assertTrue(env.occ.materializer.window()!!.to.isAfter(at("2033-01-01T00:00:00Z")), "the view grew the window")
        env.occ.planner.rebuild(listOf(id))
        assertEquals(firstEnd, env.rows(id).last().occurrence_start_utc, "a rebuild plans no further than the horizon")

        env.at("2028-03-15T10:00:00Z") // past the old end of the planned range
        env.service.refreshAndSchedule()
        val last = env.rows(id).last().occurrence_start_utc
        assertTrue(last > ms("2030-03-01T00:00:00Z"), "the new months are planned")
        assertTrue(last < ms("2030-05-01T00:00:00Z"), "but not up to the far window end")
        assertEquals(0, env.occ.planner.repair(), "nothing is behind any more")
    }

    @Test
    fun `finding 1 a series that was planned for an older horizon is behind, a single event never is`() = withRem { env ->
        val series = env.sync(weekly(alarm("TRIGGER:-PT15M")))
        val single = env.sync(meeting())
        assertEquals(0, env.occ.planner.repair())
        env.at("2026-02-02T10:00:00Z") // another month: the materializer extends its window, the horizon moves
        env.occ.materializer.refresh()
        val repaired = env.occ.planner.repair()
        assertEquals(1, repaired, "only the series")
        assertTrue(env.rows(series).isNotEmpty() && env.rows(single).isNotEmpty())
    }

    // ---- 2: repair from markers ----

    @Test
    fun `finding 2 a crash between the refresh of the materializer and the planner is repaired from the markers`() = withRem(BERLIN) { env ->
        val id = env.sync(eventText("d", "DTSTART;VALUE=DATE:20260210", "DTEND;VALUE=DATE:20260211", "SUMMARY:Day", alarm("TRIGGER:PT9H")))
        assertEquals(listOf("2026-02-10T08:00:00Z"), env.triggers(id))
        env.at("2026-01-15T11:00:00Z")
        env.clock.setZone(NEW_YORK)
        env.occ.materializer.refresh() // the materializer moved, the process dies before the planner is asked

        env.newService().refreshAndSchedule()

        assertEquals(listOf("2026-02-10T14:00:00Z"), env.triggers(id), "rows in the new zone although nobody told the planner")
    }

    @Test
    fun `finding 2 objects without a marker or without rows get planned at the next start, in batches`() = withRem { env ->
        val ids = (1..120).map { env.occ.server(timed("e$it", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M"))) }
        env.occ.env.driver.execute(null, "DELETE FROM reminder_planned", 0) // as if a killed run never reached them
        env.occ.env.driver.execute(null, "DELETE FROM reminder", 0)
        assertEquals(0L, env.occ.env.count("reminder"))

        val report = env.newService().refreshAndSchedule()

        assertEquals(120L, env.occ.env.count("reminder"))
        assertEquals(at("2026-01-16T08:45:00Z"), report.nextAlarm)
        assertEquals(ids.size.toLong(), env.occ.env.count("reminder_planned"))
        assertEquals(0, env.occ.planner.repair())
    }

    @Test
    fun `finding 2 allChanged runs the whole refresh cycle under the lock path of the explicit methods`() = withRem { env ->
        env.sync(meeting())
        env.occ.env.driver.execute(null, "DELETE FROM reminder_planned", 0)
        env.occ.env.driver.execute(null, "DELETE FROM reminder", 0)
        env.service.allChanged()
        assertEquals(1L, env.occ.env.count("reminder"), "repaired")
        assertEquals(at("2026-01-15T10:45:00Z"), env.scheduler.current)
    }

    // ---- 3: zone change ----

    @Test
    fun `finding 3 an all-day reminder missed across a zone change is delivered, and does not repeat at the new time`() = withRem(BERLIN) { env ->
        env.sync(eventText("d", "DTSTART;VALUE=DATE:20260210", "DTEND;VALUE=DATE:20260211", "SUMMARY:Day", alarm("TRIGGER:PT9H")))
        // The phone was off, flew west and starts at noon UTC of the day: the reminder of 09:00 Berlin (08:00Z) was missed.
        env.at("2026-02-10T12:00:00Z")
        env.clock.setZone(NEW_YORK)

        val report = env.newService().refreshAndSchedule()

        assertEquals(1, report.delivered, "delivered with the row of the old zone")
        env.tick("2026-02-10T14:00:00Z") // 09:00 in New York
        assertEquals(1, env.notifier.shown.size, "no second reminder at the new trigger")
    }

    @Test
    fun `finding 3 a reminder delivered before the zone change does not repeat, one that was not delivered still comes`() = withRem(BERLIN) { env ->
        val delivered = env.sync(eventText("a", "DTSTART;VALUE=DATE:20260210", "DTEND;VALUE=DATE:20260211", "SUMMARY:A", alarm("TRIGGER:PT9H")))
        env.tick("2026-02-10T08:00:00Z")
        assertEquals(1, env.notifier.shown.size)
        env.clock.setZone(NEW_YORK)
        env.service.refreshAndSchedule()
        env.tick("2026-02-10T14:00:00Z")
        assertEquals(1, env.notifier.shown.size, "delivered at 09:00 Berlin, not again at 09:00 New York")
        assertTrue(env.rows(delivered).isNotEmpty())
    }

    @Test
    fun `finding 3 a real edit still resets planned_at, so an edit that moves the trigger into the past is not shown`() = withRem { env ->
        val id = env.sync(meeting())
        env.at("2026-01-15T10:50:00Z")
        env.edit(id, timed("m", "20260115T105500Z", "20260115T115500Z", alarm("TRIGGER:-PT15M")))
        assertEquals(0, env.tick("2026-01-15T10:55:00Z").delivered, "the new trigger 10:40 is past and was unknown before")
    }

    // ---- 4: retry ----

    @Test
    fun `finding 4 a failed notification is retried within a minute, not at the next trigger`() = withRem { env ->
        env.sync(meeting())
        env.sync(timed("later", "20260115T150000Z", "20260115T160000Z", alarm("TRIGGER:-PT15M"), summary = "Later"))
        env.notifier.failWhen = { it.title == "Meeting" }
        val report = env.tick("2026-01-15T10:45:00Z")
        assertEquals(1, report.failed)
        assertEquals(at("2026-01-15T10:46:00Z"), env.scheduler.current, "now plus one minute, the next trigger is hours away")

        env.notifier.failWhen = { false }
        assertEquals(1, env.tick("2026-01-15T10:46:00Z").delivered)
        assertEquals(at("2026-01-15T14:45:00Z"), env.scheduler.current)
    }

    @Test
    fun `finding 4 a next trigger that is sooner than the retry stays`() = withRem { env ->
        env.sync(meeting())
        env.sync(timed("soon", "20260115T110045Z", "20260115T120000Z", alarm("TRIGGER:-PT15M"), summary = "Soon"))
        env.notifier.failWhen = { it.title == "Meeting" }
        env.at("2026-01-15T10:45:00Z")
        val report = env.service.deliverDueAndSchedule()
        assertEquals(1, report.failed)
        assertEquals(at("2026-01-15T10:45:45Z"), env.scheduler.current)
    }

    // ---- minor ----

    @Test
    fun `minor 1 the alarm is set even when the delivery throws`() = withRem { env ->
        env.sync(meeting())
        val broken = ReminderService(
            env.occ.db, env.clock, env.occ.planner, env.occ.materializer, env.notifier, env.scheduler,
            permissions = object : PermissionReader {
                override fun read() = error("permission reader failed")
            },
        )
        env.scheduler.calls.clear()
        assertFailsWith<IllegalStateException> { broken.deliverDueAndSchedule() }
        assertEquals(listOf<Instant?>(at("2026-01-15T10:45:00Z")), env.scheduler.calls, "scheduled in the failing run too")
    }

    @Test
    fun `minor 2 a missing occurrence row does not drop the reminder`() = withRem { env ->
        val id = env.sync(meeting("Kept"))
        env.occ.db.occurrenceQueries.deleteOccurrencesOfObject(id.value)
        env.tick("2026-01-15T10:45:00Z")
        val shown = env.notifier.shown.single()
        assertEquals("Kept", shown.title)
        assertEquals(at("2026-01-15T11:00:00Z"), assertIs<EventTime.Timed>(shown.time).start)
    }

    @Test
    fun `minor 4 rows of past occurrences are pruned, a row whose trigger is still ahead stays`() = withRem { env ->
        val id = env.sync(timed("e", "20260115T110000Z", "20260115T120000Z", alarm("TRIGGER:-PT15M"), alarm("TRIGGER;RELATED=END:P10D")))
        assertEquals(2, env.rows(id).size)
        env.tick("2026-01-18T12:00:00Z")
        assertEquals(1, env.rows(id).size)
        assertEquals(listOf("2026-01-25T12:00:00Z"), env.triggers(id))
    }

    @Test
    fun `minor 5 an alarm after the end or an absolute one still gets a row for an event that is over`() = withRem { env ->
        val after = env.sync(timed("a", "20260112T110000Z", "20260112T120000Z", alarm("TRIGGER;RELATED=END:P5D")))
        val absolute = env.sync(timed("b", "20260112T110000Z", "20260112T120000Z", alarm("TRIGGER;VALUE=DATE-TIME:20260120T080000Z")))
        val gone = env.sync(timed("c", "20260112T110000Z", "20260112T120000Z", alarm("TRIGGER:-PT15M")))
        assertEquals(listOf("2026-01-17T12:00:00Z"), env.triggers(after))
        assertEquals(listOf("2026-01-20T08:00:00Z"), env.triggers(absolute))
        assertTrue(env.rows(gone).isEmpty())
    }

    @Test
    fun `minor 6 a rebuild writes only what changed`() = withRem { env ->
        val id = env.sync(timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M"), alarm("TRIGGER:-PT30M")))
        val before = env.rows(id)
        env.edit(id, timed("a", "20260116T090000Z", "20260116T100000Z", alarm("TRIGGER:-PT15M"), alarm("TRIGGER:-PT30M"), summary = "Renamed"))
        assertEquals(before, env.rows(id))
    }

    @Test
    fun `minor 6 a single event that ended long ago is not planned`() = withRem { env ->
        val id = env.sync(timed("old", "20240116T090000Z", "20240116T100000Z", alarm("TRIGGER:-PT15M")))
        assertTrue(env.rows(id).isEmpty())
        assertEquals(1L, env.occ.env.count("reminder_planned"), "but it counts as planned")
    }

    @Test
    fun `minor 7 a planned_at in the future from a clock that was set back is brought to now`() = withRem { env ->
        val id = env.sync(meeting())
        env.occ.env.driver.execute(null, "UPDATE reminder SET planned_at = 9999999999999", 0)
        env.planner.rebuild(listOf(id))
        assertEquals(ms("2026-01-15T10:00:00Z"), env.rows(id).single().planned_at)
        assertEquals(1, env.tick("2026-01-15T10:45:00Z").delivered)
    }

    @Test
    fun `minor 7 delivered keys go by the trigger they carry, not by the clock of the delivery`() = withRem { env ->
        env.sync(meeting())
        env.tick("2026-01-15T10:45:00Z")
        assertEquals(1L, env.firedCount())
        env.tick("2026-01-16T10:00:00Z") // a day later: kept
        assertEquals(1L, env.firedCount())
        env.tick("2026-01-30T10:46:00Z") // the trigger is more than 14 days old
        assertEquals(0L, env.firedCount())
    }

    @Test
    fun `minor 9 more than ten due reminders show the latest ten and one summary, all are recorded`() = withRem { env ->
        for (i in 1..13) {
            val minute = "%02d".format(i)
            env.sync(timed("e$i", "20260115T11${minute}00Z", "20260115T130000Z", alarm("TRIGGER:-PT15M"), summary = "E$i"))
        }
        val report = env.tick("2026-01-15T11:30:00Z")
        assertEquals(13, report.delivered)
        assertEquals(3, report.summarized)
        assertEquals(listOf(3), env.notifier.summaries)
        assertEquals((4..13).map { "E$it" }, env.notifier.shown.map { it.title }, "the ten with the latest triggers, oldest first")
        assertEquals(13L, env.firedCount())
        assertEquals(0, env.tick("2026-01-15T11:31:00Z").delivered)
    }

    // ---- decision (a): learned late ----

    @Test
    fun `decision a an event created elsewhere before its trigger still reminds while it runs`() = withRem { env ->
        env.at("2026-01-15T10:50:00Z") // the phone syncs after the trigger 10:45 of an event the web client made at 09:00
        env.sync(stamped("w", "20260115T110000Z", "20260115T120000Z", "DTSTAMP:20260115T090000Z", "CREATED:20260115T090000Z"))
        assertEquals(1, env.notifier.shown.size)
    }

    @Test
    fun `decision a an event changed elsewhere after the trigger does not remind, nor does one created here`() = withRem { env ->
        env.at("2026-01-15T10:50:00Z")
        env.sync(stamped("w", "20260115T110000Z", "20260115T120000Z", "DTSTAMP:20260115T090000Z", "LAST-MODIFIED:20260115T104800Z"))
        env.create(timed("l", "20260115T110000Z", "20260115T120000Z", alarm("TRIGGER:-PT15M")))
        assertTrue(env.notifier.shown.isEmpty())
    }

    @Test
    fun `decision a a stamp in the future counts as now`() = withRem { env ->
        env.at("2026-01-15T10:50:00Z")
        env.sync(stamped("w", "20260115T110000Z", "20260115T120000Z", "DTSTAMP:20270101T000000Z"))
        assertTrue(env.notifier.shown.isEmpty())
    }

    // ---- series with an absolute alarm ----

    @Test
    fun `an absolute alarm of a series does not fire again for the next occurrence, also after a download rebuilt it`() = withRem { env ->
        val ics = weekly(alarm("TRIGGER;VALUE=DATE-TIME:20260122T080000Z"))
        val id = env.sync(ics)
        env.tick("2026-01-22T08:00:00Z")
        assertEquals(1, env.notifier.shown.size)

        env.at("2026-02-03T10:00:00Z") // the first occurrence is out of the planned range, the alarm is anchored at a later one
        env.service.deliverDueAndSchedule()
        val uid = env.occ.db.calendarObjectQueries.selectObjectById(id.value).executeAsOne().uid
        env.occ.store.replaceFromServer(id, uid, ComponentType.VEVENT, "\"new\"", ics, ObjectDerived(), env.clock.now(), ReplaceGuard.CleanOnly)
        env.service.objectsChanged(listOf(id))
        env.tick("2026-02-10T09:00:00Z")
        assertEquals(1, env.notifier.shown.size)
    }

    // ---- event zone different from the device zone ----

    @Test
    fun `an event in another zone than the device counts its calendar days in the zone of the event`() = withRem(BERLIN) { env ->
        env.at("2026-03-01T10:00:00Z")
        val id = env.sync(
            eventText(
                "ny", "DTSTART;TZID=America/New_York:20260308T120000", "DTEND;TZID=America/New_York:20260308T130000", "SUMMARY:Call",
                alarm("TRIGGER:-P1D"), alarm("TRIGGER:-PT24H"),
            ),
        )
        // The clocks in New York change at 02:00 on 8 March: noon is 16:00Z (EDT). A day before at noon is 17:00Z (EST).
        assertEquals(listOf("2026-03-07T16:00:00Z", "2026-03-07T17:00:00Z"), env.triggers(id))
    }

    // ---- threads ----

    @Test
    fun `two threads that deliver at once show a reminder once`() = withRem { env ->
        env.sync(meeting())
        env.at("2026-01-15T10:45:00Z")
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        env.notifier.beforeShow = {
            inside.countDown()
            release.await(10, TimeUnit.SECONDS)
        }
        val first = thread { env.service.deliverDueAndSchedule() }
        assertTrue(inside.await(10, TimeUnit.SECONDS))
        val second = thread { env.service.deliverDueAndSchedule() }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (second.state != Thread.State.WAITING && System.nanoTime() < deadline) Thread.sleep(5)
        assertEquals(Thread.State.WAITING, second.state, "the second delivery waits for the first")
        release.countDown()
        first.join(10_000)
        second.join(10_000)
        assertEquals(1, env.notifier.shown.size)
        assertNull(env.scheduler.current)
    }
}
