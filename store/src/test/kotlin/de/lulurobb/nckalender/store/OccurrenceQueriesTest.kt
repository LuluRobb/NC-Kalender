package de.lulurobb.nckalender.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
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

    /** The statement text of selectInRange as it is in the .sq file, with literal bounds instead of parameters. */
    private fun selectInRangeSql(): String {
        val file = java.io.File("src/main/sqldelight/de/lulurobb/nckalender/store/db/Occurrence.sq")
        val lines = file.readLines()
        val begin = lines.indexOfFirst { it.trim() == "selectInRange:" }
        assertTrue(begin >= 0, "selectInRange not found")
        val body = mutableListOf<String>()
        for (line in lines.drop(begin + 1)) {
            val code = line.substringBefore("--")
            body += code
            if (code.trimEnd().endsWith(";")) break
        }
        return body.joinToString("\n").trim().removeSuffix(";").replace(":from", "100").replace(":to", "200")
    }

    @Test
    fun `the real range query uses the start index for the first branch and the end index for the second`() = withDb { t ->
        val plan = StringBuilder()
        t.driver.executeQuery(
            identifier = null,
            sql = "EXPLAIN QUERY PLAN " + selectInRangeSql(),
            mapper = { cursor ->
                while (cursor.next().value) plan.append(cursor.getString(3)).append('\n')
                app.cash.sqldelight.db.QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        // Both branches search the occurrence table through an index range; none of them scans it.
        assertTrue(Regex("SEARCH \\w+ USING (COVERING )?INDEX occurrence_start_end\\b").containsMatchIn(plan), "plan: $plan")
        assertTrue(Regex("SEARCH \\w+ USING (COVERING )?INDEX occurrence_end\\b").containsMatchIn(plan), "plan: $plan")
        assertTrue(plan.lines().none { Regex("SCAN (o|occurrence)\\b").containsMatchIn(it) }, "plan: $plan")
    }

    @Test
    fun `an occurrence that started long before from and is still running is found through the end branch`() = withDb { t ->
        val cal = t.db.addCalendar()
        t.event(cal, "long-running", 0, 15 * HOUR)
        t.event(cal, "ended-before", 0, 9 * HOUR)
        t.event(cal, "starts-at-from-too", from, 12 * HOUR)
        assertEquals(listOf("long-running", "starts-at-from-too"), t.titles())
    }

    @Test
    fun `a multi-day all-day row ending exactly at from is excluded and one reaching into the range is included`() = withDb { t ->
        val cal = t.db.addCalendar()
        t.event(cal, "ends-at-from", 7 * HOUR, from, allDay = true)
        t.event(cal, "reaches-in", 7 * HOUR, from + 1, allDay = true)
        t.event(cal, "starts-at-to", to, to + 3 * HOUR, allDay = true)
        assertEquals(listOf("reaches-in"), t.titles())
    }

    @Test
    fun `equal rows come back in a stable order by object and key`() = withDb { t ->
        val cal = t.db.addCalendar()
        val b = t.db.addObject(cal, href = "/cal/b.ics", uid = "b", summary = "B")
        val a = t.db.addObject(cal, href = "/cal/a.ics", uid = "a", summary = "A", isRecurring = true)
        t.db.addOccurrence(b, cal, 12 * HOUR, 13 * HOUR)
        t.db.addOccurrence(a, cal, 12 * HOUR, 13 * HOUR, recurrenceKey = "k2")
        t.db.addOccurrence(a, cal, 12 * HOUR, 13 * HOUR, recurrenceKey = "k1")
        val rows = t.db.occurrenceQueries.selectInRange(from = from, to = to).executeAsList()
        assertEquals(listOf(b to "", a to "k1", a to "k2"), rows.map { it.object_id to it.recurrence_key })
    }

    @Test
    fun `an override with an empty string hides the value of the object, NULL inherits it`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, summary = "Series title", location = "Series place", isRecurring = true)
        t.db.addOccurrence(obj, cal, 11 * HOUR, 12 * HOUR, recurrenceKey = "k1", summary = "", location = "", isOverride = true)
        t.db.addOccurrence(obj, cal, 13 * HOUR, 14 * HOUR, recurrenceKey = "k2", summary = null, location = null, isOverride = true)
        val rows = t.db.occurrenceQueries.selectInRange(from = from, to = to).executeAsList()
        assertEquals(listOf("", "Series title"), rows.map { it.title })
        assertEquals(listOf("", "Series place"), rows.map { it.location })
    }

    @Test
    fun `an occurrence that ends before it starts is rejected`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        assertFails { t.db.addOccurrence(obj, cal, startUtc = 10 * HOUR, endUtc = 10 * HOUR - 1) }
        assertFails {
            t.db.occurrenceQueries.insertOccurrence(
                objectId = obj, recurrenceKey = "", calendarId = cal, startUtc = 1, endUtc = 2, allDay = true,
                startDay = 5, endDay = 4, zoneDependent = true, zoneId = null, summary = null, location = null, isOverride = false,
            )
        }
        assertEquals(0L, t.count("occurrence"))
    }

    @Test
    fun `the zone of an occurrence round-trips for zoned, UTC and floating rows`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, isRecurring = true)
        t.db.addOccurrence(obj, cal, 11 * HOUR, 12 * HOUR, recurrenceKey = "london", zoneId = "Europe/London")
        t.db.addOccurrence(obj, cal, 12 * HOUR, 13 * HOUR, recurrenceKey = "utc", zoneId = "UTC")
        t.db.addOccurrence(obj, cal, 13 * HOUR, 14 * HOUR, recurrenceKey = "floating", zoneId = null)
        val expected = mapOf("london" to "Europe/London", "utc" to "UTC", "floating" to null)

        val inRange = t.db.occurrenceQueries.selectInRange(from = from, to = to).executeAsList()
        assertEquals(expected, inRange.associate { it.recurrence_key to it.zone_id })
        val ofObject = t.db.occurrenceQueries.selectOccurrencesOfObject(obj).executeAsList()
        assertEquals(expected, ofObject.associate { it.recurrence_key to it.zone_id })
        for ((key, zone) in expected) {
            assertEquals(zone, t.db.occurrenceQueries.selectOccurrence(obj, key).executeAsOne().zone_id)
        }
    }
}
