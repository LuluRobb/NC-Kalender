package de.lulurobb.nckalender.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.state.MessageSlot
import de.lulurobb.nckalender.ui.components.NcSnackbar
import de.lulurobb.nckalender.ui.conflict.ConflictKind
import de.lulurobb.nckalender.ui.conflict.conflictMessageRes
import de.lulurobb.nckalender.ui.theme.NcMotion
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.delay

/**
 * Short feedback shown as a snackbar (9.1). The state holder posts a message into `AppMessages`; the host
 * ([MessageHost]) shows it, calls `onDismiss` after [durationMillis] and reports a tap on the action with
 * `onAction`. A message with an action ([hasAction], "Rückgängig") stays longer (14.1 Nr. 6). The text is
 * resolved from `strings.xml` by [text], so state holders and tests never see UI text.
 */
sealed interface UiMessage {

    /** Whether the message shows an action button. */
    val hasAction: Boolean get() = false

    /** How long the message stays: 8 s with the "Rückgängig" action (GE-03), else 4 s. */
    val durationMillis: Long get() = if (hasAction) UNDO_MILLIS else PLAIN_MILLIS

    /** "Termin geändert" with "Rückgängig" when [undo] is given (GE-03, TE-13). */
    data class EventChanged(val undo: UndoToken?) : UiMessage {
        override val hasAction: Boolean get() = undo != null
    }

    /** "Termin gelöscht" with "Rückgängig" when [undo] is given (TE-11). */
    data class EventDeleted(val undo: UndoToken?) : UiMessage {
        override val hasAction: Boolean get() = undo != null
    }

    /** A new event was saved (TE-01). */
    data object EventCreated : UiMessage

    /** A new event was saved into a calendar that is hidden on this device (KA-02). */
    data object EventCreatedInHiddenCalendar : UiMessage

    /** The undo was done. */
    data object UndoDone : UiMessage

    /** A change was refused (read only calendar, event gone, end before start, scope not allowed). */
    data class ChangeRejected(val reason: ChangeRejection) : UiMessage

    /** The result of an import (IM-02 to IM-04); [olderSkipped] events were not applied because the stored copy is newer (IM-04). */
    data class Imported(val created: Int, val updated: Int, val olderSkipped: Int = 0) : UiMessage

    /** A one-time note of the sync (SY-07, 14.1 Nr. 4). */
    data class SyncNotice(val notice: Notice) : UiMessage

    /** The last choice of a conflict session was saved (SY-08); the text depends on the kind of conflict and the choice. */
    data class ConflictResolved(val kind: ConflictKind, val choice: ConflictChoice) : UiMessage

    /** The manual sync finished (SY-05). */
    data object Synced : UiMessage

    /** The server cannot be reached (KA-06, SY-05). */
    data object ServerUnreachable : UiMessage

    /** The undo failed with an unexpected error (the platform threw). */
    data object UndoFailed : UiMessage

    /** KO-07, KO-08, KO-10: an account operation was refused because another one is running; nothing changed. */
    data object AccountBusy : UiMessage

    /** KO-07, KO-08, KO-10: an account operation did not work (the platform said FAILED or threw); nothing changed. */
    data object AccountFailed : UiMessage

    /** A change made by a gesture failed with an unexpected error (the platform threw); the change is dropped. */
    data object ChangeFailed : UiMessage

    /** "Erneut versuchen" or "Server-Version uebernehmen" on a rejected event failed with an unexpected error (7.7). */
    data object RejectedActionFailed : UiMessage

    /** Sharing an event (TE-10) is not possible: the event is gone or the file could not be written. */
    data object ShareFailed : UiMessage

    /** TN-03: "Antwort gesendet", or [queued] "Antwort wird gesendet, sobald der Server erreichbar ist" (DESIGN 6.8). */
    data class InvitationAnswered(val queued: Boolean) : UiMessage

    /** KA-04: "Kalender angelegt". */
    data object CalendarCreated : UiMessage

    /** KA-05: "Kalender gelöscht". */
    data object CalendarDeleted : UiMessage

    /** FR-01: "Mit <name> geteilt" (DESIGN 6.16). */
    data class SharedWith(val name: String) : UiMessage

    /** FR-01, FR-02: the server answered but the share list does not show the change ("konnte nicht geteilt werden"). */
    data class ShareNotApplied(val name: String) : UiMessage

    /** FR-05: "Abonnement hinzugefügt". */
    data object SubscriptionAdded : UiMessage

    /** FR-04: "Abonnement entfernt". */
    data object SubscriptionRemoved : UiMessage

    companion object {
        const val PLAIN_MILLIS: Long = 4_000
        const val UNDO_MILLIS: Long = 8_000
    }
}

/** The undo token of a message with a "Rückgängig" action, else null. */
val UiMessage.undoToken: UndoToken?
    get() = when (this) {
        is UiMessage.EventChanged -> undo
        is UiMessage.EventDeleted -> undo
        else -> null
    }

/** The text of the message (German, `strings.xml`, DA-03). */
@Composable
fun UiMessage.text(): String = when (this) {
    is UiMessage.EventChanged -> stringResource(R.string.msg_event_changed)
    is UiMessage.EventDeleted -> stringResource(R.string.msg_event_deleted)
    UiMessage.EventCreated -> stringResource(R.string.msg_event_created)
    UiMessage.EventCreatedInHiddenCalendar -> stringResource(R.string.msg_event_created_hidden)
    UiMessage.UndoDone -> stringResource(R.string.msg_undo_done)
    is UiMessage.ChangeRejected -> stringResource(
        when (reason) {
            ChangeRejection.READ_ONLY -> R.string.msg_rejected_read_only
            ChangeRejection.NOT_FOUND -> R.string.msg_rejected_not_found
            ChangeRejection.END_BEFORE_START -> R.string.msg_rejected_end_before_start
            ChangeRejection.SCOPE_NOT_ALLOWED -> R.string.msg_rejected_scope
            ChangeRejection.ATTENDEES_NOT_ALLOWED -> R.string.att_rejected
        },
    )
    is UiMessage.Imported -> importedText(created, updated, olderSkipped)
    is UiMessage.SyncNotice -> noticeText(notice)
    is UiMessage.ConflictResolved -> stringResource(conflictMessageRes(kind, choice))
    UiMessage.Synced -> stringResource(R.string.msg_synced)
    UiMessage.ServerUnreachable -> stringResource(R.string.msg_server_unreachable)
    UiMessage.UndoFailed -> stringResource(R.string.msg_undo_failed)
    UiMessage.AccountBusy -> stringResource(R.string.msg_account_busy)
    UiMessage.AccountFailed -> stringResource(R.string.msg_account_failed)
    UiMessage.ChangeFailed -> stringResource(R.string.calendar_change_failed)
    UiMessage.RejectedActionFailed -> stringResource(R.string.msg_rejected_action_failed)
    UiMessage.CalendarCreated -> stringResource(R.string.msg_calendar_created)
    UiMessage.CalendarDeleted -> stringResource(R.string.msg_calendar_deleted)
    is UiMessage.SharedWith -> stringResource(R.string.msg_shared_with, name)
    is UiMessage.ShareNotApplied -> stringResource(R.string.msg_share_not_applied, name)
    UiMessage.SubscriptionAdded -> stringResource(R.string.msg_subscription_added)
    UiMessage.SubscriptionRemoved -> stringResource(R.string.msg_subscription_removed)
    UiMessage.ShareFailed -> stringResource(R.string.share_failed)
    is UiMessage.InvitationAnswered -> stringResource(if (queued) R.string.att_answer_queued else R.string.att_answer_sent)
}

@Composable
private fun importedText(created: Int, updated: Int, olderSkipped: Int): String {
    val parts = buildList {
        if (created > 0) add(pluralStringResource(R.plurals.msg_imported_created, created, created))
        if (updated > 0) add(pluralStringResource(R.plurals.msg_imported_updated, updated, updated))
        if (olderSkipped > 0) add(pluralStringResource(R.plurals.msg_imported_older_skipped, olderSkipped, olderSkipped))
    }
    return if (parts.isEmpty()) stringResource(R.string.msg_import_nothing) else parts.joinToString(", ")
}

@Composable
private fun noticeText(notice: Notice): String = when (notice.kind) {
    NoticeKind.CALENDAR_GONE -> stringResource(R.string.msg_notice_calendar_gone, notice.calendarName.orEmpty())
    NoticeKind.WRITE_REVOKED ->
        pluralStringResource(R.plurals.msg_notice_write_revoked, notice.count, notice.calendarName.orEmpty(), notice.count)
    NoticeKind.OBJECT_REJECTED -> stringResource(R.string.msg_notice_rejected, notice.eventTitle.orEmpty())
}

/**
 * The time a snackbar stays: the message's own duration, but at least the time the system recommends for the user
 * (`AccessibilityManager.getRecommendedTimeoutMillis`, for TalkBack, switch access and the "time to take action"
 * setting).
 */
fun snackbarTimeoutMillis(messageMillis: Long, recommendedMillis: Long): Long = maxOf(messageMillis, recommendedMillis)

private tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}

/**
 * Shows the snackbar [slot] and removes it with [onDismiss] after its time (see [snackbarTimeoutMillis]). The timer
 * pauses while the app is in the background and continues with the remaining time. A new slot, also one with an
 * equal message, restarts it. The snackbar fades and moves 8 dp up in 200 ms (DESIGN 4.5) and stays composed while it
 * fades out; its action is disabled from the moment the slot is gone ([onAction] is called with the slot that was
 * shown). The caller places it (see `snackbarPlacement`) and adds the IME inset.
 */
@Composable
fun MessageHost(
    slot: MessageSlot?,
    onDismiss: (MessageSlot) -> Unit,
    onAction: (MessageSlot) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var shown by remember { mutableStateOf<MessageSlot?>(null) }
    val currentDismiss by rememberUpdatedState(onDismiss)
    val owner = remember(context) { context.findLifecycleOwner() }
    var started by remember(owner) { mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) ?: true) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ -> started = owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) ?: true }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    val total = remember(slot) {
        if (slot == null) {
            0L
        } else {
            val manager = context.getSystemService(AccessibilityManager::class.java)
            val flags = AccessibilityManager.FLAG_CONTENT_TEXT or
                (if (slot.message.hasAction) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0)
            val recommended = manager?.getRecommendedTimeoutMillis(slot.message.durationMillis.toInt(), flags)?.toLong() ?: 0L
            snackbarTimeoutMillis(slot.message.durationMillis, recommended)
        }
    }
    var remaining by remember(slot) { mutableLongStateOf(total) }
    LaunchedEffect(slot) { if (slot != null) shown = slot }
    LaunchedEffect(slot, started) {
        if (slot != null && started) {
            val begin = SystemClock.elapsedRealtime()
            try {
                delay(remaining)
                currentDismiss(slot)
            } finally {
                remaining = (remaining - (SystemClock.elapsedRealtime() - begin)).coerceAtLeast(0L)
            }
        }
    }
    val reduced = NcTheme.reducedMotion
    val shiftPx = with(LocalDensity.current) { 8.dp.roundToPx() }
    val fade = tween<Float>(if (reduced) NcMotion.DUR_1 else NcMotion.DUR_2, easing = NcMotion.easeOut)
    val slideIn = if (reduced) EnterTransition.None else slideInVertically(tween(NcMotion.DUR_2, easing = NcMotion.easeOut)) { shiftPx }
    val slideOut = if (reduced) ExitTransition.None else slideOutVertically(tween(NcMotion.DUR_2, easing = NcMotion.easeIn)) { shiftPx }
    AnimatedVisibility(
        visible = slot != null,
        modifier = modifier,
        enter = fadeIn(fade) + slideIn,
        exit = fadeOut(tween(NcMotion.DUR_2)) + slideOut,
    ) {
        val current = slot ?: shown
        if (current != null) {
            NcSnackbar(
                text = current.message.text(),
                actionLabel = if (current.message.hasAction) stringResource(R.string.msg_undo_action) else null,
                onAction = { onAction(current) },
                actionEnabled = slot != null,
            )
        }
    }
}
