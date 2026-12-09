package de.lulurobb.nckalender.core.occurrence

import de.lulurobb.nckalender.core.store.DeleteOutcome
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.ical.recur.LibRecurExpander
import de.lulurobb.nckalender.ical.recur.RecurrenceExpander
import de.lulurobb.nckalender.ical.recur.RecurringEvent
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.model.ComponentType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Findings of the review of AP-12 part 2: incomplete rows, steps, range limit, first and last, texts, zone and tombstones. */
class OccurrenceReviewTest {

    private val march = utc("2026-03-01T00:00:00Z") to utc("2026-04-01T00:00:00Z")
    private val meeting = arrayOf("DTSTART:20260310T090000Z", "DTEND:20260310T100000Z", "SUMMARY:Meeting", "LOCATION:Room 1")

    private fun weekly(uid: String = "series", start: String = "20250106T090000Z") =
        eventText(uid, "DTSTART:$start", "DTEND:${start.substring(0, 9)}100000Z", "SUMMARY:Weekly", "RRULE:FREQ=WEEKLY")

    private fun ms(text: String): Long = utc(text).toEpochMilli()

    /** Throws for the series titled "Boom", else the normal expander. */
    private class BoomExpander(private val inner: RecurrenceExpander) : RecurrenceExpander {
        override fun expand(source: RecurringEvent, window: TimeWindow, deviceZone: ZoneId) =
            if (source.master.property("SUMMARY")?.text() == "Boom") throw IllegalStateException("boom") else inner.expand(source, window, deviceZone)
    }

    // ---- m1, m5: texts of rows ----

    @Test
    fun `m1 instances moved by a THISANDFUTURE override store the texts of that override`() = withOcc { occ ->
        val id = occ.server(
            calendarText(
                vevent("s", "DTSTART:20260302T090000Z", "DTEND:20260302T100000Z", "SUMMARY:Daily", "LOCATION:Room 1", "RRULE:FREQ=DAILY;COUNT=6"),
                vevent("s", "RECURRENCE-ID;RANGE=THISANDFUTURE:20260304T090000Z", "DTSTART:20260304T110000Z", "DTEND:20260304T120000Z", "SUMMARY:Later"),
            ),
        )
        val rows = occ.rows(id)
        assertEquals(6, rows.size)
        assertEquals(listOf(null, null, "Later", "Later", "Later", "Later"), rows.map { it.summary })
        assertTrue(rows.all { it.location == null }) // the range override has no LOCATION: inherited
        assertEquals(utc("2026-03-06T11:00:00Z").toEpochMilli(), rows[4].start_utc)

        val shown = occ.store.occurrences(march.first, march.second)
        assertEquals(listOf("Daily", "Daily", "Later", "Later", "Later", "Later"), shown.map { it.title })
        assertTrue(shown.all { it.location == "Room 1" })
    }

    @Test
    fun `m5 several standalone overrides each store their own title and location`() = withOcc { occ ->
        val id = occ.server(
            calendarText(
                vevent("s", "RECURRENCE-ID:20260304T090000Z", "DTSTART:20260304T090000Z", "DTEND:20260304T100000Z", "SUMMARY:First", "LOCATION:Room A"),
                vevent("s", "RECURRENCE-ID:20260311T090000Z", "DTSTART:20260311T090000Z", "DTEND:20260311T100000Z", "SUMMARY:Second", "LOCATION:Room B"),
            ),
        )
        assertEquals(2, occ.rows(id).size)
        val shown = occ.store.occurrences(march.first, march.second)
        assertEquals(listOf("First", "Second"), shown.map { it.title })
        assertEquals(listOf("Room A", "Room B"), shown.map { it.location })
    }

    @Test
    fun `a cancelled master hides the series even if an override was confirmed later`() = withOcc { occ ->
        val id = occ.server(
            calendarText(
                vevent("s", "DTSTART:20260302T090000Z", "DTEND:20260302T100000Z", "SUMMARY:Daily", "RRULE:FREQ=DAILY;COUNT=3", "STATUS:CANCELLED"),
                vevent("s", "RECURRENCE-ID:20260303T090000Z", "DTSTART:20260303T110000Z", "DTEND:20260303T120000Z", "SUMMARY:Moved"),
            ),
        )
        assertEquals(0, occ.rows(id).size)
        assertTrue(occ.store.occurrences(march.first, march.second).isEmpty())
        val derived = occ.store.storedObject(id)!!.derived
        assertNull(derived.firstStartUtc)
        assertNull(derived.lastEndUtc)
        // Window steps keep it hidden.
        occ.materializer.ensureCovered(utc("2029-06-01T00:00:00Z"), utc("2029-07-01T00:00:00Z"))
        assertEquals(0, occ.rows(id).size)
    }

    // ---- series shapes ----

    @Test
    fun `an RDATE series has rows for its dates and a last end`() = withOcc { occ ->
        val id = occ.server(eventText("r", *meeting, "RDATE:20260320T090000Z,20260325T090000Z"))
        assertEquals(listOf("20260310T090000Z", "20260320T090000Z", "20260325T090000Z"), occ.rows(id).map { it.recurrence_key })
        val derived = occ.store.storedObject(id)!!.derived
        assertTrue(derived.isRecurring)
        assertEquals(ms("2026-03-10T09:00:00Z"), derived.firstStartUtc)
        assertEquals(ms("2026-03-25T10:00:00Z"), derived.lastEndUtc)
    }

    @Test
    fun `an all-day EXDATE removes that day`() = withOcc { occ ->
        val id = occ.server(
            eventText("d", "DTSTART;VALUE=DATE:20260301", "DTEND;VALUE=DATE:20260302", "SUMMARY:Daily", "RRULE:FREQ=DAILY;COUNT=4", "EXDATE;VALUE=DATE:20260302"),
        )
        val rows = occ.rows(id)
        assertEquals(listOf("20260301", "20260303", "20260304"), rows.map { it.recurrence_key })
        assertTrue(rows.all { it.all_day })
    }

    @Test
    fun `an occurrence that crosses the end of the window has one row, also after the extension`() = withOcc { occ ->
        val id = occ.server(eventText("y", "DTSTART:20250131T120000Z", "DTEND:20250202T120000Z", "SUMMARY:Long", "RRULE:FREQ=YEARLY"))
        assertEquals("20280131T120000Z", occ.rows(id).last().recurrence_key) // starts before the end 2028-02-01, ends after it
        assertEquals(4, occ.rows(id).size)

        assertTrue(occ.materializer.ensureCovered(utc("2029-06-01T00:00:00Z"), utc("2029-07-01T00:00:00Z")))

        assertEquals(utc("2030-02-01T00:00:00Z"), occ.materializer.window()!!.to)
        assertEquals(6, occ.rows(id).size)
        assertEquals(6, occ.rows(id).map { it.recurrence_key }.toSet().size)
    }

    @Test
    fun `an occurrence that crosses the start of the window is found by the backward steps`() = withOcc { occ ->
        val id = occ.server(eventText("y", "DTSTART:20221231T120000Z", "DTEND:20230102T120000Z", "SUMMARY:Long", "RRULE:FREQ=YEARLY"))
        assertEquals("20241231T120000Z", occ.rows(id).first().recurrence_key) // overlaps 2025-01-01

        assertTrue(occ.materializer.ensureCovered(utc("2023-03-01T00:00:00Z"), utc("2023-04-01T00:00:00Z")))

        assertEquals(utc("2023-01-01T00:00:00Z"), occ.materializer.window()!!.from)
        assertEquals("20221231T120000Z", occ.rows(id).first().recurrence_key)
        assertEquals(6, occ.rows(id).size)
    }

    // ---- m2: zone change at the window edges ----

    @Test
    fun `m2 a zone change leaves no hole at the window ends for UTC series`() = withOcc(BERLIN) { occ ->
        val id = occ.server(eventText("u", "DTSTART:20260101T233000Z", "DTEND:20260102T003000Z", "SUMMARY:Late", "RRULE:FREQ=DAILY"))
        val window = occ.materializer.window()!!
        assertEquals(utc("2028-02-01T00:00:00Z"), window.to)
        val before = occ.rows(id)
        assertEquals(ms("2028-01-31T23:30:00Z"), before.last().start_utc) // inside the UTC window, in the last 14 hours

        occ.clock.setZone(NEW_YORK)
        occ.materializer.onTimeZoneChanged()

        assertEquals(before, occ.rows(id))
        assertEquals(window.copy(zone = NEW_YORK), occ.materializer.window())
        // The next step continues without a gap.
        occ.materializer.ensureCovered(utc("2029-06-01T00:00:00Z"), utc("2029-07-01T00:00:00Z"))
        val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.of(2026, 1, 1), LocalDate.of(2030, 2, 1))
        assertEquals(days, occ.rows(id).size.toLong())
    }

    // ---- m3: tombstones ----

    @Test
    fun `m3 a tombstone is extended like the others and resetToServer brings its rows back`() = withOcc { occ ->
        val id = occ.server(weekly())
        assertEquals(DeleteOutcome.TOMBSTONED, occ.store.deleteLocally(id, occ.clock.now()))

        occ.materializer.ensureCovered(utc("2029-06-01T00:00:00Z"), utc("2029-07-01T00:00:00Z"))
        assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2030, 2, 1)), occ.rows(id).size.toLong())
        assertTrue(occ.store.occurrences(utc("2029-06-01T00:00:00Z"), utc("2029-07-01T00:00:00Z")).isEmpty()) // hidden

        // Something removed the rows meanwhile (an old database): the reset writes them again, through the listener.
        occ.db.occurrenceQueries.deleteOccurrencesOfObject(id.value)
        assertTrue(occ.store.resetToServer(id))

        assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2030, 2, 1)), occ.rows(id).size.toLong())
        assertEquals(4, occ.store.occurrences(utc("2029-06-01T00:00:00Z"), utc("2029-07-01T00:00:00Z")).size) // visible again
    }

    // ---- findings 2 and 3: steps, limit, marker ----

    @Test
    fun `every step is its own transaction, a stop after a step leaves a consistent smaller window`() = withOcc { occ ->
        val id = occ.server(weekly())
        var steps = 0

        val grew = occ.materializer.coverRange(utc("2031-06-01T00:00:00Z"), utc("2031-07-01T00:00:00Z"), { steps < 1 }) { steps++ }

        assertTrue(grew)
        assertEquals(utc("2029-02-01T00:00:00Z"), occ.materializer.window()!!.to)
        assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2029, 2, 1)), occ.rows(id).size.toLong())
        // Later the rest follows.
        assertTrue(occ.materializer.ensureCovered(utc("2031-06-01T00:00:00Z"), utc("2031-07-01T00:00:00Z")))
        assertEquals(utc("2032-02-01T00:00:00Z"), occ.materializer.window()!!.to)
        assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2032, 2, 1)), occ.rows(id).size.toLong())
    }

    @Test
    fun `a second extension between two steps finishes the work and the first one does not repeat it`() = withOcc { occ ->
        val id = occ.server(weekly())
        val from = utc("2031-06-01T00:00:00Z")
        val to = utc("2031-07-01T00:00:00Z")
        var nested = 0

        val grew = occ.materializer.coverRange(from, to, { true }) {
            if (nested++ == 0) assertTrue(occ.materializer.ensureCovered(from, to))
        }

        assertTrue(grew)
        assertEquals(1, nested)
        assertEquals(utc("2032-02-01T00:00:00Z"), occ.materializer.window()!!.to)
        assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2032, 2, 1)), occ.rows(id).size.toLong())
        assertFalse(occ.materializer.ensureCovered(from, to))
    }

    @Test
    fun `a write between two steps is filled by the following steps`() = withOcc { occ ->
        occ.server(weekly())
        var other: de.lulurobb.nckalender.model.ObjectId? = null

        occ.materializer.coverRange(utc("2031-06-01T00:00:00Z"), utc("2031-07-01T00:00:00Z"), { true }) {
            if (other == null) {
                // The sync writes a new series while the window is at 2029-02-01: its rows reach that end only.
                other = occ.server(weekly("other"))
                assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2029, 2, 1)), occ.rows(other!!).size.toLong())
            }
        }

        assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2032, 2, 1)), occ.rows(other!!).size.toLong())
    }

    @Test
    fun `finding 3 a series the expander cuts off is marked incomplete, a new write recomputes the marker`() =
        withOcc(expanderOf = { LibRecurExpander(it, maxOccurrences = 50) }) { occ ->
            val id = occ.server(weekly())
            assertEquals(50, occ.rows(id).size)
            assertTrue(occ.incomplete(id))
            assertFalse(occ.incomplete(occ.server(eventText("m", *meeting))))

            occ.store.applyLocalEdit(id, eventText("series", *meeting), ObjectDerived(), occ.clock.now())

            assertFalse(occ.incomplete(id))
        }

    @Test
    fun `finding 3 a window step that is cut off marks the object`() =
        withOcc(expanderOf = { LibRecurExpander(it, maxOccurrences = 200) }) { occ ->
            val id = occ.server(eventText("d", "DTSTART:20280101T090000Z", "DTEND:20280101T100000Z", "SUMMARY:Daily", "RRULE:FREQ=DAILY"))
            assertFalse(occ.incomplete(id)) // 31 days in the initial window
            occ.materializer.ensureCovered(utc("2028-06-01T00:00:00Z"), utc("2028-07-01T00:00:00Z"))
            assertTrue(occ.incomplete(id)) // 366 days in the step
            assertEquals(31 + 200, occ.rows(id).size)
        }

    @Test
    fun `an invalid rule marks the object`() = withOcc { occ ->
        val id = occ.server(eventText("i", *meeting, "RRULE:FREQ=NOPE"))
        assertTrue(occ.incomplete(id))
    }

    @Test
    fun `m14 an exception of the expander inside a write gives no rows and the marker, not a rollback`() =
        withOcc(expanderOf = { BoomExpander(LibRecurExpander(it)) }) { occ ->
            val boom = occ.server(eventText("b", "DTSTART:20260310T090000Z", "DTEND:20260310T100000Z", "SUMMARY:Boom", "RRULE:FREQ=DAILY"))
            assertNotNull(occ.store.storedObject(boom))
            assertEquals(0, occ.rows(boom).size)
            assertTrue(occ.incomplete(boom))

            val good = occ.server(eventText("g", *meeting))
            assertEquals(1, occ.rows(good).size)
            assertFalse(occ.incomplete(good))

            // A window step with the same object does not fail either.
            assertTrue(occ.materializer.ensureCovered(utc("2029-06-01T00:00:00Z"), utc("2029-07-01T00:00:00Z")))
            assertEquals(0, occ.rows(boom).size)
            assertEquals(1, occ.rows(good).size)
        }

    // ---- m6: first and last ----

    @Test
    fun `m6 the first start skips excluded instances, also for a series that started before the window`() = withOcc { occ ->
        val inWindow = occ.server(eventText("a", "DTSTART:20250106T090000Z", "DTEND:20250106T100000Z", "SUMMARY:A", "RRULE:FREQ=WEEKLY", "EXDATE:20250106T090000Z"))
        assertEquals(ms("2025-01-13T09:00:00Z"), occ.store.storedObject(inWindow)!!.derived.firstStartUtc)

        val excluded = (1..6).joinToString(",") { "2020010${it}T090000Z" }
        val old = occ.server(eventText("b", "DTSTART:20200101T090000Z", "DTEND:20200101T100000Z", "SUMMARY:B", "RRULE:FREQ=DAILY", "EXDATE:$excluded"))
        val derived = occ.store.storedObject(old)!!.derived
        assertEquals(ms("2020-01-07T09:00:00Z"), derived.firstStartUtc)
        assertNull(derived.lastEndUtc)
    }

    @Test
    fun `m6 a finite series far from the window has first and last but no rows, a long one has its last end`() = withOcc { occ ->
        val past = occ.server(eventText("p", "DTSTART:20190102T090000Z", "DTEND:20190102T100000Z", "SUMMARY:Past", "RRULE:FREQ=DAILY;COUNT=3"))
        assertEquals(0, occ.rows(past).size)
        assertEquals(ms("2019-01-02T09:00:00Z"), occ.store.storedObject(past)!!.derived.firstStartUtc)
        assertEquals(ms("2019-01-04T10:00:00Z"), occ.store.storedObject(past)!!.derived.lastEndUtc)

        val until = occ.server(eventText("u", "DTSTART:20250106T090000Z", "DTEND:20250106T100000Z", "SUMMARY:Until", "RRULE:FREQ=WEEKLY;UNTIL=20400101T000000Z"))
        val n = weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2040, 1, 1))
        val last = utc("2025-01-06T10:00:00Z").plusSeconds(7 * 86_400L * (n - 1))
        assertEquals(last.toEpochMilli(), occ.store.storedObject(until)!!.derived.lastEndUtc)
        assertEquals(weeklyCount(LocalDate.of(2025, 1, 6), LocalDate.of(2028, 2, 1)), occ.rows(until).size.toLong())
    }

    @Test
    fun `m6 an event without rows has no first and no last`() = withOcc { occ ->
        val id = occ.server(eventText("c", *meeting, "STATUS:CANCELLED"), )
        assertNull(occ.store.storedObject(id)!!.derived.firstStartUtc)
        assertNull(occ.store.storedObject(id)!!.derived.lastEndUtc)
    }

    // ---- m7, m8 ----

    @Test
    fun `m7 an object that is not an event keeps its event specific columns`() = withOcc { occ ->
        val todo = calendarText("BEGIN:VTODO\r\nUID:t\r\nDTSTAMP:20260101T000000Z\r\nSUMMARY:Task\r\nDTSTART:20260310T090000Z\r\nEND:VTODO")
        val id = occ.store.insertServerObject(
            occ.calendar, "/cal/todo.ics", "t", ComponentType.VTODO, "\"e\"", todo, ObjectDerived("old", null, null, true, true, 5L, 6L), occ.clock.now(),
        )
        val derived = occ.store.storedObject(id)!!.derived
        assertEquals("Task", derived.summary)
        assertTrue(derived.isRecurring)
        assertTrue(derived.isInvitation)
        assertEquals(5L, derived.firstStartUtc)
        assertEquals(6L, derived.lastEndUtc)
        assertEquals(0, occ.rows(id).size)
    }

    @Test
    fun `m8 rebuildAll recomputes the invitation flag after the addresses changed`() = withOcc { occ ->
        val invited = occ.server(eventText("i", *meeting, "ORGANIZER:mailto:boss@example.org", "ATTENDEE;PARTSTAT=NEEDS-ACTION:mailto:me@example.org"))
        assertFalse(occ.store.storedObject(invited)!!.derived.isInvitation)

        occ.account("me@example.org")
        assertEquals(1, occ.materializer.rebuildAll())

        assertTrue(occ.store.storedObject(invited)!!.derived.isInvitation)
    }

    @Test
    fun `rebuildAll works in batches over many objects`() = withOcc { occ ->
        repeat(120) { occ.server(eventText("e$it", *meeting)) }
        assertEquals(120, occ.materializer.rebuildAll())
        assertEquals(120L, occ.rowCount())
    }

    @Test
    fun `a window that cannot be extended because of a missing file does not fail the step`() = withOcc(largeObjectBytes = 300) { occ ->
        val id = occ.server(eventText("big", "DTSTART:20250106T090000Z", "DTEND:20250106T100000Z", "SUMMARY:Big", "RRULE:FREQ=WEEKLY", "X-FILL:" + "x".repeat(600)))
        occ.env.objectsDir.listFiles()!!.forEach { it.delete() }
        val before = occ.rows(id).size
        assertTrue(occ.materializer.ensureCovered(utc("2029-06-01T00:00:00Z"), utc("2029-07-01T00:00:00Z")))
        assertEquals(before, occ.rows(id).size)
        assertEquals(utc("2030-02-01T00:00:00Z"), occ.materializer.window()!!.to)
    }

    @Test
    fun `the limit moves with the date`() = withOcc { occ ->
        occ.clock.set(Instant.parse("2030-07-20T10:00:00Z"))
        assertEquals(MaterializationLimit(utc("2020-07-01T00:00:00Z"), utc("2040-08-01T00:00:00Z")), occ.materializer.limit())
    }
}
