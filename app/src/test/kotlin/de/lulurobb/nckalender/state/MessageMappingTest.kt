package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.importing.ImportResult
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.common.undoToken
import org.junit.jupiter.api.Test
import de.lulurobb.nckalender.model.account.AccountActionResult
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MessageMappingTest {

    private val token = UndoToken(5)

    @Test
    fun `a saved change gives the message of its kind with the undo token`() {
        val saved = ChangeResult.Saved(token)
        assertEquals(UiMessage.EventChanged(token), saved.toMessage(ChangeKind.CHANGED))
        assertEquals(UiMessage.EventDeleted(token), saved.toMessage(ChangeKind.DELETED))
        assertEquals(UiMessage.EventCreated, saved.toMessage(ChangeKind.CREATED))
        assertEquals(UiMessage.UndoDone, saved.toMessage(ChangeKind.UNDO))
    }

    @Test
    fun `a new event in a hidden calendar says so`() {
        assertEquals(
            UiMessage.EventCreatedInHiddenCalendar,
            ChangeResult.Saved(null).toMessage(ChangeKind.CREATED, calendarHidden = true),
        )
    }

    @Test
    fun `a refusal gives its reason for every kind`() {
        for (kind in ChangeKind.entries) {
            assertEquals(
                UiMessage.ChangeRejected(ChangeRejection.READ_ONLY),
                ChangeResult.Rejected(ChangeRejection.READ_ONLY).toMessage(kind),
            )
        }
    }

    @Test
    fun `only messages with an undo token show the action`() {
        assertTrue(UiMessage.EventChanged(token).hasAction)
        assertTrue(UiMessage.EventDeleted(token).hasAction)
        assertFalse(UiMessage.EventChanged(null).hasAction)
        assertFalse(UiMessage.EventCreated.hasAction)
        assertEquals(token, UiMessage.EventChanged(token).undoToken)
        assertEquals(token, UiMessage.EventDeleted(token).undoToken)
        assertNull(UiMessage.Synced.undoToken)
    }

    @Test
    fun `the undo message stays 8 seconds, others 4`() {
        assertEquals(8_000, UiMessage.EventChanged(token).durationMillis)
        assertEquals(4_000, UiMessage.EventChanged(null).durationMillis)
        assertEquals(4_000, UiMessage.Synced.durationMillis)
    }

    @Test
    fun `an import result and a notice become messages`() {
        assertEquals(UiMessage.Imported(2, 1), ImportResult(created = 2, updated = 1).toMessage())
        assertEquals(UiMessage.Imported(0, 1, olderSkipped = 3), ImportResult(created = 0, updated = 1, olderSkipped = 3).toMessage())
        val notice = Notice(
            id = 1, kind = NoticeKind.CALENDAR_GONE, calendarName = "Familie", eventTitle = null, count = 0,
            createdAt = TEST_NOW, snackbarShown = false, acknowledged = false,
        )
        assertEquals(UiMessage.SyncNotice(notice), notice.toMessage())
    }

    @Test
    fun `an account operation says something only when it was refused or failed (KO-07, KO-10)`() {
        assertEquals(null, AccountActionResult.RESTARTING.toMessage())
        assertEquals(null, AccountActionResult.DONE.toMessage())
        assertEquals(UiMessage.AccountBusy, AccountActionResult.BUSY.toMessage())
        assertEquals(UiMessage.AccountFailed, AccountActionResult.FAILED.toMessage())
    }

}
