package de.lulurobb.nckalender.model.sync

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.importing.ImportItem
import de.lulurobb.nckalender.model.importing.ImportPreview
import de.lulurobb.nckalender.model.importing.ImportProblem
import de.lulurobb.nckalender.model.importing.ImportTarget
import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.update.UpdateFailure
import de.lulurobb.nckalender.model.update.UpdateState
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SyncModelTest {

    private val now = Instant.parse("2026-12-09T10:00:00Z")

    @Test
    fun `triggers and problems are the planned values`() {
        assertEquals(listOf("APP_START", "LOCAL_CHANGE", "PERIODIC", "MANUAL", "NETWORK", "SETUP"), SyncTrigger.entries.map { it.name })
        assertEquals(
            listOf("AUTH_INVALID", "CERTIFICATE", "FORBIDDEN", "CALENDAR_GONE", "SERVER_ERROR", "THROTTLED", "STORAGE_FULL", "PROTOCOL"),
            SyncProblem.entries.map { it.name },
        )
        assertEquals(listOf("SUCCESS", "PARTIAL", "OFFLINE", "AUTH_INVALID", "FAILED", "NO_ACCOUNT"), SyncOutcome.entries.map { it.name })
    }

    @Test
    fun `a remote wipe is not a notice kind`() {
        assertEquals(listOf("CALENDAR_GONE", "WRITE_REVOKED", "OBJECT_REJECTED"), NoticeKind.entries.map { it.name })
    }

    @Test
    fun `sync reports with different ids differ`() {
        val report = SyncReport(1, SyncTrigger.MANUAL, now, SyncOutcome.SUCCESS, null, uploaded = 2, downloaded = 5, newConflicts = 0, newRejected = 0)
        assertEquals(report, report.copy())
        assertNotEquals(report, report.copy(id = 2))
    }

    @Test
    fun `setup errors cover the planned cases`() {
        assertEquals(15, SetupError.entries.size)
        assertEquals(SetupError.HTTPS_REQUIRED, SetupError.valueOf("HTTPS_REQUIRED"))
    }

    @Test
    fun `waiting for the browser compares url and expiry`() {
        val a = SetupView.WaitingForBrowser("https://nextcloud.example.org/login/v2/flow/token", now, relogin = false)
        assertEquals(a, a.copy())
        assertNotEquals(a, a.copy(relogin = true))
        assertNotEquals(a, a.copy(serverUnreachable = true))
    }

    @Test
    fun `the one-time login address is not part of toString`() {
        val view = SetupView.WaitingForBrowser("https://nextcloud.example.org/login/v2/flow/secret-token", now, relogin = true)
        assertFalse(view.toString().contains("secret-token"))
        assertFalse(view.toString().contains("example.org"))
        assertTrue(view.toString().contains("relogin=true"))
    }

    @Test
    fun `update failures and states are the planned values`() {
        assertEquals(9, UpdateFailure.entries.size)
        assertNotEquals<UpdateState>(UpdateState.Available("0.2.0", null), UpdateState.Available("0.2.0", 1024))
        assertEquals<UpdateState>(UpdateState.Failed(UpdateFailure.NOT_NEWER), UpdateState.Failed(UpdateFailure.NOT_NEWER))
    }

    @Test
    fun `import targets and previews compare their contents`() {
        val time = EventTime.AllDay(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 24))
        val item = ImportItem(0, "Termin", time, null, ImportTarget.Update(ObjectId(3), CalendarId(1)))
        val preview = ImportPreview(sessionId = 1, fileName = "export.ics", items = listOf(item), skippedTasks = 0, problem = null)
        assertEquals(preview, preview.copy(items = listOf(item.copy())))
        assertNotEquals(preview, preview.copy(items = listOf(item.copy(target = ImportTarget.New))))
        assertNotEquals(preview, preview.copy(problem = ImportProblem.NO_EVENTS))
    }
}
