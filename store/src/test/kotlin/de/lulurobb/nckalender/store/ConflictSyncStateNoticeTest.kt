package de.lulurobb.nckalender.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConflictSyncStateNoticeTest {

    @Test
    fun `a conflict stores both server fields and keeps local_op when the server version changes`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, state = "CONFLICT", summary = "Mine")
        val q = t.db.conflictQueries
        q.upsertConflict(objectId = obj, kind = "MODIFIED_ON_SERVER", localOp = "DELETE", serverIcs = "S1", serverIcsFile = null, serverEtag = "\"s1\"", detectedAt = 10)
        q.updateConflictServerVersion(kind = "MODIFIED_ON_SERVER", serverIcs = "S2", serverIcsFile = null, serverEtag = "\"s2\"", objectId = obj)
        val row = q.selectConflict(obj).executeAsOne()
        assertEquals("DELETE", row.local_op)
        assertEquals("S2", row.server_ics)
        assertEquals("\"s2\"", row.server_etag)
        assertEquals(10L, row.detected_at)
        assertEquals(1L, q.conflictCount().executeAsOne())
    }

    @Test
    fun `the conflict list names calendar and title but carries no text`() = withDb { t ->
        val cal = t.db.addCalendar(name = "Team")
        val a = t.db.addObject(cal, href = "/cal/a.ics", uid = "a", state = "CONFLICT", summary = "First")
        val b = t.db.addObject(cal, href = "/cal/b.ics", uid = "b", state = "CONFLICT", summary = "Second")
        t.db.conflictQueries.upsertConflict(b, "DELETED_ON_SERVER", "PUT", null, null, null, detectedAt = 20)
        t.db.conflictQueries.upsertConflict(a, "MODIFIED_ON_SERVER", "PUT", "S", null, "\"s\"", detectedAt = 10)
        val list = t.db.conflictQueries.selectConflicts().executeAsList()
        assertEquals(listOf("First", "Second"), list.map { it.summary })
        assertEquals(listOf("Team", "Team"), list.map { it.calendar_name })
        assertEquals(listOf("MODIFIED_ON_SERVER", "DELETED_ON_SERVER"), list.map { it.kind })
        t.db.conflictQueries.deleteConflict(a)
        assertEquals(1L, t.db.conflictQueries.conflictCount().executeAsOne())
    }

    @Test
    fun `sync state is created by the first write and updated in parts`() = withDb { t ->
        val q = t.db.syncStateQueries
        assertNull(q.selectSyncState().executeAsOneOrNull())

        q.recordSyncAttempt(attemptAt = 100, offline = true, lastUploadFailed = false, problem = null, problemSince = null)
        var s = q.selectSyncState().executeAsOne()
        assertEquals(100L, s.last_attempt_at)
        assertEquals(true, s.offline)
        assertNull(s.last_success_at)

        q.recordSyncSuccess(successAt = 200)
        q.recordSyncAttempt(attemptAt = 300, offline = false, lastUploadFailed = true, problem = "STORAGE_FULL", problemSince = 300)
        q.recordPrincipalCheck(checkedAt = 250)
        s = q.selectSyncState().executeAsOne()
        assertEquals(200L, s.last_success_at)
        assertEquals(300L, s.last_attempt_at)
        assertEquals(false, s.offline)
        assertEquals(true, s.last_upload_failed)
        assertEquals("STORAGE_FULL", s.problem)
        assertEquals(250L, s.last_principal_check_at)
        assertEquals(1L, t.count("sync_state"))
    }

    @Test
    fun `notices are shown once as snackbar and stay until acknowledged`() = withDb { t ->
        val q = t.db.noticeQueries
        q.insertNotice(kind = "OBJECT_REJECTED", calendarName = "Work", eventTitle = "Review", count = 1, createdAt = 10)
        q.insertNotice(kind = "WRITE_REVOKED", calendarName = "Team", eventTitle = null, count = 3, createdAt = 20)
        assertEquals(2, q.selectNoticesForSnackbar().executeAsList().size)

        val first = q.selectOpenNotices().executeAsList().first()
        assertEquals("OBJECT_REJECTED", first.kind)
        assertEquals(false, first.snackbar_shown)
        q.markNoticeSnackbarShown(first.id)
        assertEquals(listOf("WRITE_REVOKED"), q.selectNoticesForSnackbar().executeAsList().map { it.kind })
        assertEquals(2L, q.openNoticeCount().executeAsOne())

        q.acknowledgeNotice(first.id)
        assertEquals(listOf("WRITE_REVOKED"), q.selectOpenNotices().executeAsList().map { it.kind })
        q.acknowledgeAllNotices()
        assertEquals(0L, q.openNoticeCount().executeAsOne())
        assertEquals(0, q.selectNoticesForSnackbar().executeAsList().size)

        q.deleteAcknowledgedNoticesBefore(createdBefore = 15)
        assertEquals(1L, t.count("notice"))
    }

    @Test
    fun `upserting an open conflict keeps detected_at and takes the new version`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, state = "CONFLICT")
        val q = t.db.conflictQueries
        q.upsertConflict(obj, "MODIFIED_ON_SERVER", "PUT", "S1", null, "\"s1\"", detectedAt = 10)
        q.upsertConflict(obj, "DELETED_ON_SERVER", "DELETE", null, null, null, detectedAt = 999)
        val row = q.selectConflict(obj).executeAsOne()
        assertEquals(10L, row.detected_at)
        assertEquals("DELETED_ON_SERVER", row.kind)
        assertEquals("DELETE", row.local_op)
        assertNull(row.server_ics)
        assertEquals(1L, t.count("conflict"))
    }

    @Test
    fun `local_op can change while the conflict stays open`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, state = "CONFLICT")
        val q = t.db.conflictQueries
        q.upsertConflict(obj, "MODIFIED_ON_SERVER", "PUT", "S1", null, "\"s1\"", detectedAt = 10)
        q.updateConflictLocalOp(localOp = "DELETE", objectId = obj)
        val row = q.selectConflict(obj).executeAsOne()
        assertEquals("DELETE", row.local_op)
        assertEquals("S1", row.server_ics)
        assertEquals(10L, row.detected_at)
    }

    @Test
    fun `a very large server version can be kept in a file instead of the cursor window`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, state = "CONFLICT")
        val q = t.db.conflictQueries
        q.upsertConflict(obj, "MODIFIED_ON_SERVER", "PUT", null, "objects/server-$obj.ics", "\"s\"", detectedAt = 1)
        var row = q.selectConflict(obj).executeAsOne()
        assertNull(row.server_ics)
        assertEquals("objects/server-$obj.ics", row.server_ics_file)
        q.updateConflictServerVersion(kind = "MODIFIED_ON_SERVER", serverIcs = "SMALL", serverIcsFile = null, serverEtag = "\"t\"", objectId = obj)
        row = q.selectConflict(obj).executeAsOne()
        assertEquals("SMALL", row.server_ics)
        assertNull(row.server_ics_file)
    }
}
