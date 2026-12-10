package de.lulurobb.nckalender.ui.detail

import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.AttendeeStatus
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.EventColors
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.InvitationAnswer
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.ChangeKind
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.state.toMessage
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.form.ReminderOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Start and end of an event in the device time zone (TE-12), as the detail view prints them. */
sealed interface TimeView {
    /** [last] is the last day shown (inclusive). */
    data class AllDay(val first: LocalDate, val last: LocalDate) : TimeView {
        /** The number of days, at least 1. */
        val days: Int get() = (ChronoUnit.DAYS.between(first, last) + 1).toInt().coerceAtLeast(1)
    }

    data class Timed(val start: LocalDateTime, val end: LocalDateTime) : TimeView
}

/** Why the detail view is read-only (TE-14, 14.1 Nr. 7). */
enum class ReadOnlyReason {
    /** The calendar does not allow changes (read-only share, subscription). */
    CALENDAR,

    /** An invitation: the user is an attendee, not the organizer. */
    INVITATION,
}

/** How the calendar of the event is described below its name (DESIGN 6.8). */
enum class CalendarRelation { OWN, SHARED, GROUP, SUBSCRIPTION }

/** The calendar row of the detail view. [name] null = the calendar is not known (any more). */
data class CalendarLine(val name: String?, val color: Int?, val relation: CalendarRelation, val readOnly: Boolean)

/** An event as the detail screen shows it (TE-08, 9.9). */
data class DetailView(
    val ref: OccurrenceRef,
    val title: String,
    val calendar: CalendarLine,
    val time: TimeView,
    val recurrence: RecurrenceInfo,
    val location: String?,
    /** The reminders to show: alarms kept silently (EMAIL and others) are not listed (14.1 Nr. 11). */
    val reminders: List<ReminderSpec>,
    val description: String?,
    /** The pencil of the top bar (TE-14). */
    val canEdit: Boolean,
    /** The footer button "Termin löschen" (TE-08, TE-14). */
    val canDelete: Boolean,
    /** Why the event is read-only: the notice of the detail view; null when it can be changed or deleted. */
    val readOnly: ReadOnlyReason?,
    val hasConflict: Boolean,
    val uploadRejected: Boolean,
    /** Of an invitation: who invited (the notice names them); null when unknown. */
    val organizerName: String? = null,
    /** TE-05: the own colour of the event as the views show it (the nearest palette colour), null = the calendar colour. */
    val eventColor: Int? = null,
    /** TE-06 */
    val visibility: EventVisibility = EventVisibility.PUBLIC,
    /** TN-02: the organizer first, then the attendees with their answers; empty without attendees. */
    val attendees: List<Attendee> = emptyList(),
    /** TN-03: the invitation can be answered here (the segmented button instead of the read-only notice). */
    val canAnswer: Boolean = false,
    /** TN-03: the own answer the segmented button shows; null or NEEDS_ACTION = none chosen yet. */
    val ownAnswer: AttendeeStatus? = null,
) {
    val isRecurring: Boolean get() = recurrence !is RecurrenceInfo.None
}

/** What the detail screen draws. [view] null with [loading] false: the event is not there (any more). */
data class DetailState(
    val loading: Boolean = true,
    val view: DetailView? = null,
    /** A change is running: edit and delete do nothing meanwhile. */
    val busy: Boolean = false,
)

/** What a scope question is asked for (WH-05): the same type the platform is asked with ([AppPlatform.allowedScopes]). */
typealias ScopePurpose = de.lulurobb.nckalender.state.ScopePurpose

/** Requests of the detail model to its screen. */
sealed interface DetailEffect {
    /** Ask which events of the series (WH-05); [allowed] in the order of the dialog. */
    data class AskScope(val purpose: ScopePurpose, val allowed: List<SeriesScope>) : DetailEffect

    /** Ask "Termin löschen?" for an event that is not a series (TE-11), or a series with one possible scope. */
    data class ConfirmDelete(val title: String, val scope: SeriesScope) : DetailEffect

    /** Open the form for [ref] in [scope]. */
    data class OpenForm(val ref: OccurrenceRef, val scope: SeriesScope) : DetailEffect

    /** "Duplizieren" (TE-09): open the form "Neuer Termin" with the copy [fields]; nothing is saved yet. */
    data class OpenDuplicate(val fields: EventFields) : DetailEffect

    /** "Teilen" (TE-10) as a file: [ics] is the text of the file, [title] names it. */
    data class ShareFile(val title: String, val ics: String) : DetailEffect

    /** "Teilen" (TE-10) as text: the screen builds the text from the view it shows. */
    data object ShareText : DetailEffect

    /** The event is gone (deleted): close the detail screen. */
    data object Close : DetailEffect
}

/**
 * State holder of the event detail (9.1, 9.9, TE-08, TE-11, TE-14, WH-05). It shows `eventDetail(ref)` with the calendar
 * of the event and decides what the buttons do:
 * - Edit (only [DetailView.canEdit]): a series asks the scope (`allowedScopes`, WH-05), then [DetailEffect.OpenForm]; a
 *   single event opens the form with [SeriesScope.ALL].
 * - Delete (only [DetailView.canDelete]): a series asks the scope, a single event asks for confirmation (TE-11), then
 *   [delete] deletes, posts "Termin gelöscht" with "Rückgängig" and closes the screen. A refusal is a snackbar and the
 *   screen stays.
 * A series with only one allowed scope skips the scope question (it would have a single answer).
 */
class DetailModel(
    private val platform: AppPlatform,
    private val scope: CoroutineScope,
    private val time: TimeSource,
    private val messages: AppMessages,
    val ref: OccurrenceRef,
) {
    private val busy = MutableStateFlow(false)
    private val channel = Channel<DetailEffect>(Channel.BUFFERED)

    /** Effects for the screen: collect once. */
    val effects: Flow<DetailEffect> = channel.receiveAsFlow()

    val state: StateFlow<DetailState> = combine(platform.eventDetail(ref), platform.calendars, busy) { detail, calendars, running ->
        DetailState(loading = false, view = detail?.let { viewOf(it, calendars, time.zone) }, busy = running)
    }.stateIn(scope, SharingStarted.Eagerly, DetailState())

    /** The pencil: a series asks the scope first (WH-05). */
    fun onEdit() {
        val view = state.value.view ?: return
        if (!view.canEdit || busy.value) return
        scope.launch {
            val scopes = scopesOf(view, ScopePurpose.EDIT) ?: return@launch
            if (!view.isRecurring) {
                channel.send(DetailEffect.OpenForm(ref, SeriesScope.ALL))
            } else if (scopes.size == 1) {
                channel.send(DetailEffect.OpenForm(ref, scopes.single()))
            } else {
                channel.send(DetailEffect.AskScope(ScopePurpose.EDIT, scopes))
            }
        }
    }

    /**
     * "Duplizieren" in the "Mehr" menu (TE-09): asks the platform for the copy and opens the new-event form with it. A copy that is not
     * possible (the event is gone) is a snackbar.
     */
    fun onDuplicate() {
        if (state.value.view == null || busy.value) return
        scope.launch {
            val fields = try {
                platform.fieldsForDuplicate(ref)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (fields == null) messages.post(UiMessage.ChangeFailed) else channel.send(DetailEffect.OpenDuplicate(fields))
        }
    }

    /** "Als Datei teilen" (TE-10): the .ics text comes from the platform; without it the share fails with a snackbar. */
    fun shareAsFile() {
        val view = state.value.view ?: return
        scope.launch {
            val ics = try {
                platform.shareIcs(ref)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (ics == null) messages.post(UiMessage.ShareFailed) else channel.send(DetailEffect.ShareFile(view.title, ics))
        }
    }

    /** The system share could not be started (no file written, no share target, TE-10): the snackbar "Teilen nicht möglich". */
    fun onShareFailed() {
        messages.post(UiMessage.ShareFailed)
    }

    /** "Als Text teilen" (TE-10). */
    fun shareAsText() {
        if (state.value.view == null) return
        channel.trySend(DetailEffect.ShareText)
    }

    /**
     * TN-03: answers the invitation with [answer] (the whole series). The snackbar says "Antwort gesendet", or offline "Antwort wird
     * gesendet, sobald der Server erreichbar ist" (the answer waits in the queue, SY-04); a refusal is its reason. The same answer again
     * and a second tap while one runs do nothing.
     */
    fun answer(answer: InvitationAnswer) {
        val view = state.value.view ?: return
        if (!view.canAnswer || view.ownAnswer == answer.status || !busy.compareAndSet(expect = false, update = true)) return
        scope.launch {
            try {
                val result = try {
                    platform.answerInvitation(ref, answer)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    messages.post(UiMessage.ChangeFailed)
                    return@launch
                }
                val message = if (result is ChangeResult.Saved) {
                    UiMessage.InvitationAnswered(queued = platform.syncOverview.value.offline)
                } else {
                    result.toMessage(ChangeKind.CHANGED)
                }
                messages.post(message)
            } finally {
                busy.update { false }
            }
        }
    }

    /** "Termin löschen": a series asks the scope, a single event asks for confirmation (TE-11). */
    fun onDelete() {
        val view = state.value.view ?: return
        if (!view.canDelete || busy.value) return
        scope.launch {
            val scopes = scopesOf(view, ScopePurpose.DELETE) ?: return@launch
            if (view.isRecurring && scopes.size > 1) {
                channel.send(DetailEffect.AskScope(ScopePurpose.DELETE, scopes))
            } else {
                channel.send(DetailEffect.ConfirmDelete(view.title, if (view.isRecurring) scopes.single() else SeriesScope.ALL))
            }
        }
    }

    /** The user chose [chosen] in the scope question of [purpose]. */
    fun onScopeChosen(purpose: ScopePurpose, chosen: SeriesScope) {
        when (purpose) {
            ScopePurpose.EDIT -> {
                val view = state.value.view
                if (view != null && view.canEdit) channel.trySend(DetailEffect.OpenForm(ref, chosen))
            }
            ScopePurpose.DELETE -> delete(chosen)
        }
    }

    /**
     * Deletes with [chosen] (TE-11, WH-05): the answer becomes the snackbar "Termin gelöscht" with "Rückgängig" (GE-03),
     * or the reason of a refusal. Only a saved deletion closes the screen; a second call while one runs does nothing.
     */
    fun delete(chosen: SeriesScope) {
        val view = state.value.view ?: return
        if (!view.canDelete || !busy.compareAndSet(expect = false, update = true)) return
        scope.launch {
            try {
                val result = try {
                    platform.deleteEvent(ref, chosen)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    messages.post(UiMessage.ChangeFailed)
                    return@launch
                }
                messages.post(result.toMessage(ChangeKind.DELETED))
                if (result is ChangeResult.Saved) channel.send(DetailEffect.Close)
            } finally {
                busy.update { false }
            }
        }
    }

    /**
     * The scopes to offer, in the order of the dialog. Null (after a snackbar) when the platform allows none: a series
     * that cannot be changed in any scope is refused (`SCOPE_NOT_ALLOWED`). [purpose] is the action asked for (a calendar may
     * allow deleting but not changing, TE-11).
     */
    private suspend fun scopesOf(view: DetailView, purpose: ScopePurpose): List<SeriesScope>? {
        val allowed = try {
            platform.allowedScopes(ref, dayShift = false, purpose = purpose)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            messages.post(UiMessage.ChangeFailed)
            return null
        }
        val ordered = SCOPE_ORDER.filter { it in allowed }
        if (ordered.isEmpty() && view.isRecurring) {
            messages.post(UiMessage.ChangeRejected(ChangeRejection.SCOPE_NOT_ALLOWED))
            return null
        }
        return ordered.ifEmpty { listOf(SeriesScope.ALL) }
    }

    companion object {
        /** The order of the options in the scope question (DESIGN 6.8). */
        val SCOPE_ORDER = listOf(SeriesScope.THIS, SeriesScope.THIS_AND_FOLLOWING, SeriesScope.ALL)

        /** The view of [detail] for [calendars]; times in [zone]. Pure, so the rights and notices are tested directly. */
        fun viewOf(detail: EventDetail, calendars: List<CalendarInfo>, zone: ZoneId): DetailView {
            val calendar = calendars.firstOrNull { it.id == detail.calendarId }
            val readOnly = when {
                detail.isInvitation -> ReadOnlyReason.INVITATION
                !detail.canEdit && !detail.canDelete -> ReadOnlyReason.CALENDAR
                else -> null
            }
            return DetailView(
                ref = detail.ref,
                title = detail.title,
                calendar = calendarView(calendar, readOnly != null),
                time = timeView(detail.time, zone),
                recurrence = detail.recurrence,
                location = detail.location?.trim()?.ifEmpty { null },
                reminders = detail.reminders.filter { ReminderOptions.isShown(it) },
                description = detail.description?.trim()?.ifEmpty { null },
                canEdit = detail.canEdit && !detail.isInvitation,
                canDelete = detail.canDelete && !detail.isInvitation,
                readOnly = readOnly,
                hasConflict = detail.hasConflict,
                uploadRejected = detail.uploadRejected,
                organizerName = detail.organizerName?.trim()?.ifEmpty { null },
                eventColor = EventColors.displayArgb(detail.color),
                visibility = detail.visibility,
                attendees = detail.attendees,
                canAnswer = detail.isInvitation && detail.canAnswer,
                ownAnswer = detail.ownAnswer,
            )
        }

        private fun calendarView(calendar: CalendarInfo?, readOnly: Boolean): CalendarLine {
            if (calendar == null) return CalendarLine(null, null, CalendarRelation.OWN, readOnly)
            val relation = when (calendar.kind) {
                CalendarKind.OWN -> CalendarRelation.OWN
                CalendarKind.SHARED -> if (calendar.shareKind == ShareKind.GROUP) CalendarRelation.GROUP else CalendarRelation.SHARED
                CalendarKind.SUBSCRIPTION -> CalendarRelation.SUBSCRIPTION
            }
            return CalendarLine(calendar.displayName, calendar.color, relation, calendar.rights.readOnly)
        }

        fun timeView(time: EventTime, zone: ZoneId): TimeView = when (time) {
            is EventTime.AllDay -> TimeView.AllDay(time.start, maxOf(time.start, time.endInclusive))
            is EventTime.Timed -> TimeView.Timed(LocalDateTime.ofInstant(time.start, zone), LocalDateTime.ofInstant(time.end, zone))
        }
    }
}
