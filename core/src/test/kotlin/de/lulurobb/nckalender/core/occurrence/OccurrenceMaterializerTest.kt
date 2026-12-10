package de.lulurobb.nckalender.core.occurrence

import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.ReplaceGuard
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pre-computed occurrences (5.3): what is stored, the window, the zone, and the atomic write (SY-03). */
class OccurrenceMaterializerTest {

    private val meeting = arrayOf("DTSTART:20260310T090000Z", "DTEND:20260310T100000Z", "SUMMARY:Meeting", "LOCATION:Room 1")

    private fun weekly(uid: String = "series", start: String = "20250106T090000Z", vararg more: String) =
        eventText(uid, "DTSTART:$start", "DTEND:${start.substring(0, 9)}100000Z", "SUMMARY:Weekly", "RRULE:FREQ=WEEKLY", *more)

    // ---- window ----

    @Test
    fun `5-3 the first write creates the window from 12 months back to 24 months after the current month`() = withOcc { occ ->
        assertNull(occ.materializer.window())
        occ.server(eventText("a", *meeting))
        // Clock: 2026-01-15 UTC. From: 2025-01-01. To (exclusive): 2028-02-01, the start of the month after January 2028.
        assertEquals(ExpansionWindow(utc("2025-01-01T00:00:00Z"), utc("2028-02-01T00:00:00Z"), ZoneOffset.UTC), occ.materializer.window())
    }

    @Test
    fun `5-3 the window bounds are UTC month starts whatever the device zone is, the zone is kept for all-day and floating rows`() = withOcc(BERLIN) { occ ->
        occ.server(eventText("a", *meeting))
        assertEquals(ExpansionWindow(utc("2025-01-01T00:00:00Z"), utc("2028-02-01T00:00:00Z"), BERLIN), occ.materializer.window())
    }

    // ---- what is stored ----

    @Test
    fun `5-3 a single event gets one row and its derived columns are filled from the text`() = withOcc { occ ->
        val id = occ.server(eventText("a", *meeting))

        val rows = occ.rows(id)
        assertEquals(1, rows.size)
        assertEquals("", rows[0].recurrence_key)
        assertEquals(utc("2026-03-10T09:00:00Z").toEpochMilli(), rows[0].start_utc)
        assertEquals("UTC", rows[0].zone_id)
        assertFalse(rows[0].zone_dependent)
        assertFalse(rows[0].is_override)
        assertNull(rows[0].summary)

        val shown = occ.store.occurrences(utc("2026-03-01T00:00:00Z"), utc("2026-04-01T00:00:00Z")).single()
        assertEquals("Meeting", shown.title)
        assertEquals("Room 1", shown.location)
        assertFalse(shown.isRecurring)
        assertEquals(EventTime.Timed(utc("2026-03-10T09:00:00Z"), utc("2026-03-10T10:00:00Z"), "UTC"), shown.time)

        val derived = occ.store.storedObject(id)!!.derived
        assertEquals(ObjectDerived("Meeting", "Room 1", null, false, false, utc("2026-03-10T09:00:00Z").toEpochMilli(), utc("2026-03-10T10:00:00Z").toEpochMilli()), derived)
    }

    @Test
    fun `5-3 a single event outside the window has its row anyway`() = withOcc { occ ->
        val id = occ.server(eventText("far", "DTSTART:20450505T090000Z", "DTEND:20450505T100000Z", "SUMMARY:Far away"))
        val before = occ.materializer.window()

        val shown = occ.store.occurrences(utc("2045-05-01T00:00:00Z"), utc("2045-06-01T00:00:00Z"))
        assertEquals(listOf("Far away"), shown.map { it.title })
        assertEquals(1, occ.rows(id).size)
        assertEquals(before, occ.materializer.window())
    }

    @Test
    fun `TE-12 all-day, floating, zoned and UTC events keep their forms`() = withOcc(BERLIN) { occ ->
        val allDay = occ.server(eventText("d", "DTSTART;VALUE=DATE:20260310", "DTEND;VALUE=DATE:20260312", "SUMMARY:Trip"))
        val floating = occ.server(eventText("f", "DTSTART:20260310T090000", "DTEND:20260310T100000", "SUMMARY:Floating"))
        val zoned = occ.server(eventText("z", "DTSTART;TZID=America/New_York:20260310T090000", "DTEND;TZID=America/New_York:20260310T100000", "SUMMARY:Zoned"))

        val a = occ.rows(allDay).single()
        assertTrue(a.all_day && a.zone_dependent)
        assertNull(a.zone_id)
        assertEquals(utc("2026-03-09T23:00:00Z").toEpochMilli(), a.start_utc)
        assertEquals(utc("2026-03-11T23:00:00Z").toEpochMilli(), a.end_utc)
        assertEquals(LocalDate.of(2026, 3, 10).toEpochDay(), a.start_day)
        assertEquals(LocalDate.of(2026, 3, 11).toEpochDay(), a.end_day)

        val f = occ.rows(floating).single()
        assertTrue(f.zone_dependent)
        assertNull(f.zone_id)
        assertEquals(utc("2026-03-10T08:00:00Z").toEpochMilli(), f.start_utc)

        val z = occ.rows(zoned).single()
        assertFalse(z.zone_dependent)
        assertEquals("America/New_York", z.zone_id)
        assertEquals(utc("2026-03-10T13:00:00Z").toEpochMilli(), z.start_utc)
        // 09:00 in New York is still the same day there; the day columns are the days in the event's own zone.
        assertEquals(LocalDate.of(2026, 3, 10).toEpochDay(), z.start_day)
        assertEquals(LocalDate.of(2026, 3, 10).toEpochDay(), z.end_day)
    }

    @Test
    fun `AN-12 a timed event past midnight covers two days in its zone`() = withOcc { occ ->
        val id = occ.server(eventText("n", "DTSTART:20260310T220000Z", "DTEND:20260311T020000Z", "SUMMARY:Night"))
        val row = occ.rows(id).single()
        assertEquals(LocalDate.of(2026, 3, 10).toEpochDay(), row.start_day)
        assertEquals(LocalDate.of(2026, 3, 11).toEpochDay(), row.end_day)
        // An event that ends exactly at midnight does not reach the next day.
        val exact = occ.server(eventText("e", "DTSTART:20260310T220000Z", "DTEND:20260311T000000Z", "SUMMARY:Until midnight"))
        assertEquals(LocalDate.of(2026, 3, 10).toEpochDay(), occ.rows(exact).single().end_day)
    }

    @Test
    fun `WH-01 a weekly series has rows from its start to the end of the window`() = withOcc { occ ->
        val id = occ.server(weekly())
        val rows = occ.rows(id)
        val window = occ.materializer.window()!!

        assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2028, 2, 1)), rows.size.toLong())
        assertEquals(utc("2025-01-06T09:00:00Z").toEpochMilli(), rows.first().start_utc)
        assertEquals(utc("2028-01-31T09:00:00Z").toEpochMilli(), rows.last().start_utc)
        assertTrue(rows.all { it.start_utc < window.to.toEpochMilli() })
        assertEquals("20250106T090000Z", rows.first().recurrence_key)
        assertTrue(occ.store.occurrences(utc("2026-03-01T00:00:00Z"), utc("2026-04-01T00:00:00Z")).all { it.isRecurring })
    }

    @Test
    fun `WH-06 an exception, a moved occurrence and a cancelled one`() = withOcc { occ ->
        val text = calendarText(
            vevent("s", "DTSTART:20260302T090000Z", "DTEND:20260302T100000Z", "SUMMARY:Daily", "LOCATION:Room 1", "RRULE:FREQ=DAILY;COUNT=5", "EXDATE:20260303T090000Z"),
            vevent("s", "RECURRENCE-ID:20260304T090000Z", "DTSTART:20260304T110000Z", "DTEND:20260304T120000Z", "SUMMARY:Moved"),
            vevent("s", "RECURRENCE-ID:20260305T090000Z", "DTSTART:20260305T090000Z", "DTEND:20260305T100000Z", "SUMMARY:Gone", "STATUS:CANCELLED"),
        )
        val id = occ.server(text)

        val rows = occ.rows(id)
        assertEquals(listOf("20260302T090000Z", "20260304T090000Z", "20260306T090000Z"), rows.map { it.recurrence_key })
        val moved = rows[1]
        assertTrue(moved.is_override)
        assertEquals("Moved", moved.summary)
        assertNull(moved.location) // inherited from the object
        assertEquals(utc("2026-03-04T11:00:00Z").toEpochMilli(), moved.start_utc)
        assertFalse(rows[0].is_override)

        val shown = occ.store.occurrences(utc("2026-03-01T00:00:00Z"), utc("2026-04-01T00:00:00Z"))
        assertEquals(listOf("Daily", "Moved", "Daily"), shown.map { it.title })
        assertEquals(listOf("Room 1", "Room 1", "Room 1"), shown.map { it.location })
        assertTrue(shown.all { it.isRecurring })
    }

    @Test
    fun `an override that explicitly empties the location shows no location`() = withOcc { occ ->
        val text = calendarText(
            vevent("s", "DTSTART:20260302T090000Z", "DTEND:20260302T100000Z", "SUMMARY:Daily", "LOCATION:Room 1", "RRULE:FREQ=DAILY;COUNT=2"),
            vevent("s", "RECURRENCE-ID:20260303T090000Z", "DTSTART:20260303T090000Z", "DTEND:20260303T100000Z", "SUMMARY:Daily", "LOCATION:"),
        )
        occ.server(text)
        val shown = occ.store.occurrences(utc("2026-03-01T00:00:00Z"), utc("2026-04-01T00:00:00Z"))
        assertEquals(listOf("Room 1", null), shown.map { it.location })
    }

    @Test
    fun `6-4 a cancelled event is not materialized and stays in the database`() = withOcc { occ ->
        val id = occ.server(eventText("c", *meeting, "STATUS:CANCELLED"))
        assertEquals(0, occ.rows(id).size)
        assertNotNull(occ.store.storedObject(id))
        assertTrue(occ.store.occurrences(utc("2026-03-01T00:00:00Z"), utc("2026-04-01T00:00:00Z")).isEmpty())
    }

    @Test
    fun `an object that cannot be read gets no rows and never fails the write`() = withOcc { occ ->
        val noStart = occ.server(eventText("n", "SUMMARY:No start here"))
        assertEquals(0, occ.rows(noStart).size)
        assertEquals("No start here", occ.store.storedObject(noStart)!!.derived.summary)

        val garbage = occ.server("this is not an iCalendar text")
        assertEquals(0, occ.rows(garbage).size)
        assertNotNull(occ.store.storedObject(garbage))

        val brokenDate = occ.server(eventText("b", "DTSTART:not-a-date", "SUMMARY:Broken date"))
        assertEquals(0, occ.rows(brokenDate).size)

        // The sync run goes on: a good object after the bad ones is fine.
        val good = occ.server(eventText("g", *meeting))
        assertEquals(1, occ.rows(good).size)
    }

    @Test
    fun `5-3 only VEVENT objects have rows`() = withOcc { occ ->
        val todo = calendarText("BEGIN:VTODO\r\nUID:t\r\nDTSTAMP:20260101T000000Z\r\nSUMMARY:Task\r\nDTSTART:20260310T090000Z\r\nEND:VTODO")
        val id = occ.server(todo, component = ComponentType.VTODO)
        assertEquals(0, occ.rows(id).size)
        val stored = occ.store.storedObject(id)!!
        assertEquals(ComponentType.VTODO, stored.component)
        assertEquals("Task", stored.derived.summary)
    }

    @Test
    fun `KA-02 a hidden calendar keeps its rows, the query filters them`() = withOcc { occ ->
        val id = occ.server(eventText("a", *meeting))
        val range = utc("2026-03-01T00:00:00Z") to utc("2026-04-01T00:00:00Z")
        occ.db.calendarQueries.updateCalendarHidden(true, occ.calendar.value)
        assertEquals(1, occ.rows(id).size)
        assertTrue(occ.store.occurrences(range.first, range.second).isEmpty())
        occ.db.calendarQueries.updateCalendarHidden(false, occ.calendar.value)
        assertEquals(1, occ.store.occurrences(range.first, range.second).size)
    }

    @Test
    fun `derived columns follow the text for series and invitations`() = withOcc { occ ->
        occ.account("MAILTO:Me@Example.org")
        val finite = occ.server(eventText("f", "DTSTART:20260302T090000Z", "DTEND:20260302T100000Z", "SUMMARY:Three", "DESCRIPTION:About\\, things", "RRULE:FREQ=DAILY;COUNT=3"))
        val endless = occ.server(weekly())
        val invited = occ.server(
            eventText("i", *meeting, "ORGANIZER:mailto:boss@example.org", "ATTENDEE;PARTSTAT=NEEDS-ACTION:mailto:me@example.org"),
        )

        val f = occ.store.storedObject(finite)!!.derived
        assertTrue(f.isRecurring)
        assertEquals("About, things", f.description)
        assertEquals(utc("2026-03-02T09:00:00Z").toEpochMilli(), f.firstStartUtc)
        assertEquals(utc("2026-03-04T10:00:00Z").toEpochMilli(), f.lastEndUtc)

        val e = occ.store.storedObject(endless)!!.derived
        assertTrue(e.isRecurring)
        assertEquals(utc("2025-01-06T09:00:00Z").toEpochMilli(), e.firstStartUtc)
        assertNull(e.lastEndUtc)

        assertTrue(occ.store.storedObject(invited)!!.derived.isInvitation)
        assertFalse(occ.store.storedObject(finite)!!.derived.isInvitation)
        assertTrue(occ.store.occurrences(utc("2026-03-01T00:00:00Z"), utc("2026-04-01T00:00:00Z")).first { it.title == "Meeting" }.readOnly)
    }

    @Test
    fun `TE-12 a weekly series in a zone keeps its wall clock time over the summer time change`() = withOcc(BERLIN) { occ ->
        val id = occ.server(
            eventText("w", "DTSTART;TZID=Europe/Berlin:20260320T100000", "DTEND;TZID=Europe/Berlin:20260320T110000", "SUMMARY:Wall clock", "RRULE:FREQ=WEEKLY;COUNT=3"),
        )
        val rows = occ.rows(id)
        assertEquals(listOf("20260320T100000", "20260327T100000", "20260403T100000"), rows.map { it.recurrence_key })
        assertEquals(utc("2026-03-27T09:00:00Z").toEpochMilli(), rows[1].start_utc) // CET, before 29 March
        assertEquals(utc("2026-04-03T08:00:00Z").toEpochMilli(), rows[2].start_utc) // CEST
        assertTrue(rows.all { it.zone_id == "Europe/Berlin" })
    }

    // ---- atomic with the write ----

    @Test
    fun `SY-03 a local edit replaces the rows in the same step`() = withOcc { occ ->
        val id = occ.local(eventText("a", *meeting))
        val edit = eventText("a", "DTSTART:20260411T090000Z", "DTEND:20260411T100000Z", "SUMMARY:Edited")
        occ.store.applyLocalEdit(id, edit, ObjectDerived(), occ.clock.now())

        val rows = occ.rows(id)
        assertEquals(listOf(utc("2026-04-11T09:00:00Z").toEpochMilli()), rows.map { it.start_utc })
        assertEquals("Edited", occ.store.storedObject(id)!!.derived.summary)
    }

    @Test
    fun `SY-03 a server version replaces the rows, a series becoming a single event drops its rows`() = withOcc { occ ->
        val id = occ.server(weekly())
        assertTrue(occ.rows(id).size > 100)
        val replaced = occ.store.replaceFromServer(
            id, "uid-1", ComponentType.VEVENT, "\"new\"", eventText("series", *meeting), ObjectDerived(), occ.clock.now(),
            ReplaceGuard.CleanOnly,
        )
        assertTrue(replaced)
        assertEquals(1, occ.rows(id).size)
        assertFalse(occ.store.storedObject(id)!!.derived.isRecurring)
    }

    @Test
    fun `SY-03 a rolled back write leaves no object, no rows and no queue row`() = withOcc { occ ->
        runCatching {
            occ.store.transaction {
                occ.local(eventText("a", *meeting))
                error("fail after the write")
            }
        }
        assertEquals(0L, occ.env.count("calendar_object"))
        assertEquals(0L, occ.env.count("occurrence"))
        assertEquals(0L, occ.env.count("pending_op"))
    }

    @Test
    fun `removing an object removes its rows`() = withOcc { occ ->
        val id = occ.server(weekly())
        assertTrue(occ.rowCount() > 0)
        occ.store.removeObject(id)
        assertEquals(0L, occ.rowCount())
    }

    @Test
    fun `a tombstone keeps its rows but the query hides them, rebuild restores a visible object`() = withOcc { occ ->
        val id = occ.server(eventText("a", *meeting))
        occ.store.deleteLocally(id, occ.clock.now())
        val range = utc("2026-03-01T00:00:00Z") to utc("2026-04-01T00:00:00Z")
        assertTrue(occ.store.occurrences(range.first, range.second).isEmpty())
        occ.db.calendarObjectQueries.setObjectDeletedFlag(false, id.value)
        assertTrue(occ.materializer.rebuild(id))
        assertEquals(1, occ.store.occurrences(range.first, range.second).size)
    }

    // ---- extension ----

    @Test
    fun `5-3 a range after the window extends it in steps of 12 months and fills the series`() = withOcc { occ ->
        val id = occ.server(weekly())
        val before = occ.rowCount()

        assertTrue(occ.materializer.ensureCovered(utc("2029-06-01T00:00:00Z"), utc("2029-07-01T00:00:00Z")))

        assertEquals(utc("2030-02-01T00:00:00Z"), occ.materializer.window()!!.to)
        assertEquals(utc("2025-01-01T00:00:00Z"), occ.materializer.window()!!.from)
        assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2030, 2, 1)), occ.rows(id).size.toLong())
        assertTrue(occ.rowCount() > before)
        assertTrue(occ.store.occurrences(utc("2029-06-01T00:00:00Z"), utc("2029-07-01T00:00:00Z")).isNotEmpty())
    }

    @Test
    fun `5-3 a range before the window extends backwards`() = withOcc { occ ->
        val id = occ.server(weekly(start = "20220606T090000Z"))
        assertEquals(utc("2025-01-06T09:00:00Z").toEpochMilli(), occ.rows(id).first().start_utc)

        assertTrue(occ.materializer.ensureCovered(utc("2023-03-01T00:00:00Z"), utc("2023-04-01T00:00:00Z")))

        assertEquals(utc("2023-01-01T00:00:00Z"), occ.materializer.window()!!.from)
        assertEquals(utc("2023-01-02T09:00:00Z").toEpochMilli(), occ.rows(id).first().start_utc)
        assertEquals(weeklyCount(LocalDate.of(2022, 6, 6), LocalDate.of(2028, 2, 1)) - weeklyCount(LocalDate.of(2022, 6, 6), LocalDate.of(2023, 1, 1)), occ.rows(id).size.toLong())
    }

    @Test
    fun `5-3 a covered range changes nothing`() = withOcc { occ ->
        occ.server(weekly())
        val window = occ.materializer.window()
        val rows = occ.rowCount()
        assertFalse(occ.materializer.ensureCovered(utc("2026-03-01T00:00:00Z"), utc("2026-04-01T00:00:00Z")))
        assertFalse(occ.materializer.ensureCovered(window!!.from, window.to))
        assertEquals(window, occ.materializer.window())
        assertEquals(rows, occ.rowCount())
    }

    @Test
    fun `a hostile range is clamped to ten years back and ahead and the clamped range counts as covered`() = withOcc { occ ->
        val id = occ.server(weekly())
        assertEquals(MaterializationLimit(utc("2016-01-01T00:00:00Z"), utc("2036-02-01T00:00:00Z")), occ.materializer.limit())
        assertEquals(10L, OccurrenceMaterializer.LIMIT_YEARS)

        assertTrue(occ.materializer.ensureCovered(Instant.MIN, Instant.MAX))

        val window = occ.materializer.window()!!
        assertEquals(utc("2016-01-01T00:00:00Z"), window.from)
        assertEquals(utc("2036-02-01T00:00:00Z"), window.to)
        assertFalse(occ.materializer.ensureCovered(Instant.MIN, Instant.MAX))
        assertEquals(window, occ.materializer.window())
        assertTrue(occ.rows(id).last().start_utc < utc("2036-02-01T00:00:00Z").toEpochMilli())
        assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2036, 2, 1)), occ.rows(id).size.toLong())
    }

    @Test
    fun `a range completely outside the limit changes nothing`() = withOcc { occ ->
        occ.server(weekly())
        val window = occ.materializer.window()
        val rows = occ.rowCount()
        assertFalse(occ.materializer.ensureCovered(utc("2090-01-01T00:00:00Z"), utc("2090-02-01T00:00:00Z")))
        assertFalse(occ.materializer.ensureCovered(utc("1990-01-01T00:00:00Z"), utc("1990-02-01T00:00:00Z")))
        assertEquals(window, occ.materializer.window())
        assertEquals(rows, occ.rowCount())
    }

    @Test
    fun `a request without a window creates it first`() = withOcc { occ ->
        assertFalse(occ.materializer.ensureCovered(utc("2026-03-01T00:00:00Z"), utc("2026-04-01T00:00:00Z")))
        assertNotNull(occ.materializer.window())
    }

    // ---- app start and date change ----

    @Test
    fun `5-3 refresh creates the window and later moves its end with the date`() = withOcc { occ ->
        val first = occ.materializer.refresh()
        assertTrue(first.windowCreated)
        assertTrue(first.changed)
        val id = occ.server(weekly())

        // Two months later the target end is 2028-04-01, one step of 12 months moves the end to 2029-02-01.
        occ.clock.advance(Duration.ofDays(60))
        val second = occ.materializer.refresh()
        assertFalse(second.windowCreated)
        assertTrue(second.extended)
        assertEquals(utc("2029-02-01T00:00:00Z"), occ.materializer.window()!!.to)
        assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2029, 2, 1)), occ.rows(id).size.toLong())

        val third = occ.materializer.refresh()
        assertFalse(third.changed)
    }

    @Test
    fun `refresh fills a window for objects that were written before there was one`() = withOcc { occ ->
        // The listener creates the window on the first write, so simulate an old database: rows and window removed.
        val id = occ.server(eventText("a", *meeting))
        occ.db.occurrenceQueries.deleteOccurrencesOfObject(id.value)
        occ.env.driver.execute(null, "DELETE FROM expansion_window", 0)
        assertNull(occ.materializer.window())

        assertTrue(occ.materializer.refresh().windowCreated)
        assertEquals(1, occ.rows(id).size)
    }

    // ---- zone change ----

    @Test
    fun `5-3 a zone change recomputes all-day and floating rows and leaves zoned rows alone`() = withOcc(BERLIN) { occ ->
        val allDay = occ.server(eventText("d", "DTSTART;VALUE=DATE:20260310", "DTEND;VALUE=DATE:20260311", "SUMMARY:All day"))
        val floating = occ.server(eventText("f", "DTSTART:20260310T090000", "DTEND:20260310T100000", "SUMMARY:Floating"))
        val zoned = occ.server(eventText("z", "DTSTART;TZID=Europe/Berlin:20260310T090000", "DTEND;TZID=Europe/Berlin:20260310T100000", "SUMMARY:Zoned"))
        val series = occ.server(eventText("s", "DTSTART;VALUE=DATE:20260301", "DTEND;VALUE=DATE:20260302", "SUMMARY:Daily all day", "RRULE:FREQ=DAILY;COUNT=3"))
        val zonedBefore = occ.rows(zoned)
        assertEquals(utc("2026-03-09T23:00:00Z").toEpochMilli(), occ.rows(allDay).single().start_utc)

        occ.clock.setZone(NEW_YORK)
        val rebuilt = occ.materializer.onTimeZoneChanged()

        assertEquals(setOf(allDay, floating, series), rebuilt)
        assertEquals(utc("2026-03-10T04:00:00Z").toEpochMilli(), occ.rows(allDay).single().start_utc) // 10 March 00:00 EDT
        assertEquals(utc("2026-03-10T13:00:00Z").toEpochMilli(), occ.rows(floating).single().start_utc) // 09:00 EDT
        assertEquals(zonedBefore, occ.rows(zoned))
        assertEquals(NEW_YORK, occ.materializer.window()!!.zone)
        assertEquals(utc("2025-01-01T00:00:00Z"), occ.materializer.window()!!.from) // the bounds do not move with the zone
        assertEquals(3, occ.rows(series).size)

        // The views see the same day, in the new zone.
        val shown = occ.store.occurrences(utc("2026-03-10T00:00:00Z"), utc("2026-03-11T00:00:00Z"))
        val dayEvent = shown.first { it.title == "All day" }
        assertEquals(EventTime.AllDay(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 10)), dayEvent.time)

        assertTrue(occ.materializer.onTimeZoneChanged().isEmpty())
    }

    @Test
    fun `a floating event keeps its wall clock time after a zone change`() = withOcc(BERLIN) { occ ->
        val id = occ.server(eventText("f", "DTSTART:20260310T090000", "DTEND:20260310T100000", "SUMMARY:Floating"))
        occ.clock.setZone(NEW_YORK)
        occ.materializer.refresh()
        val shown = occ.store.occurrences(utc("2026-03-10T00:00:00Z"), utc("2026-03-11T00:00:00Z")).single()
        val time = shown.time as EventTime.Timed
        assertNull(time.zoneId)
        assertEquals(utc("2026-03-10T13:00:00Z"), time.start)
        assertEquals(utc("2026-03-10T13:00:00Z").toEpochMilli(), occ.store.storedObject(id)!!.derived.firstStartUtc)
    }

    @Test
    fun `a TZID that nothing resolves follows the device zone`() = withOcc(BERLIN) { occ ->
        val id = occ.server(eventText("u", "DTSTART;TZID=Nowhere/Unknown:20260310T090000", "DTEND;TZID=Nowhere/Unknown:20260310T100000", "SUMMARY:Unknown zone"))
        assertTrue(occ.rows(id).single().zone_dependent)
        occ.clock.setZone(NEW_YORK)
        assertEquals(setOf(id), occ.materializer.onTimeZoneChanged())
        assertEquals(utc("2026-03-10T13:00:00Z").toEpochMilli(), occ.rows(id).single().start_utc)
    }

    @Test
    fun `refresh also handles a zone change`() = withOcc(BERLIN) { occ ->
        val id = occ.server(eventText("d", "DTSTART;VALUE=DATE:20260310", "DTEND;VALUE=DATE:20260311", "SUMMARY:All day"))
        occ.clock.setZone(NEW_YORK)
        val result = occ.materializer.refresh()
        assertTrue(result.zoneChanged)
        assertEquals(setOf(id), result.rebuilt)
    }

    // ---- large objects, hostile input ----

    @Test
    fun `a large object is rebuilt from its file`() = withOcc(BERLIN, largeObjectBytes = 300) { occ ->
        val text = eventText("big", "DTSTART;VALUE=DATE:20260310", "DTEND;VALUE=DATE:20260311", "SUMMARY:Big", "X-FILL:" + "x".repeat(600))
        val id = occ.server(text)
        assertTrue(occ.store.storedObject(id)!!.largeContent)
        occ.clock.setZone(NEW_YORK)
        assertEquals(setOf(id), occ.materializer.onTimeZoneChanged())
        assertEquals(utc("2026-03-10T04:00:00Z").toEpochMilli(), occ.rows(id).single().start_utc)
    }

    @Test
    fun `a missing object file leaves the rows as they are and does not fail`() = withOcc(BERLIN, largeObjectBytes = 300) { occ ->
        val id = occ.server(eventText("big", "DTSTART;VALUE=DATE:20260310", "DTEND;VALUE=DATE:20260311", "SUMMARY:Big", "X-FILL:" + "x".repeat(600)))
        occ.env.objectsDir.listFiles()!!.forEach { it.delete() }
        val before = occ.rows(id)
        occ.clock.setZone(NEW_YORK)
        assertTrue(occ.materializer.onTimeZoneChanged().isEmpty())
        assertEquals(before, occ.rows(id))
    }

    @Test
    fun `a hostile rule is capped and does not hang the write`() = withOcc { occ ->
        val started = System.nanoTime()
        val secondly = occ.server(eventText("h1", "DTSTART:20260101T000000Z", "DTEND:20260101T000001Z", "SUMMARY:Every second", "RRULE:FREQ=SECONDLY"))
        val never = occ.server(eventText("h2", "DTSTART:20260101T000000Z", "DTEND:20260101T010000Z", "SUMMARY:Never", "RRULE:FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=30"))
        val elapsedMs = Duration.ofNanos(System.nanoTime() - started).toMillis()

        assertTrue(occ.rows(secondly).size in 1..5000)
        assertTrue(occ.rows(never).size <= 1)
        assertTrue(elapsedMs < 20_000, "took $elapsedMs ms")
    }

    @Test
    fun `calendar id of the rows is the calendar of the object`() = withOcc { occ ->
        val other = occ.addCalendar("Other")
        val id = occ.server(eventText("a", *meeting), calendarId = other)
        assertEquals(other.value, occ.rows(id).single().calendar_id)
        assertEquals(CalendarId(other.value), occ.store.occurrences(utc("2026-03-01T00:00:00Z"), utc("2026-04-01T00:00:00Z")).single().calendarId)
    }
}
