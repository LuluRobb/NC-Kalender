package de.lulurobb.nckalender.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 5.4 selectInRange, 5.3 occurrence rows. Range under test: [10 h, 20 h). */
class OccurrenceQueriesTest {

    private val from = 10 * HOUR
    private val to = 20 * HOUR

    /** Adds one single event titled [label] and returns nothing; the title comes from the object. */
    private fun TestDb.event(calendarId: Long, label: String, start: Long, end: Long, allDay: Boolean = false) {
        val objectId = db.addObject(calendarId, href = "/cal/$label.ics", uid = label, summary = label)
        db.addOccurrence(objectId, calendarId, start, end, allDay = allDay)
    }

    private fun TestDb.titles(): List<String?> =
        db.occurrenceQueries.selectInRange(from = from, to = to).executeAsList().map { it.title }

    @Test
    fun `range boundaries are start before to and end after from`() = withDb { t ->
        val cal = t.db.addCalendar()
        t.event(cal, "inside", 12 * HOUR, 13 * HOUR)
        t.event(cal, "ends-at-from", 9 * HOUR, 10 * HOUR)
        t.event(cal, "starts-at-to", 20 * HOUR, 21 * HOUR)
        t.event(cal, "ends-at-to", 19 * HOUR, 20 * HOUR)
        t.event(cal, "starts-at-from", 10 * HOUR, 11 * HOUR)
        t.event(cal, "spans-all", 5 * HOUR, 25 * HOUR)
        t.event(cal, "before", 1 * HOUR, 2 * HOUR)
        t.event(cal, "after", 30 * HOUR, 31 * HOUR)
        assertEquals(
            listOf("spans-all", "starts-at-from", "inside", "ends-at-to"),
            t.titles(),
        )
    }

    @Test
    fun `an occurrence of length zero is inside at from and outside at to`() = withDb { t ->
        val cal = t.db.addCalendar()
        t.event(cal, "zero-at-from", from, from)
        t.event(cal, "zero-before-from", from - 1, from - 1)
        t.event(cal, "zero-inside", 15 * HOUR, 15 * HOUR)
        t.event(cal, "zero-at-to", to, to)
        assertEquals(listOf("zero-at-from", "zero-inside"), t.titles())
    }

    @Test
    fun `all-day rows come first then by start and longer first`() = withDb { t ->
        val cal = t.db.addCalendar()
        t.event(cal, "timed-early", 11 * HOUR, 12 * HOUR)
        t.event(cal, "timed-long", 12 * HOUR, 18 * HOUR)
        t.event(cal, "timed-short", 12 * HOUR, 13 * HOUR)
        t.event(cal, "all-day-b", 12 * HOUR, 18 * HOUR, allDay = true)
        t.event(cal, "all-day-a", 10 * HOUR, 19 * HOUR, allDay = true)
        assertEquals(
            listOf("all-day-a", "all-day-b", "timed-early", "timed-long", "timed-short"),
            t.titles(),
        )
    }

    @Test
    fun `title and location come from the override or else from the object`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, summary = "Series title", location = "Series place", isRecurring = true)
        t.db.addOccurrence(obj, cal, 11 * HOUR, 12 * HOUR, recurrenceKey = "")
        t.db.addOccurrence(
            obj, cal, 13 * HOUR, 14 * HOUR, recurrenceKey = "20260101T130000Z",
            summary = "Moved title", location = null, isOverride = true,
        )
        t.db.addOccurrence(
            obj, cal, 15 * HOUR, 16 * HOUR, recurrenceKey = "20260102T150000Z",
            summary = null, location = "Other place", isOverride = true,
        )
        val rows = t.db.occurrenceQueries.selectInRange(from = from, to = to).executeAsList()
        assertEquals(listOf("Series title", "Moved title", "Series title"), rows.map { it.title })
        assertEquals(listOf("Series place", "Series place", "Other place"), rows.map { it.location })
    }

    @Test
    fun `a missing title stays null`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, summary = null, location = null)
        t.db.addOccurrence(obj, cal, 11 * HOUR, 12 * HOUR)
        val row = t.db.occurrenceQueries.selectInRange(from = from, to = to).executeAsOne()
        assertNull(row.title)
        assertNull(row.location)
    }

    @Test
    fun `hidden calendars and tombstones are not listed`() = withDb { t ->
        val visible = t.db.addCalendar(href = "/cal/visible/", name = "Visible")
        val hidden = t.db.addCalendar(href = "/cal/hidden/", name = "Hidden", hidden = true)
        t.event(visible, "shown", 11 * HOUR, 12 * HOUR)
        t.event(hidden, "in-hidden-calendar", 11 * HOUR, 12 * HOUR)
        t.event(visible, "tombstone", 11 * HOUR, 12 * HOUR)
        val tomb = t.db.calendarObjectQueries.selectObjectIdByHref(visible, "/cal/tombstone.ics").executeAsOne()
        t.db.calendarObjectQueries.markObjectDeleted(updatedAt = 5, id = tomb)
        assertEquals(listOf("shown"), t.titles())

        t.db.calendarQueries.updateCalendarHidden(hidden = false, id = hidden)
        assertEquals(setOf("shown", "in-hidden-calendar"), t.titles().toSet())
    }

    @Test
    fun `calendar color rights and object flags are part of the row`() = withDb { t ->
        val cal = t.db.addCalendar(canModify = false)
        t.db.calendarQueries.updateCalendarColorOverride(colorOverride = 0xFF112233, id = cal)
        val obj = t.db.addObject(cal, state = "PENDING", isRecurring = true)
        t.db.addOccurrence(obj, cal, 11 * HOUR, 12 * HOUR)
        val row = t.db.occurrenceQueries.selectInRange(from = from, to = to).executeAsOne()
        assertEquals(0xFF112233, row.color_override)
        assertEquals(0xFF3366CC, row.server_color)
        assertEquals(false, row.can_modify)
        assertEquals("PENDING", row.state)
        assertEquals(true, row.is_recurring)
        assertEquals(false, row.is_invitation)
    }

    @Test
    fun `replacing the rows of an object leaves other objects alone`() = withDb { t ->
        val cal = t.db.addCalendar()
        val a = t.db.addObject(cal, href = "/cal/a.ics", uid = "a", summary = "A", isRecurring = true)
        val b = t.db.addObject(cal, href = "/cal/b.ics", uid = "b", summary = "B")
        t.db.addOccurrence(a, cal, 11 * HOUR, 12 * HOUR, recurrenceKey = "k1")
        t.db.addOccurrence(a, cal, 13 * HOUR, 14 * HOUR, recurrenceKey = "k2")
        t.db.addOccurrence(b, cal, 15 * HOUR, 16 * HOUR)

        t.db.transaction {
            t.db.occurrenceQueries.deleteOccurrencesOfObject(a)
            t.db.addOccurrence(a, cal, 17 * HOUR, 18 * HOUR, recurrenceKey = "k3")
        }
        assertEquals(listOf("k3"), t.db.occurrenceQueries.selectOccurrencesOfObject(a).executeAsList().map { it.recurrence_key })
        assertEquals(1, t.db.occurrenceQueries.selectOccurrencesOfObject(b).executeAsList().size)
    }

    @Test
    fun `selectOccurrence returns one occurrence with title via coalesce`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, uid = "series-1", summary = "Series", location = "Room", isRecurring = true)
        t.db.addOccurrence(obj, cal, 11 * HOUR, 12 * HOUR, recurrenceKey = "k1", summary = "Special", isOverride = true)
        val row = t.db.occurrenceQueries.selectOccurrence(obj, "k1").executeAsOne()
        assertEquals("Special", row.title)
        assertEquals("Room", row.location)
        assertEquals("series-1", row.uid)
        assertEquals(true, row.is_override)
        assertNull(t.db.occurrenceQueries.selectOccurrence(obj, "other").executeAsOneOrNull())
    }

    @Test
    fun `zone dependent objects are found for the zone change`() = withDb { t ->
        val cal = t.db.addCalendar()
        val timed = t.db.addObject(cal, href = "/cal/t.ics", uid = "t")
        val allDay = t.db.addObject(cal, href = "/cal/d.ics", uid = "d")
        t.db.addOccurrence(timed, cal, 11 * HOUR, 12 * HOUR)
        t.db.addOccurrence(allDay, cal, 0, DAY_MS, allDay = true)
        assertEquals(listOf(allDay), t.db.occurrenceQueries.selectZoneDependentObjectIds().executeAsList())
    }

    @Test
    fun `the expansion window is a single row that can be moved`() = withDb { t ->
        assertNull(t.db.occurrenceQueries.selectExpansionWindow().executeAsOneOrNull())
        t.db.occurrenceQueries.upsertExpansionWindow(fromUtc = 1, toUtc = 2, zoneId = "Europe/Berlin")
        t.db.occurrenceQueries.upsertExpansionWindow(fromUtc = 1, toUtc = 5, zoneId = "UTC")
        val window = t.db.occurrenceQueries.selectExpansionWindow().executeAsOne()
        assertEquals(5L, window.to_utc)
        assertEquals("UTC", window.zone_id)
        assertEquals(1L, t.count("expansion_window"))
    }

    @Test
    fun `the range query is served by an index on start_utc`() = withDb { t ->
        val plan = StringBuilder()
        t.driver.executeQuery(
            identifier = null,
            sql = "EXPLAIN QUERY PLAN SELECT object_id FROM occurrence WHERE start_utc < 10 AND (end_utc > 5 OR start_utc >= 5)",
            mapper = { cursor ->
                while (cursor.next().value) plan.append(cursor.getString(3)).append('\n')
                app.cash.sqldelight.db.QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        assertTrue(plan.contains("occurrence_start") || plan.contains("occurrence_end"), "plan: $plan")
    }
}
