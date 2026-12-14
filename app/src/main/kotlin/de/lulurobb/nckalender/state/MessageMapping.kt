package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.importing.ImportResult
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.ui.common.UiMessage

/** What a [ChangeResult] belongs to, so the right message is chosen (GE-03, TE-01, TE-11). */
enum class ChangeKind { CREATED, CHANGED, DELETED, UNDO }

/**
 * The message for the result of a change (9.1, 9.9): "Termin geändert" / "Termin gelöscht" with the undo token
 * ("Rückgängig"), "Termin gespeichert" for a new event ([calendarHidden]: "Gespeichert, aber der Kalender ist
 * ausgeblendet"), "Änderung zurückgenommen" after an undo, or the reason of a refusal.
 */
fun ChangeResult.toMessage(kind: ChangeKind, calendarHidden: Boolean = false): UiMessage = when (this) {
    is ChangeResult.Rejected -> UiMessage.ChangeRejected(reason)
    is ChangeResult.Saved -> when (kind) {
        ChangeKind.CREATED ->
            if (calendarHidden) UiMessage.EventCreatedInHiddenCalendar else UiMessage.EventCreated
        ChangeKind.CHANGED -> UiMessage.EventChanged(undo)
        ChangeKind.DELETED -> UiMessage.EventDeleted(undo)
        ChangeKind.UNDO -> UiMessage.UndoDone
    }
}

/**
 * The message for the result of an account operation (KO-07, KO-08, KO-10): null when it needs none (the process restarts, or the work
 * is done without a restart), a short snackbar text when it was refused ([AccountActionResult.BUSY]) or did not work (FAILED).
 */
fun AccountActionResult.toMessage(): UiMessage? = when (this) {
    AccountActionResult.RESTARTING, AccountActionResult.DONE -> null
    AccountActionResult.BUSY -> UiMessage.AccountBusy
    AccountActionResult.FAILED -> UiMessage.AccountFailed
}

/** The message after an import (IM-02 to IM-04). */
fun ImportResult.toMessage(): UiMessage = UiMessage.Imported(created, updated, olderSkipped)

/** The snackbar for a one-time sync note (SY-07). Shown once, then `markNoticeShown`. */
fun Notice.toMessage(): UiMessage = UiMessage.SyncNotice(this)
