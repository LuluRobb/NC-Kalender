package de.lulurobb.nckalender.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CalendarQueriesTest {

    private fun TestDb.upsert(href: String, name: String, color: Long? = 0xFF00AA00, canModify: Boolean = true, order: Long = 0) {
        db.calendarQueries.upsertCalendar(
            href = href, displayName = name, serverColor = color, sortOrder = order, kind = "OWN", shareKind = "NONE",
            ownerDisplayName = null, canCreate = true, canModify = canModify, canDelete = true, components = "VEVENT",
            syncEnabled = true,
        )
    }

    @Test
    fun `upsert creates one row per href and keeps device-local values and sync bookkeeping`() = withDb { t ->
        t.upsert("/cal/a/", "A")
        val id = t.db.calendarQueries.selectCalendarByHref("/cal/a/").executeAsOne().id
        t.db.calendarQueries.updateCalendarHidden(hidden = true, id = id)
        t.db.calendarQueries.updateCalendarColorOverride(colorOverride = 0xFFABCDEF, id = id)
        t.db.calendarQueries.updateCalendarFullSyncResult(ctag = "ctag-1", syncToken = "token-1", syncedAt = 500, id = id)

        t.upsert("/cal/a/", "A renamed", color = 0xFF111111, canModify = false)

        assertEquals(1L, t.count("calendar"))
        val row = t.db.calendarQueries.selectCalendarById(id).executeAsOne()
        assertEquals("A renamed", row.display_name)
        assertEquals(0xFF111111, row.server_color)
        assertEquals(false, row.can_modify)
        assertEquals(true, row.hidden)
        assertEquals(0xFFABCDEF, row.color_override)
        assertEquals("ctag-1", row.ctag)
        assertEquals("token-1", row.sync_token)
        assertEquals(500L, row.last_full_sync_at)
    }

    @Test
    fun `a calendar that shows up again gets missing_count 0`() = withDb { t ->
        t.upsert("/cal/a/", "A")
        t.upsert("/cal/b/", "B")
        t.db.calendarQueries.incrementMissingCountExcept(listOf("/cal/a/"))
        t.db.calendarQueries.incrementMissingCountExcept(listOf("/cal/a/"))
        val b = t.db.calendarQueries.selectCalendarByHref("/cal/b/").executeAsOne()
        assertEquals(2L, b.missing_count)
        assertEquals(0L, t.db.calendarQueries.selectCalendarByHref("/cal/a/").executeAsOne().missing_count)
        assertEquals(listOf("/cal/b/"), t.db.calendarQueries.selectCalendarsMissing(2).executeAsList().map { it.href })
        assertEquals(emptyList(), t.db.calendarQueries.selectCalendarsMissing(3).executeAsList())

        t.upsert("/cal/b/", "B")
        assertEquals(0L, t.db.calendarQueries.selectCalendarByHref("/cal/b/").executeAsOne().missing_count)
    }

    @Test
    fun `an empty present list counts every calendar as missing`() = withDb { t ->
        t.upsert("/cal/a/", "A")
        t.db.calendarQueries.incrementMissingCountExcept(emptyList())
        assertEquals(1L, t.db.calendarQueries.selectCalendarByHref("/cal/a/").executeAsOne().missing_count)
    }

    @Test
    fun `calendars are listed by sort order then id and sync filter works`() = withDb { t ->
        t.upsert("/cal/c/", "C", order = 2)
        t.upsert("/cal/a/", "A", order = 1)
        t.upsert("/cal/b/", "B", order = 1)
        assertEquals(listOf("A", "B", "C"), t.db.calendarQueries.selectAllCalendars().executeAsList().map { it.display_name })

        t.db.calendarQueries.upsertCalendar(
            href = "/cal/tasks/", displayName = "Tasks", serverColor = null, sortOrder = 9, kind = "OWN", shareKind = "NONE",
            ownerDisplayName = null, canCreate = true, canModify = true, canDelete = true, components = "VTODO", syncEnabled = false,
        )
        assertEquals(3, t.db.calendarQueries.selectSyncableCalendars().executeAsList().size)
        assertEquals(4, t.db.calendarQueries.selectAllCalendars().executeAsList().size)
    }

    @Test
    fun `sync bookkeeping updates touch only their columns`() = withDb { t ->
        t.upsert("/cal/a/", "A")
        val id = t.db.calendarQueries.selectCalendarByHref("/cal/a/").executeAsOne().id
        t.db.calendarQueries.updateCalendarForceFullSync(forceFullSync = true, id = id)
        t.db.calendarQueries.updateCalendarSyncResult(ctag = "c1", syncToken = "t1", syncedAt = 10, id = id)
        var row = t.db.calendarQueries.selectCalendarById(id).executeAsOne()
        assertEquals(true, row.force_full_sync)
        assertEquals(10L, row.last_synced_at)
        assertNull(row.last_full_sync_at)

        t.db.calendarQueries.updateCalendarFullSyncResult(ctag = "c2", syncToken = "t2", syncedAt = 20, id = id)
        row = t.db.calendarQueries.selectCalendarById(id).executeAsOne()
        assertEquals(false, row.force_full_sync)
        assertEquals(20L, row.last_full_sync_at)

        t.db.calendarQueries.clearCalendarSyncToken(id)
        assertNull(t.db.calendarQueries.selectCalendarById(id).executeAsOne().sync_token)

        t.db.calendarQueries.updateCalendarSyncTokenUnsupported(id)
        assertEquals(false, t.db.calendarQueries.selectCalendarById(id).executeAsOne().supports_sync_collection)

        t.db.calendarQueries.updateCalendarRights(canCreate = false, canModify = false, canDelete = false, id = id)
        row = t.db.calendarQueries.selectCalendarById(id).executeAsOne()
        assertEquals(listOf(false, false, false), listOf(row.can_create, row.can_modify, row.can_delete))
    }

    @Test
    fun `account upsert refreshes the row but keeps created_at and the last used calendar`() = withDb { t ->
        val q = t.db.accountQueries
        q.upsertAccount(
            serverUrl = "https://cloud.example.org", loginName = "user", userId = "user", displayName = "User",
            principalHref = "/remote.php/dav/principals/users/user/", calendarHomeHref = "/remote.php/dav/calendars/user/",
            userAddresses = "mailto:user@example.org", defaultCalendarHref = null, serverVersion = "31.0.0",
            state = "ACTIVE", createdAt = 100,
        )
        q.updateLastUsedCalendar("/cal/a/")
        q.updateAccountState("AUTH_INVALID")
        q.upsertAccount(
            serverUrl = "https://cloud.example.org", loginName = "user2", userId = "user", displayName = "User",
            principalHref = "/remote.php/dav/principals/users/user/", calendarHomeHref = "/remote.php/dav/calendars/user/",
            userAddresses = "mailto:user@example.org", defaultCalendarHref = "/cal/a/", serverVersion = "31.0.1",
            state = "ACTIVE", createdAt = 999,
        )
        val row = q.selectAccount().executeAsOne()
        assertEquals("user2", row.login_name)
        assertEquals("ACTIVE", row.state)
        assertEquals(100L, row.created_at)
        assertEquals("/cal/a/", row.last_used_calendar_href)
        assertEquals("/cal/a/", row.default_calendar_href)
        assertEquals(1L, t.count("account"))
    }
}
