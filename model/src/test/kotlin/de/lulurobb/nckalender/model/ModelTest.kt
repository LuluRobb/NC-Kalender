package de.lulurobb.nckalender.model

import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.ConflictView
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.importing.ImportTarget
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.update.UpdateState
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelTest {

    private fun detail(ref: OccurrenceRef) = EventDetail(
        ref = ref,
        calendarId = CalendarId(1),
        title = "Test",
        time = EventTime.AllDay(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 24)),
        description = null,
        location = null,
        reminders = listOf(ReminderSpec.Kept("alarm-1", visible = false)),
        recurrence = RecurrenceInfo.None,
        canEdit = true,
        canDelete = true,
        isInvitation = false,
        hasConflict = false,
        uploadRejected = false,
    )

    @Test
    fun `calendar rights without any privilege are read only`() {
        assertTrue(CalendarRights(canCreate = false, canModify = false, canDelete = false).readOnly)
    }

    @Test
    fun `calendar rights with one privilege are not read only`() {
        assertFalse(CalendarRights(canCreate = false, canModify = true, canDelete = false).readOnly)
    }

    @Test
    fun `calendar info carries the share kind`() {
        val info = CalendarInfo(
            id = CalendarId(1),
            displayName = "Privat",
            color = 0xFF2D6FD6.toInt(),
            serverColor = null,
            colorOverride = null,
            kind = CalendarKind.SHARED,
            shareKind = ShareKind.UNKNOWN,
            ownerName = null,
            rights = CalendarRights(canCreate = false, canModify = false, canDelete = false),
            components = setOf(ComponentType.VEVENT),
            hidden = false,
            order = 0,
            isServerDefault = false,
        )
        assertEquals(ShareKind.UNKNOWN, info.shareKind)
        assertTrue(info.rights.readOnly)
    }

    @Test
    fun `occurrence ref compares by object and recurrence key`() {
        val a = OccurrenceRef(ObjectId(1), "")
        assertEquals(a, OccurrenceRef(ObjectId(1), ""))
        assertFalse(a == OccurrenceRef(ObjectId(1), "20261209T100000Z"))
    }

    @Test
    fun `event time keeps the last day of an all-day event`() {
        val time = EventTime.AllDay(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 26))
        assertEquals(LocalDate.of(2026, 12, 26), time.endInclusive)
    }

    @Test
    fun `floating timed event has no zone`() {
        val time = EventTime.Timed(Instant.parse("2026-12-09T09:00:00Z"), Instant.parse("2026-12-09T10:00:00Z"), null)
        assertNull(time.zoneId)
    }

    @Test
    fun `kept reminder tells visible from silent`() {
        assertFalse(ReminderSpec.Kept("a", visible = false) == ReminderSpec.Kept("a", visible = true))
    }

    @Test
    fun `event detail has edit and delete rights instead of a read only flag`() {
        val detail = detail(OccurrenceRef(ObjectId(7), ""))
        assertTrue(detail.canEdit && detail.canDelete)
        assertFalse(detail.isInvitation || detail.uploadRejected)
    }

    @Test
    fun `conflict view allows a deletion on either side`() {
        val view = ConflictView(ObjectId(7), mine = null, server = detail(OccurrenceRef(ObjectId(7), "")))
        assertNull(view.mine)
    }

    @Test
    fun `change result is either saved or rejected`() {
        val saved: ChangeResult = ChangeResult.Saved(UndoToken(3))
        val rejected: ChangeResult = ChangeResult.Rejected(ChangeRejection.END_BEFORE_START)
        assertEquals(3L, (saved as ChangeResult.Saved).undo?.id)
        assertEquals(ChangeRejection.END_BEFORE_START, (rejected as ChangeResult.Rejected).reason)
    }

    @Test
    fun `recurrence choice unchanged differs from none`() {
        assertFalse(RecurrenceChoice.Unchanged == RecurrenceChoice.None)
    }

    @Test
    fun `import target new differs from update`() {
        assertFalse(ImportTarget.New == ImportTarget.Update(ObjectId(1), CalendarId(1)))
    }

    @Test
    fun `app settings defaults follow the requirements`() {
        val settings = AppSettings()
        assertEquals(SyncInterval.HOUR_1, settings.syncInterval)
        assertEquals(CalendarView.WORK_WEEK, settings.lastView)
        assertEquals(60, settings.defaultDurationMinutes)
        assertFalse(settings.wipeNoticePending)
    }

    @Test
    fun `sync enums have the planned values`() {
        assertEquals(6, SyncOutcome.entries.size)
        assertEquals(listOf("CALENDAR_GONE", "WRITE_REVOKED", "OBJECT_REJECTED"), NoticeKind.entries.map { it.name })
    }

    @Test
    fun `setup flow starts at the server entry`() {
        val view: SetupView = SetupView.EnterServer(prefill = "", error = null, relogin = false)
        assertTrue(view is SetupView.EnterServer)
        assertEquals(AccountState.ACTIVE, AccountState.entries.first())
    }

    @Test
    fun `update state not configured is a singleton`() {
        assertTrue(UpdateState.NotConfigured === UpdateState.NotConfigured)
    }
}
