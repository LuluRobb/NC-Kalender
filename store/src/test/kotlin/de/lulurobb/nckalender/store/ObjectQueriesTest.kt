package de.lulurobb.nckalender.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull

class ObjectQueriesTest {

    @Test
    fun `href is unique per calendar but may repeat in another calendar`() = withDb { t ->
        val a = t.db.addCalendar(href = "/cal/a/")
        val b = t.db.addCalendar(href = "/cal/b/")
        t.db.addObject(a, href = "/shared/e.ics", uid = "u1")
        assertFails { t.db.addObject(a, href = "/shared/e.ics", uid = "u2") }
        t.db.addObject(b, href = "/shared/e.ics", uid = "u1")
        assertEquals(2L, t.count("calendar_object"))
    }

    @Test
    fun `objectContent is the only read of the raw text`() = withDb { t ->
        val cal = t.db.addCalendar()
        val small = t.db.addObject(cal, href = "/cal/s.ics", uid = "s", ics = "BEGIN:VCALENDAR")
        val big = t.db.addObject(cal, href = "/cal/b.ics", uid = "b", ics = null)
        t.execute("UPDATE calendar_object SET ics_file = 'objects/$big.ics' WHERE id = $big")
        val s = t.db.calendarObjectQueries.objectContent(small).executeAsOne()
        assertEquals("BEGIN:VCALENDAR", s.ics)
        assertNull(s.ics_file)
        val b = t.db.calendarObjectQueries.objectContent(big).executeAsOne()
        assertNull(b.ics)
        assertEquals("objects/$big.ics", b.ics_file)
    }

    @Test
    fun `objects are found by uid across calendars`() = withDb { t ->
        val a = t.db.addCalendar(href = "/cal/a/")
        val b = t.db.addCalendar(href = "/cal/b/")
        t.db.addObject(a, href = "/cal/a/1.ics", uid = "same")
        t.db.addObject(b, href = "/cal/b/1.ics", uid = "same", state = "PENDING", etag = null)
        t.db.addObject(b, href = "/cal/b/2.ics", uid = "other")
        val rows = t.db.calendarObjectQueries.objectsByUid("same").executeAsList()
        assertEquals(setOf(a, b), rows.map { it.calendar_id }.toSet())
    }

    @Test
    fun `a local edit raises local_version and sets PENDING but keeps a conflict blocked`() = withDb { t ->
        val cal = t.db.addCalendar()
        val clean = t.db.addObject(cal, href = "/cal/c.ics", uid = "c", state = "CLEAN", localVersion = 0)
        val rejected = t.db.addObject(cal, href = "/cal/r.ics", uid = "r", state = "PENDING")
        t.db.calendarObjectQueries.markObjectRejectedIfVersion(rejectStatus = 422, id = rejected, localVersion = 0)
        val conflict = t.db.addObject(cal, href = "/cal/k.ics", uid = "k", state = "CONFLICT")

        for (id in listOf(clean, rejected, conflict)) {
            t.db.calendarObjectQueries.updateObjectLocalEdit(
                ics = "NEW", icsFile = null, summary = "Edited", location = null, description = null,
                isRecurring = false, isInvitation = false, firstStartUtc = 1, lastEndUtc = 2, updatedAt = 50, id = id,
            )
        }
        val rows = listOf(clean, rejected, conflict).map { t.db.calendarObjectQueries.selectObjectById(it).executeAsOne() }
        assertEquals(listOf("PENDING", "PENDING", "CONFLICT"), rows.map { it.state })
        assertEquals(listOf(1L, 1L, 1L), rows.map { it.local_version })
        assertNull(rows[1].reject_status)
        assertEquals("Edited", rows[0].summary)
        assertEquals("NEW", t.db.calendarObjectQueries.objectContent(clean).executeAsOne().ics)
    }

    @Test
    fun `markObjectDeleted makes a tombstone`() = withDb { t ->
        val cal = t.db.addCalendar()
        val id = t.db.addObject(cal)
        t.db.calendarObjectQueries.markObjectDeleted(updatedAt = 9, id = id)
        val row = t.db.calendarObjectQueries.selectObjectById(id).executeAsOne()
        assertEquals(true, row.deleted)
        assertEquals("PENDING", row.state)
        assertEquals(1L, row.local_version)
    }

    @Test
    fun `replaceObjectFromServer resets the object to CLEAN and keeps local_version`() = withDb { t ->
        val cal = t.db.addCalendar()
        val id = t.db.addObject(cal, state = "CONFLICT", localVersion = 3)
        t.db.calendarObjectQueries.markObjectDeleted(updatedAt = 9, id = id)
        t.db.calendarObjectQueries.replaceObjectFromServer(
            uid = "uid-1", component = "VEVENT", etag = "\"server\"", ics = "SERVER", icsFile = null, summary = "Server title",
            location = null, description = null, isRecurring = true, isInvitation = true, firstStartUtc = 5, lastEndUtc = null,
            updatedAt = 77, id = id,
        )
        val row = t.db.calendarObjectQueries.selectObjectById(id).executeAsOne()
        assertEquals("CLEAN", row.state)
        assertEquals(false, row.deleted)
        assertEquals("\"server\"", row.etag)
        assertEquals(4L, row.local_version)
        assertEquals(true, row.is_recurring)
        assertNull(row.last_end_utc)
    }

    @Test
    fun `markObjectCleanIfVersion only cleans an unchanged object`() = withDb { t ->
        val cal = t.db.addCalendar()
        val id = t.db.addObject(cal, state = "PENDING", localVersion = 2)
        t.db.calendarObjectQueries.markObjectCleanIfVersion(localVersion = 1, id = id)
        assertEquals("PENDING", t.db.calendarObjectQueries.selectObjectById(id).executeAsOne().state)
        t.db.calendarObjectQueries.markObjectCleanIfVersion(localVersion = 2, id = id)
        assertEquals("CLEAN", t.db.calendarObjectQueries.selectObjectById(id).executeAsOne().state)
    }

    @Test
    fun `counts for sync hint and logout`() = withDb { t ->
        val cal = t.db.addCalendar()
        t.db.addObject(cal, href = "/cal/1.ics", uid = "1", state = "CLEAN")
        t.db.addObject(cal, href = "/cal/2.ics", uid = "2", state = "PENDING")
        t.db.addObject(cal, href = "/cal/3.ics", uid = "3", state = "CONFLICT")
        val rejected = t.db.addObject(cal, href = "/cal/4.ics", uid = "4", summary = "Rejected one", state = "PENDING")
        t.db.calendarObjectQueries.markObjectRejectedIfVersion(rejectStatus = 413, id = rejected, localVersion = 0)
        assertEquals(3L, t.db.calendarObjectQueries.unsyncedCount().executeAsOne())
        assertEquals(3L, t.db.calendarObjectQueries.unsyncedCountOfCalendar(cal).executeAsOne())
        assertEquals(1L, t.db.calendarObjectQueries.rejectedCount().executeAsOne())
        val list = t.db.calendarObjectQueries.selectRejectedObjects().executeAsList()
        assertEquals(listOf("Rejected one"), list.map { it.summary })
        assertEquals(listOf(413L), list.map { it.reject_status })
        assertEquals(listOf("Work"), list.map { it.calendar_name })
    }

    @Test
    fun `object sync info lists what the local side knows`() = withDb { t ->
        val cal = t.db.addCalendar()
        val other = t.db.addCalendar(href = "/cal/other/")
        t.db.addObject(cal, href = "/cal/1.ics", uid = "1", etag = "\"a\"")
        t.db.addObject(cal, href = "/cal/2.ics", uid = "2", etag = null, state = "PENDING")
        t.db.addObject(other, href = "/other/1.ics", uid = "3")
        val info = t.db.calendarObjectQueries.selectObjectSyncInfo(cal).executeAsList()
        assertEquals(setOf("/cal/1.ics", "/cal/2.ics"), info.map { it.href }.toSet())
    }

    @Test
    fun `href change and ever_sent`() = withDb { t ->
        val cal = t.db.addCalendar()
        val id = t.db.addObject(cal, href = "/cal/old.ics")
        t.db.calendarObjectQueries.setObjectHref(href = "/cal/new.ics", id = id)
        t.db.calendarObjectQueries.setObjectEverSent(id)
        val row = t.db.calendarObjectQueries.selectObjectByHref(cal, "/cal/new.ics").executeAsOne()
        assertEquals(id, row.id)
        assertEquals(true, row.ever_sent)
        assertNull(t.db.calendarObjectQueries.selectObjectByHref(cal, "/cal/old.ics").executeAsOneOrNull())
    }

    @Test
    fun `event object ids skip tombstones and other components`() = withDb { t ->
        val cal = t.db.addCalendar()
        val live = t.db.addObject(cal, href = "/cal/1.ics", uid = "1", isRecurring = true)
        val tomb = t.db.addObject(cal, href = "/cal/2.ics", uid = "2")
        t.db.calendarObjectQueries.markObjectDeleted(updatedAt = 1, id = tomb)
        val todo = t.db.addObject(cal, href = "/cal/3.ics", uid = "3")
        t.execute("UPDATE calendar_object SET component = 'VTODO' WHERE id = $todo")
        assertEquals(listOf(live), t.db.calendarObjectQueries.selectEventObjectIds().executeAsList())
        assertEquals(listOf(live), t.db.calendarObjectQueries.selectRecurringEventObjectIds().executeAsList())
    }

    private fun TestDb.state(id: Long) = db.calendarObjectQueries.selectObjectById(id).executeAsOne()

    private fun TestDb.replaceFromServerIfVersion(id: Long, localVersion: Long) {
        db.calendarObjectQueries.replaceObjectFromServerIfVersion(
            uid = "uid-1", component = "VEVENT", etag = "\"reloaded\"", ics = "RELOADED", icsFile = null,
            summary = "Reloaded", location = null, description = null, isRecurring = false, isInvitation = false,
            firstStartUtc = null, lastEndUtc = null, updatedAt = 90, localVersion = localVersion, id = id,
        )
    }

    @Test
    fun `a rejection applies only to the version that was sent and only from PENDING`() = withDb { t ->
        val cal = t.db.addCalendar()
        val edited = t.db.addObject(cal, href = "/cal/e.ics", uid = "e", state = "PENDING", localVersion = 2)
        val conflict = t.db.addObject(cal, href = "/cal/k.ics", uid = "k", state = "CONFLICT", localVersion = 2)
        val q = t.db.calendarObjectQueries

        q.markObjectRejectedIfVersion(rejectStatus = 422, id = edited, localVersion = 1)
        assertEquals("PENDING", t.state(edited).state)
        assertNull(t.state(edited).reject_status)

        q.markObjectRejectedIfVersion(rejectStatus = 422, id = conflict, localVersion = 2)
        assertEquals("CONFLICT", t.state(conflict).state)

        q.markObjectRejectedIfVersion(rejectStatus = 422, id = edited, localVersion = 2)
        assertEquals("REJECTED", t.state(edited).state)
        assertEquals(422L, t.state(edited).reject_status)
    }

    @Test
    fun `a reload after an upload never overwrites a newer local edit`() = withDb { t ->
        val cal = t.db.addCalendar()
        val newer = t.db.addObject(cal, href = "/cal/n.ics", uid = "n", state = "PENDING", localVersion = 3, ics = "LOCAL")
        t.replaceFromServerIfVersion(newer, localVersion = 2)
        assertEquals("LOCAL", t.db.calendarObjectQueries.objectContent(newer).executeAsOne().ics)
        assertEquals("PENDING", t.state(newer).state)

        val same = t.db.addObject(cal, href = "/cal/s.ics", uid = "s", state = "PENDING", localVersion = 3, ics = "LOCAL")
        t.replaceFromServerIfVersion(same, localVersion = 3)
        assertEquals("RELOADED", t.db.calendarObjectQueries.objectContent(same).executeAsOne().ics)
        assertEquals("CLEAN", t.state(same).state)
        assertEquals("\"reloaded\"", t.state(same).etag)
    }

    @Test
    fun `a reload after an upload leaves conflicts, rejections and tombstones alone`() = withDb { t ->
        val cal = t.db.addCalendar()
        val conflict = t.db.addObject(cal, href = "/cal/k.ics", uid = "k", state = "CONFLICT", localVersion = 1, ics = "LOCAL")
        val rejected = t.db.addObject(cal, href = "/cal/r.ics", uid = "r", state = "REJECTED", localVersion = 1, ics = "LOCAL")
        val tomb = t.db.addObject(cal, href = "/cal/t.ics", uid = "t", state = "PENDING", localVersion = 0, ics = "LOCAL")
        t.db.calendarObjectQueries.markObjectDeleted(updatedAt = 1, id = tomb)
        t.replaceFromServerIfVersion(conflict, localVersion = 1)
        t.replaceFromServerIfVersion(rejected, localVersion = 1)
        t.replaceFromServerIfVersion(tomb, localVersion = 1)
        for (id in listOf(conflict, rejected, tomb)) {
            assertEquals("LOCAL", t.db.calendarObjectQueries.objectContent(id).executeAsOne().ics)
        }
        assertEquals(true, t.state(tomb).deleted)
    }

    @Test
    fun `setObjectStateIfVersion applies only to the sent version`() = withDb { t ->
        val cal = t.db.addCalendar()
        val id = t.db.addObject(cal, state = "PENDING", localVersion = 2)
        t.db.calendarObjectQueries.setObjectStateIfVersion(state = "CONFLICT", id = id, localVersion = 1)
        assertEquals("PENDING", t.state(id).state)
        t.db.calendarObjectQueries.setObjectStateIfVersion(state = "CONFLICT", id = id, localVersion = 2)
        assertEquals("CONFLICT", t.state(id).state)
    }

    @Test
    fun `markObjectCleanIfVersion turns only PENDING into CLEAN`() = withDb { t ->
        val cal = t.db.addCalendar()
        val conflict = t.db.addObject(cal, href = "/cal/k.ics", uid = "k", state = "CONFLICT", localVersion = 1)
        val rejected = t.db.addObject(cal, href = "/cal/r.ics", uid = "r", state = "REJECTED", localVersion = 1)
        val tomb = t.db.addObject(cal, href = "/cal/t.ics", uid = "t", state = "PENDING", localVersion = 0)
        t.db.calendarObjectQueries.markObjectDeleted(updatedAt = 1, id = tomb)
        t.db.calendarObjectQueries.markObjectCleanIfVersion(localVersion = 1, id = conflict)
        t.db.calendarObjectQueries.markObjectCleanIfVersion(localVersion = 1, id = rejected)
        t.db.calendarObjectQueries.markObjectCleanIfVersion(localVersion = 1, id = tomb)
        assertEquals(listOf("CONFLICT", "REJECTED", "PENDING"), listOf(conflict, rejected, tomb).map { t.state(it).state })
    }

    @Test
    fun `resetObjectToServer clears state, tombstone and etag together and invalidates uploads in flight`() = withDb { t ->
        val cal = t.db.addCalendar()
        val id = t.db.addObject(cal, state = "PENDING", etag = "\"known\"", localVersion = 4)
        t.db.calendarObjectQueries.markObjectDeleted(updatedAt = 1, id = id)
        t.db.calendarObjectQueries.resetObjectToServer(id)
        val row = t.state(id)
        assertEquals("CLEAN", row.state)
        assertEquals(false, row.deleted)
        assertNull(row.etag)
        assertNull(row.reject_status)
        assertEquals(6L, row.local_version)
    }
}
