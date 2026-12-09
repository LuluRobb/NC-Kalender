package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.calendar.DefaultCalendarChooser
import de.lulurobb.nckalender.core.calendar.acceptsNewEvents
import de.lulurobb.nckalender.core.intent.InsertEventRequest
import de.lulurobb.nckalender.core.reminder.ReminderRefresher
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.store.DeleteOutcome
import de.lulurobb.nckalender.core.store.LocalEditResult
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectContentUnavailableException
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.QueuePosition
import de.lulurobb.nckalender.core.store.StoredObject
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.ical.alarm.AlarmCodec
import de.lulurobb.nckalender.ical.event.AttendeeLines
import de.lulurobb.nckalender.ical.event.EditResult
import de.lulurobb.nckalender.ical.event.EventContent
import de.lulurobb.nckalender.ical.event.EventEditor
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.event.NewEventBuilder
import de.lulurobb.nckalender.ical.event.ParsedEvent
import de.lulurobb.nckalender.ical.event.SeriesEditor
import de.lulurobb.nckalender.ical.recur.OccurrenceSpec
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsEquivalence
import de.lulurobb.nckalender.ical.text.IcsParseException
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.InvitationAnswer
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

/** What a series question is asked for: changing or deleting. A calendar may allow one and not the other (TE-14). */
enum class ScopeIntent { EDIT, DELETE }

/**
 * Creates, changes, moves and deletes events and takes the change back (TE-01 to TE-03, TE-07, TE-11, TE-12 to TE-16,
 * WH-05 to WH-07, ER-01, ER-02, ER-11, GE-02, GE-03, GE-08, GE-15, docs/architektur.md 6.6 to 6.10, 7.6, 8.7, 9.9). It works on
 * the local database only (SY-03): every change is one transaction that writes the raw text (the occurrences follow
 * through the store's write listener) and the queue row (7.6); afterwards the reminder planning is told
 * ([ReminderRefresher]) and a sync is requested ([SyncTrigger.LOCAL_CHANGE], SY-05). Both calls are best effort: an exception
 * from them never turns a saved change into a failure. The text of the change comes from `:ical` (`EventEditor`,
 * `SeriesEditor`, `NewEventBuilder`); this class decides about rights, calendars, queue order and undo. The shape follows
 * `AppPlatform` (9.1), so the later adapter maps one to one.
 *
 * **Rights (TE-14, 14.1 Nr. 7).** A calendar that does not allow it, and every invitation (an event of another organizer
 * that lists the user), is refused with [ChangeRejection.READ_ONLY]; nothing is written. A change needs `canModify`, a
 * delete `canDelete` (a partial delete of a series is a change and needs `canModify` too), a new event or a new object
 * `canCreate` in a calendar that is shown (a hidden calendar is refused as a target). As long as the account has no addresses
 * yet, an event with an ORGANIZER and an ATTENDEE counts as an invitation (the safe reading, see [InvitationGuard]).
 *
 * **Changing ([updateEvent], [moveEvent]).** The editor writes the smallest change (TE-13); equal content gives no change,
 * no queue row and no undo token. The zone of an existing event comes from the stored event, never from the form (TE-12).
 * The form of [fieldsForEdit] is remembered (in memory, by occurrence and scope): [updateEvent] writes only the fields the user changed
 * against it and takes every other field from the stored event as it is now, so a change that arrived through a sync while the form was
 * open is not reverted; reminders are merged (the ones the user removed or added against the remembered form). Without a remembered form
 * the saved form counts as a whole. The long work (the editor, the series editor) runs before the write transaction; the transaction
 * checks that the object still has the version and text that were read and reads again otherwise.
 *
 * A different [EventFields.calendarId] moves the object: the object is created in the new calendar (same UID, new address
 * `<uuid>.ics`) and then deleted in the old one, in this order in the queue (7.6). A move needs `canDelete` in the old
 * and `canCreate` in the new calendar, and is refused ([ChangeRejection.SCOPE_NOT_ALLOWED]) for "only this occurrence" of a series (the
 * form locks the calendar there, 6.7), while the old object is in conflict (the user resolves it first), and when the new calendar
 * already holds an object with that UID, a tombstone included (two objects with one UID block each other on the server). "This and
 * all following" that splits a series writes the new series into the chosen calendar and leaves the old one where it is: new series
 * first, then the old one with its queue row moved to the end (6.7 step 5, 7.6); a split is refused as well while the old object is in
 * conflict.
 *
 * **Attendees (TN-01, TN-03, TN-04).** The form's attendees ([EventFields.attendees], null = unchanged) are merged like the other fields and
 * written by the editor; the first attendee of an event brings the user as `ORGANIZER` (the first address of `calendar-user-address-set`, the
 * display name as `CN`), and the server mails the invitations (implicit scheduling; the app never sends mail and never sets
 * `x-nc-scheduling: false` for own events). The form edits the attendees without the organizer's own line; the user's additions and
 * removals are applied to the attendees as they are stored now. Attendees change only in calendars of kind OWN and only for events without
 * organizer or organized by the user ([fieldsForEdit] gives null attendees for a foreign organizer); otherwise, and when adding attendees
 * without a known user address (the server would invite nobody), the change is refused with [ChangeRejection.ATTENDEES_NOT_ALLOWED]. [answerInvitation] is the one change allowed on an invitation: it sets the
 * user's `PARTSTAT` on the whole series and queues the object like any edit (works offline, SY-04); the server sends the REPLY to the
 * organizer. Editing and deleting an invitation stay refused. An imported foreign invitation (`suppress_scheduling`) cannot be answered: the
 * server would not reach its organizer, so it stays read-only.
 *
 * **Default reminders (ER-02, 8.7).** Only [newEventFields] and [fieldsForInsert] put the default reminder (ES-05, ES-06) into the
 * form; [createEvent] writes the reminders it gets, so the user can remove it (one of the wrong kind for the event is converted to the
 * nearest one: minutes before start become days before at 9:00 on an all-day event, days before become minutes). Changing,
 * moving, importing and undo never add one.
 *
 * **Undo (GE-03, 9.9, 14.1 Nr. 6).** [updateEvent], [moveEvent] and [deleteEvent] return [ChangeResult.Saved] with an
 * [UndoToken] if something was written. The service keeps the old raw texts in memory; [undo] is a new local change that
 * restores them, also after the upload:
 *
 * | change | undo |
 * |---|---|
 * | change, move by gesture, partial delete (EXDATE, UNTIL) | the old text is written as a new change (queue row keeps its place); if the change was uploaded already, SEQUENCE is the higher of both plus one and DTSTAMP is now, so no client sees a version go back |
 * | split | old series back to its old text, then the new series is deleted (never sent: removed at once); the tombstone of the new series waits in the upload until the old series is uploaded |
 * | calendar change | the old object comes back in the old calendar (a tombstone is lifted, an object the server already deleted is created again with the same UID and address), then the copy in the new calendar is deleted |
 * | delete of an object | the tombstone is lifted (`LocalStore.restoreTombstone`, the queue row becomes a PUT), or the object is created again with the same UID and address if the DELETE was confirmed (or it never reached the server) |
 *
 * An undo only goes on if every object it touches is still exactly as the change left it (`local_version` and equivalent text); otherwise
 * nothing is changed and the result is `Rejected(NOT_FOUND)` (another device changed it, it was edited or deleted again, it is gone). The rights
 * are checked per step like for the forward change (`READ_ONLY`). A token is valid for [undoTtl] (the snackbar shows 8 s, the window is 10 s),
 * is used up after its undo went through (also by a refusal) and not by a failure of the transaction, and is lost when the process ends. A token
 * exists only after its change was committed.
 *
 * Writing calls are serialised; they block on the IO dispatcher of the store.
 *
 * @param requestSync asks for a sync run (`SyncCoordinator.request`, `SyncScheduler.requestSoon`)
 * @param newFileName the file name of a new address (`<uuid>.ics`) for a moved object; tests pass a fixed one
 * @param undoTtl how long an undo token stays valid
 * @param maxUndoEntries how many tokens are kept
 */
class EventService(
    private val store: LocalStore,
    private val reader: EventReader,
    private val editor: EventEditor,
    private val seriesEditor: SeriesEditor,
    private val builder: NewEventBuilder,
    private val chooser: DefaultCalendarChooser,
    private val settings: SettingsService,
    private val reminders: ReminderRefresher,
    private val requestSync: (SyncTrigger) -> Unit,
    private val time: TimeSource,
    private val newFileName: () -> String = { UUID.randomUUID().toString() + ".ics" },
    undoTtl: Duration = UNDO_TTL,
    maxUndoEntries: Int = MAX_UNDO_ENTRIES,
) {
    private val lock = Mutex()
    private val undoSteps = UndoRegistry(undoTtl, maxUndoEntries)
    private val bases = FormBases(MAX_FORMS)

    // ---- forms ----

    /**
     * The values of the form "new event" (GE-02, GE-08, GE-15, TE-15, ER-02): [start] null = the next full hour (all-day: today),
     * [end] null = start plus the default duration (ES-04, all-day: one day); for an all-day event [end] gives the last
     * day (inclusive) if it is after [start]. The calendar is the preselected one (TE-15, `DefaultCalendarChooser`), or
     * `CalendarId(0)` if no calendar takes new events (the form cannot save). The time zone is the device zone (TE-12).
     * The reminders are the default reminder for the kind of event (ES-05, ES-06), see [defaultReminders]. No recurrence.
     */
    suspend fun newEventFields(start: LocalDateTime?, end: LocalDateTime?, allDay: Boolean): EventFields {
        val zone = time.zone()
        return newFields(allDay, start?.atZone(zone)?.toInstant(), end?.atZone(zone)?.toInstant(), start?.toLocalDate(), end?.toLocalDate())
    }

    /**
     * The form for "add to calendar" from another app (IM-03, 10.1): [newEventFields] with the title, description, location,
     * times and recurrence of the [request] (the times are instants, so a time in the hour that happens twice at the end of summer time
     * is not lost). It carries the default reminder (8.7), which the user can remove.
     */
    suspend fun fieldsForInsert(request: InsertEventRequest): EventFields =
        newFields(request.allDay, request.start, request.end, request.firstDay, request.lastDay).copy(
            title = request.title.orEmpty(),
            description = request.description,
            location = request.location,
            recurrence = request.recurrence,
        )

    private suspend fun newFields(allDay: Boolean, start: Instant?, end: Instant?, firstDay: LocalDate?, lastDay: LocalDate?): EventFields {
        val zone = time.zone()
        val now = time.now()
        val eventTime = if (allDay) {
            val first = firstDay ?: LocalDate.ofInstant(now, zone)
            EventTime.AllDay(first, lastDay?.takeIf { it.isAfter(first) } ?: first)
        } else {
            val begin = start ?: NewEventDefaults.nextFullHour(now, zone).atZone(zone).toInstant()
            EventTime.Timed(begin, end?.takeIf { it.isAfter(begin) } ?: begin.plus(settings.defaultDuration()), zone.id)
        }
        return EventFields(
            title = "",
            time = eventTime,
            calendarId = chooser.choose() ?: NO_CALENDAR,
            description = null,
            location = null,
            reminders = defaultReminders(allDay),
            recurrence = RecurrenceChoice.None,
        )
    }

    /** The default reminder of a new event (ER-02): ES-05 for a timed, ES-06 for an all-day event; empty for "none". */
    fun defaultReminders(allDay: Boolean): List<ReminderSpec> {
        val current = settings.settings.value
        val spec = if (allDay) AlarmCodec.defaultFor(current.defaultAllDayReminder) else AlarmCodec.defaultFor(current.defaultTimedReminder)
        return listOfNotNull(spec)
    }

    /**
     * The values of the form for changing [ref] (TE-01, TE-02, TE-07, WH-05): the occurrence as it shows, with
     * [RecurrenceChoice.Unchanged]. The reminders include the ones the form does not show ([ReminderSpec.Kept] with
     * `visible = false`): the form has to hand them back, or they are deleted (TE-13). A field an override does not have
     * shows the one of the series, like the detail does. The result is remembered as the base of the later [updateEvent] for
     * the same [ref] and [scope] (see the class description). Null if the occurrence does not exist, is cancelled, or cannot be
     * changed (read-only calendar, invitation).
     */
    suspend fun fieldsForEdit(ref: OccurrenceRef, scope: SeriesScope): EventFields? =
        withContext(store.ioDispatcher) {
            val zone = time.zone()
            val obj = store.storedObject(ref.objectId)
            val calendar = obj?.let { store.calendar(it.calendarId) }
            val text = obj?.let { readText(it.id) }
            val parsed = text?.let { parse(it, zone) }
            val addresses = userAddresses()
            val occurrence = parsed?.let { occurrenceOf(it, ref.recurrenceKey, zone, addresses) }
            if (obj == null || calendar == null || obj.deleted || obj.component != ComponentType.VEVENT || !calendar.rights.canModify ||
                parsed == null || occurrence == null || occurrence.content.isCancelled || isInvitation(occurrence, parsed, addresses)
            ) {
                null
            } else {
                fieldsOf(occurrence.inherited, calendar.id).also { bases.put(ref, scope, it) }
            }
        }

    /**
     * The values of the form "new event" for "Duplizieren" (TE-09): the occurrence [ref] as the detail shows it, as a new event: the same
     * title, time, description, location, reminders (silent kept alarms are left out), recurrence (a rule the form cannot show becomes none),
     * colour and visibility. No attendees, no organizer and a new UID come from creating it (nothing else is copied). The calendar is the one of the
     * event if it takes new events, else the preselected one. Allowed for events the user may only read, too: the copy is a new event. Nothing is
     * saved here. Null if the occurrence does not exist or is cancelled.
     */
    suspend fun fieldsForDuplicate(ref: OccurrenceRef): EventFields? =
        withContext(store.ioDispatcher) {
            val zone = time.zone()
            val obj = store.storedObject(ref.objectId)
            val text = obj?.let { readText(it.id) }
            val parsed = text?.let { parse(it, zone) }
            val occurrence = parsed?.let { occurrenceOf(it, ref.recurrenceKey, zone, userAddresses()) }
            if (obj == null || obj.deleted || obj.component != ComponentType.VEVENT || occurrence == null || occurrence.content.isCancelled) {
                null
            } else {
                val content = occurrence.inherited
                val calendar = if (target(obj.calendarId)?.takesNewObjects == true) obj.calendarId else chooser.choose() ?: NO_CALENDAR
                val rule = content.recurrence
                EventFields(
                    title = content.title,
                    time = content.time,
                    calendarId = calendar,
                    description = content.description,
                    location = content.location,
                    reminders = content.reminders.filter { it !is ReminderSpec.Kept },
                    recurrence = if (rule is RecurrenceInfo.Representable) RecurrenceChoice.Set(rule.spec) else RecurrenceChoice.None,
                    color = content.color,
                    visibility = content.visibility,
                )
            }
        }

    /**
     * The scopes the series question offers for [ref] (WH-05, WH-06, 14.1 Nr. 13): a single event has only
     * [SeriesScope.ALL]; for a series all three, except that a day shift of a rule the form cannot show offers neither ALL nor
     * THIS_AND_FOLLOWING ([dayShift]; [recurrenceUnchanged] false if the user sets the recurrence anew in the same change). For
     * [ScopeIntent.DELETE] the day shift does not matter and a calendar that allows deleting but not changing offers only ALL (a
     * partial delete of a series is a change). Empty if the occurrence does not exist, the calendar does not allow the [intent], or it is
     * an invitation.
     */
    suspend fun allowedScopes(
        ref: OccurrenceRef,
        dayShift: Boolean,
        intent: ScopeIntent = ScopeIntent.EDIT,
        recurrenceUnchanged: Boolean = true,
    ): Set<SeriesScope> =
        withContext(store.ioDispatcher) {
            val zone = time.zone()
            val obj = store.storedObject(ref.objectId)
            val calendar = obj?.let { store.calendar(it.calendarId) }
            val text = obj?.let { readText(it.id) }
            val allowed = calendar != null && when (intent) {
                ScopeIntent.EDIT -> calendar.rights.canModify
                ScopeIntent.DELETE -> calendar.rights.canDelete
            }
            if (obj == null || calendar == null || text == null || obj.deleted || obj.component != ComponentType.VEVENT || !allowed) {
                emptySet()
            } else {
                val parsed = parse(text, zone)
                val addresses = userAddresses()
                val occurrence = parsed?.let { occurrenceOf(it, ref.recurrenceKey, zone, addresses) }
                if (parsed == null || occurrence == null || isInvitation(occurrence, parsed, addresses)) {
                    emptySet()
                } else {
                    val scopes = seriesEditor.allowedScopes(text, ref.recurrenceKey, dayShift && intent == ScopeIntent.EDIT, zone, recurrenceUnchanged)
                    if (intent == ScopeIntent.DELETE && !calendar.rights.canModify) scopes.intersect(setOf(SeriesScope.ALL)) else scopes
                }
            }
        }

    // ---- writing ----

    /**
     * Creates a new event (TE-01 to TE-03, TE-07, TE-12, TE-15, TE-16, WH-01 to WH-04, ER-01): the object is written with the
     * device zone and a VTIMEZONE (6.10), queued as a PUT at the end (SY-04), and the calendar becomes the last used one
     * (TE-15). The reminders are [EventFields.reminders] (converted if of the wrong kind, see the class description). No undo token
     * ("Termin angelegt" has no undo, 9.9). Refused: an unknown calendar ([ChangeRejection.NOT_FOUND]), one that does not take new
     * events or is hidden (`READ_ONLY`), an end before the start (`END_BEFORE_START`), a recurrence that cannot be written
     * (`SCOPE_NOT_ALLOWED`).
     */
    suspend fun createEvent(fields: EventFields): ChangeResult = write { now, zone -> create(fields, now, zone) }

    /**
     * Saves the form for [ref] (TE-01, TE-02, TE-07, TE-13, TE-14, WH-05 to WH-07, ER-01): see the class description for the
     * calendar change, the scopes and the merge with what is stored. Returns `Saved(null)` without writing if nothing changed.
     */
    suspend fun updateEvent(ref: OccurrenceRef, scope: SeriesScope, fields: EventFields): ChangeResult =
        write { now, zone -> runPlanned { planChange(ref, scope, fields, null, now, zone) } }

    /**
     * A move or a change of the duration by gesture (GE-03, WH-05): like [updateEvent] with the values of the event as they are
     * and only [newTime] replaced. The zone in a timed [newTime] is not used, the event keeps its own (TE-12). No default reminder.
     */
    suspend fun moveEvent(ref: OccurrenceRef, scope: SeriesScope, newTime: EventTime): ChangeResult =
        write { now, zone -> runPlanned { planChange(ref, scope, null, newTime, now, zone) } }

    /**
     * Deletes [ref] with [scope] (TE-09, TE-11, WH-05, WH-06): a single event, "all" and the first occurrence with "this and
     * all following" delete the object (a tombstone and a DELETE in the queue, or removed at once if it never reached the
     * server, 7.6); otherwise the series is changed in place (EXDATE, UNTIL). Needs `canDelete` (and `canModify` for the partial
     * delete); an invitation is refused.
     */
    suspend fun deleteEvent(ref: OccurrenceRef, scope: SeriesScope): ChangeResult =
        write { now, zone -> runPlanned { planDelete(ref, scope, now, zone) } }

    /**
     * Answers the invitation [ref] with [answer] (TN-03): the user's `PARTSTAT` on the whole series (MVP: one answer for all occurrences),
     * `DTSTAMP` now, `SEQUENCE` unchanged, queued as a PUT (offline too, SY-04); the server sends the REPLY. `Saved(null)` (no undo) also when
     * the answer was given already. Refused with [ChangeRejection.READ_ONLY]: not an invitation (an own event, the user not an attendee, no
     * user address known), a calendar that does not allow changes, an imported foreign invitation; `NOT_FOUND` for an unknown occurrence.
     */
    suspend fun answerInvitation(ref: OccurrenceRef, answer: InvitationAnswer): ChangeResult =
        write { now, zone -> runPlanned { planAnswer(ref, answer, now, zone) } }

    /**
     * Takes back the change of [token] (GE-03, 9.9, 14.1 Nr. 6): see the class description. `Saved(null)` if it worked;
     * `Rejected(NOT_FOUND)` if the token is unknown, used or expired, an object is not as the change left it, or the old state
     * cannot be restored (the calendar is gone, the address is taken again); `Rejected(READ_ONLY)` if a right was revoked meanwhile;
     * then nothing was changed.
     */
    suspend fun undo(token: UndoToken): ChangeResult =
        write { now, _ ->
            val steps = undoSteps.peek(token, now)
            val outcome = if (steps == null) {
                reject(ChangeRejection.NOT_FOUND)
            } else {
                try {
                    store.transaction { undoNow(steps, now) }
                } catch (refused: UndoRefused) {
                    reject(refused.reason)
                }
            }
            Outcome(outcome.result, outcome.changed, consume = token)
        }

    // ---- plumbing ----

    /**
     * The result of one write: what to answer, which objects to tell the reminder planning about, the undo steps of the change (a token is
     * made after the commit) and the token that this write used up.
     */
    private class Outcome(
        val result: ChangeResult,
        val changed: List<ObjectId> = emptyList(),
        val steps: List<UndoStep>? = null,
        val consume: UndoToken? = null,
    )

    private fun reject(reason: ChangeRejection): Outcome = Outcome(ChangeResult.Rejected(reason))

    private fun saved(changed: List<ObjectId>, steps: List<UndoStep>?): Outcome = Outcome(ChangeResult.Saved(null), changed, steps)

    /** Thrown inside the undo transaction to roll it back when a step cannot be done; the undo answers with [reason]. */
    private class UndoRefused(val reason: ChangeRejection) : RuntimeException(null, null, false, false)

    private suspend fun write(block: (Instant, ZoneId) -> Outcome): ChangeResult {
        // An exception leaves here: no token was made and none is used up.
        val outcome = lock.withLock { withContext(store.ioDispatcher) { block(time.now(), time.zone()) } }
        var result = outcome.result
        val steps = outcome.steps
        if (steps != null && result is ChangeResult.Saved) result = ChangeResult.Saved(undoSteps.add(steps, time.now()))
        outcome.consume?.let(undoSteps::remove)
        if (outcome.changed.isNotEmpty()) notifyChanged(outcome.changed)
        return result
    }

    /** Best effort after the commit: the change is saved whatever these two do. */
    private fun notifyChanged(ids: List<ObjectId>) {
        try {
            reminders.objectsChanged(ids)
        } catch (_: Exception) {
            // The reminders are re-planned at the next start and after the next sync.
        }
        try {
            requestSync(SyncTrigger.LOCAL_CHANGE)
        } catch (_: Exception) {
            // The periodic sync picks the change up.
        }
    }

    /** A step before the transaction (the long work) or the write itself. */
    private sealed interface Plan {
        class Done(val outcome: Outcome) : Plan

        /** [commit] runs in the transaction, only while the object still has [version] and [text]. */
        class Write(val id: ObjectId, val version: Long, val text: String, val commit: (StoredObject) -> Outcome) : Plan
    }

    private fun done(reason: ChangeRejection): Plan = Plan.Done(reject(reason))

    /**
     * Plans outside of the transaction (the editors expand series, which can take long) and writes inside it. If the object changed in
     * between (a sync, a download) the plan is made again, three times at most.
     */
    private fun runPlanned(planner: () -> Plan): Outcome {
        repeat(MAX_PLAN_ATTEMPTS) {
            when (val plan = planner()) {
                is Plan.Done -> return plan.outcome
                is Plan.Write -> {
                    val outcome = store.transaction {
                        val current = store.storedObject(plan.id)
                        if (current != null && !current.deleted && current.localVersion == plan.version && readText(plan.id) == plan.text) plan.commit(current) else null
                    }
                    if (outcome != null) return outcome
                }
            }
        }
        return reject(ChangeRejection.NOT_FOUND)
    }

    private class Target(val info: CalendarInfo, val href: String) {
        fun hrefFor(fileName: String): String = (if (href.endsWith("/")) href else "$href/") + fileName
    }

    private fun target(id: CalendarId): Target? {
        val info = store.calendar(id) ?: return null
        val row = store.database.calendarQueries.selectCalendarById(id.value).executeAsOneOrNull() ?: return null
        return Target(info, row.href)
    }

    /** A calendar that takes a new object from this app: it allows creating events and is shown (a hidden calendar is no target). */
    private val Target.takesNewObjects: Boolean get() = info.acceptsNewEvents && !info.hidden

    private fun userAddresses(): List<String> =
        store.database.accountQueries.selectAccount().executeAsOneOrNull()?.user_addresses.orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }

    private fun readText(id: ObjectId): String? =
        try {
            store.objectContent(id)
        } catch (_: ObjectContentUnavailableException) {
            null
        }

    private fun parse(text: String, zone: ZoneId): ParsedEvent? =
        try {
            reader.parse(IcsParser.parse(text), zone)
        } catch (_: IcsParseException) {
            null
        }

    private fun before(obj: StoredObject, text: String): ObjectBefore =
        ObjectBefore(obj.id, obj.calendarId, obj.href, obj.uid, text, obj.suppressScheduling)

    private fun fieldsOf(content: EventContent, calendarId: CalendarId): EventFields =
        EventFields(
            title = content.title,
            time = content.time,
            calendarId = calendarId,
            description = content.description,
            location = content.location,
            reminders = content.reminders,
            recurrence = RecurrenceChoice.Unchanged,
            color = content.color,
            visibility = content.visibility,
            attendees = visibleAttendees(content),
        )

    /**
     * TN-01: the attendees the form edits: without the organizer's own attendee line (it is not a removable chip); null if the event has an
     * organizer other than the user (the attendees cannot be edited, the form hides the field).
     */
    private fun visibleAttendees(content: EventContent): List<Attendee>? {
        val organizer = content.organizer
        if (organizer != null && !organizer.isUser) return null
        return content.attendees.filter { organizer == null || it.key != organizer.key }
    }

    /** [visible] with the organizer's own attendee line added back, unless no other attendee is left (then both go, with the ORGANIZER). */
    private fun withOrganizerLine(visible: List<Attendee>?, content: EventContent): List<Attendee>? {
        if (visible == null) return null
        val organizer = content.organizer ?: return visible
        val own = content.attendees.firstOrNull { it.key == organizer.key } ?: return visible
        return if (visible.isEmpty() || visible.any { it.key == own.key }) visible else visible + own
    }

    /** One occurrence as read: [content] as the editor sees it, [inherited] as the detail shows it (an override takes missing fields from the series). */
    private class Occurrence(val spec: OccurrenceSpec, val content: EventContent, val inherited: EventContent)

    private fun occurrenceOf(parsed: ParsedEvent, key: String, zone: ZoneId, addresses: List<String>): Occurrence? {
        val spec = reader.occurrence(parsed, key, zone) ?: return null
        val content = reader.content(parsed, spec.source, spec.time, zone, addresses)
        val inherited = if (spec.source !== parsed.master) inheritMissing(content, spec.source, parsed.master) else content
        return Occurrence(spec, content, inherited)
    }

    private fun isInvitation(occurrence: Occurrence, parsed: ParsedEvent, addresses: List<String>): Boolean =
        occurrence.content.isInvitation || (addresses.isEmpty() && InvitationGuard.hasOrganizerAndAttendee(occurrence.spec.source, parsed.master))

    /** An override without SUMMARY, DESCRIPTION or LOCATION shows the series' value, as the detail and the list do. */
    private fun inheritMissing(content: EventContent, override: IcsComponent, master: IcsComponent): EventContent =
        content.copy(
            title = if (override.property("SUMMARY") == null) master.property("SUMMARY")?.text().orEmpty() else content.title,
            description = if (override.property("DESCRIPTION") == null) master.property("DESCRIPTION")?.text()?.takeIf { it.isNotEmpty() } else content.description,
            location = if (override.property("LOCATION") == null) master.property("LOCATION")?.text()?.takeIf { it.isNotEmpty() } else content.location,
            color = if (override.property("COLOR") == null) master.property("COLOR")?.value?.trim()?.takeIf { it.isNotEmpty() } else content.color,
            visibility = if (override.property("CLASS") == null) EventVisibility.fromIcs(master.property("CLASS")?.value) else content.visibility,
        )

    // ---- create ----

    private fun create(fields: EventFields, now: Instant, zone: ZoneId): Outcome {
        val calendar = target(fields.calendarId) ?: return reject(ChangeRejection.NOT_FOUND)
        if (!calendar.takesNewObjects) return reject(ChangeRejection.READ_ONLY)
        val allDay = fields.time is EventTime.AllDay
        val usable = fields.copy(reminders = fields.reminders.map { fit(it, allDay) })
        when (builder.check(usable, zone)) {
            null -> Unit
            NewEventBuilder.Problem.END_BEFORE_START -> return reject(ChangeRejection.END_BEFORE_START)
            NewEventBuilder.Problem.RECURRENCE_NOT_WRITABLE, NewEventBuilder.Problem.REMINDER_DOES_NOT_FIT_EVENT -> return reject(ChangeRejection.SCOPE_NOT_ALLOWED)
        }
        val attendees = fields.attendees.orEmpty()
        val organizer = organizerIdentity()
        if (attendees.isNotEmpty() && (organizer == null || calendar.info.kind != CalendarKind.OWN)) return reject(ChangeRejection.ATTENDEES_NOT_ALLOWED)
        val event = builder.build(usable, now, zone)
        val text = AttendeeLines.withAttendees(event.text, attendees, organizer, userAddresses())
        val id = store.transaction {
            val created = store.insertLocalObject(calendar.info.id, calendar.hrefFor(event.fileName), event.uid, text, DerivedColumns.of(text, userAddresses()), now)
            store.database.accountQueries.updateLastUsedCalendar(calendar.href)
            created
        }
        return saved(listOf(id), null)
    }

    /** A reminder of the wrong kind for the event, as the nearest one of the right kind. */
    private fun fit(reminder: ReminderSpec, allDay: Boolean): ReminderSpec =
        when {
            reminder is ReminderSpec.BeforeStart && allDay -> ReminderSpec.AllDayAt(reminder.minutes / MINUTES_PER_DAY, DEFAULT_ALL_DAY_TIME)
            reminder is ReminderSpec.AllDayAt && !allDay -> ReminderSpec.BeforeStart(reminder.daysBefore * MINUTES_PER_DAY)
            else -> reminder
        }

    // ---- change ----

    /** [fields] is the form; null with [newTime] is a move by gesture. Reads and computes only; the write is in the returned plan. */
    private fun planChange(ref: OccurrenceRef, scope: SeriesScope, fields: EventFields?, newTime: EventTime?, now: Instant, zone: ZoneId): Plan {
        val obj = store.storedObject(ref.objectId)
        if (obj == null || obj.deleted || obj.component != ComponentType.VEVENT) return done(ChangeRejection.NOT_FOUND)
        val source = target(obj.calendarId) ?: return done(ChangeRejection.NOT_FOUND)
        if (!source.info.rights.canModify) return done(ChangeRejection.READ_ONLY)
        val text = readText(obj.id) ?: return done(ChangeRejection.NOT_FOUND)
        val addresses = userAddresses()
        val parsed = parse(text, zone) ?: return done(ChangeRejection.NOT_FOUND)
        val occurrence = occurrenceOf(parsed, ref.recurrenceKey, zone, addresses) ?: return done(ChangeRejection.NOT_FOUND)
        if (isInvitation(occurrence, parsed, addresses)) return done(ChangeRejection.READ_ONLY)

        val current = fieldsOf(occurrence.content, obj.calendarId)
        val effective = when {
            fields == null -> current.copy(time = newTime ?: current.time)
            else -> bases.get(ref, scope)?.let { merge(it, fields, current) } ?: fields
        }

        val moving = effective.calendarId != obj.calendarId
        val destination: Target? = if (moving) target(effective.calendarId) ?: return done(ChangeRejection.NOT_FOUND) else null
        if (destination != null && !destination.takesNewObjects) return done(ChangeRejection.READ_ONLY)
        val recurring = RecurrenceCodec.isRecurring(parsed.master) && !parsed.isStandaloneOverride
        if (moving && recurring && scope == SeriesScope.THIS) return done(ChangeRejection.SCOPE_NOT_ALLOWED)
        if (moving && obj.state == ObjectState.CONFLICT) return done(ChangeRejection.SCOPE_NOT_ALLOWED)

        fun planWrite(commit: (StoredObject) -> Outcome): Plan = Plan.Write(obj.id, obj.localVersion, text, commit)

        // TN-01: attendees change only in own calendars, for events without organizer or organized by the user (decision of the owner).
        val organizer = organizerIdentity()
        val attendees = withOrganizerLine(effective.attendees, occurrence.content)
        val (removed, added) = attendees?.let { AttendeeLines.delta(occurrence.content.attendees, it) } ?: (emptySet<String>() to emptyList())
        if (removed.isNotEmpty() || added.isNotEmpty()) {
            val ownCalendar = (destination ?: source).info.kind == CalendarKind.OWN
            val ownEvent = occurrence.content.organizer?.isUser ?: (added.isEmpty() || organizer != null)
            if (!ownCalendar || !ownEvent) return done(ChangeRejection.ATTENDEES_NOT_ALLOWED)
        }
        val written = effective.copy(attendees = attendees)

        return when (val result = editor.apply(text, ref.recurrenceKey, written, scope, now, zone, addresses, organizer)) {
            is EditResult.Rejected -> done(result.reason)
            EditResult.Unchanged ->
                if (destination == null) Plan.Done(saved(emptyList(), null)) else planWrite { moveObject(it, text, text, source, destination, now, addresses) }
            is EditResult.Changed ->
                if (destination == null) planWrite { editInPlace(it, text, result.text, now, addresses) } else planWrite { moveObject(it, text, result.text, source, destination, now, addresses) }
            is EditResult.Split -> {
                val calendar = destination ?: source
                when {
                    obj.state == ObjectState.CONFLICT -> done(ChangeRejection.SCOPE_NOT_ALLOWED)
                    !calendar.takesNewObjects -> done(ChangeRejection.READ_ONLY)
                    else -> planWrite { splitSeries(it, text, result, calendar, now, addresses) }
                }
            }
            EditResult.DeleteObject -> done(ChangeRejection.NOT_FOUND)
        }
    }

    /**
     * The fields to write (M1): what the user changed against [base] (the form as [fieldsForEdit] returned it), everything else as it is
     * [current]ly stored (as the editor reads it, so an override that inherits a field is not given a copy of it).
     */
    private fun merge(base: EventFields, user: EventFields, current: EventFields): EventFields =
        EventFields(
            title = pick(base.title, user.title, current.title),
            time = pick(base.time, user.time, current.time),
            calendarId = pick(base.calendarId, user.calendarId, current.calendarId),
            description = pick(base.description, user.description, current.description),
            location = pick(base.location, user.location, current.location),
            reminders = mergeReminders(base.reminders, user.reminders, current.reminders),
            recurrence = user.recurrence,
            color = pick(base.color, user.color, current.color),
            visibility = pick(base.visibility, user.visibility, current.visibility),
            attendees = mergeAttendees(base.attendees, user.attendees, current.attendees),
        )

    /** TN-01: the user's additions and removals against the opened form, applied to the attendees as they are stored now. */
    private fun mergeAttendees(base: List<Attendee>?, user: List<Attendee>?, current: List<Attendee>?): List<Attendee>? {
        if (user == base) return current
        if (base == null || user == null || current == null) return user
        val (removed, added) = AttendeeLines.delta(base, user)
        val kept = current.filter { it.key !in removed }
        return kept + added.filter { fresh -> kept.none { it.key == fresh.key } }
    }

    private fun <T> pick(base: T, user: T, current: T): T = if (user == base) current else user

    /** The stored reminders without the ones the user removed and with the ones the user added (against the form that was opened). */
    private fun mergeReminders(base: List<ReminderSpec>, user: List<ReminderSpec>, current: List<ReminderSpec>): List<ReminderSpec> {
        val removed = base.toMutableList()
        val added = ArrayList<ReminderSpec>()
        for (spec in user) if (!removed.remove(spec)) added.add(spec)
        val result = current.toMutableList()
        for (gone in removed) result.remove(gone)
        for (spec in added) if (spec !in result) result.add(spec)
        return result
    }

    private fun editInPlace(obj: StoredObject, oldText: String, newText: String, now: Instant, addresses: List<String>): Outcome {
        val written = store.applyLocalEdit(obj.id, newText, DerivedColumns.of(newText, addresses), now, QueuePosition.KEEP)
        if (written != LocalEditResult.WRITTEN) return reject(ChangeRejection.NOT_FOUND)
        val version = store.storedObject(obj.id)!!.localVersion
        val step = UndoStep.Restore(before(obj, oldText), Expect.InPlace(Written(version, newText)), obj.etag)
        return saved(listOf(obj.id), listOf(step))
    }

    /** Series split (6.7, 7.6): the new series first, then the old series with its queue row moved to the end. */
    private fun splitSeries(obj: StoredObject, oldText: String, split: EditResult.Split, calendar: Target, now: Instant, addresses: List<String>): Outcome {
        if (obj.state == ObjectState.CONFLICT) return reject(ChangeRejection.SCOPE_NOT_ALLOWED)
        val fresh = split.newObject
        val newId = store.insertLocalObject(
            calendar.info.id, calendar.hrefFor(fresh.fileName), fresh.uid, fresh.text, DerivedColumns.of(fresh.text, addresses), now,
            suppressScheduling = obj.suppressScheduling,
        )
        val written = store.applyLocalEdit(obj.id, split.oldText, DerivedColumns.of(split.oldText, addresses), now, QueuePosition.END)
        check(written == LocalEditResult.WRITTEN) { "The object vanished inside the transaction" }
        val steps = listOf(
            UndoStep.Restore(before(obj, oldText), Expect.InPlace(Written(store.storedObject(obj.id)!!.localVersion, split.oldText)), obj.etag),
            UndoStep.Discard(newId, Written(store.storedObject(newId)!!.localVersion, fresh.text)),
        )
        return saved(listOf(newId, obj.id), steps)
    }

    /** Calendar change (7.6): create in the new calendar (same UID, new address), then delete in the old one, which goes to the end of the queue. */
    private fun moveObject(obj: StoredObject, oldText: String, newText: String, from: Target, to: Target, now: Instant, addresses: List<String>): Outcome {
        if (obj.state == ObjectState.CONFLICT) return reject(ChangeRejection.SCOPE_NOT_ALLOWED)
        if (!from.info.rights.canDelete) return reject(ChangeRejection.READ_ONLY)
        // Two objects with one UID in a calendar block each other at the server (409), a tombstone included: it is still there until its DELETE ran.
        if (uidInCalendar(obj.uid, to.info.id, except = obj.id)) return reject(ChangeRejection.SCOPE_NOT_ALLOWED)
        val newId = store.insertLocalObject(
            to.info.id, to.hrefFor(newFileName()), obj.uid, newText, DerivedColumns.of(newText, addresses), now,
            suppressScheduling = obj.suppressScheduling,
        )
        val outcome = store.deleteLocally(obj.id, now, QueuePosition.END)
        val steps = listOf(
            UndoStep.Restore(before(obj, oldText), expectAfterDelete(obj.id, outcome), obj.etag),
            UndoStep.Discard(newId, Written(store.storedObject(newId)!!.localVersion, newText)),
        )
        return saved(listOf(newId, obj.id), steps)
    }

    private fun uidInCalendar(uid: String, calendar: CalendarId, except: ObjectId?): Boolean =
        store.database.calendarObjectQueries.objectsByUid(uid).executeAsList().any { it.calendar_id == calendar.value && it.id != except?.value }

    private fun expectAfterDelete(id: ObjectId, outcome: DeleteOutcome): Expect.Deleted =
        Expect.Deleted(if (outcome == DeleteOutcome.TOMBSTONED) store.storedObject(id)?.localVersion else null)

    // ---- answer (TN-03) ----

    private fun planAnswer(ref: OccurrenceRef, answer: InvitationAnswer, now: Instant, zone: ZoneId): Plan {
        val obj = store.storedObject(ref.objectId)
        if (obj == null || obj.deleted || obj.component != ComponentType.VEVENT) return done(ChangeRejection.NOT_FOUND)
        val calendar = store.calendar(obj.calendarId) ?: return done(ChangeRejection.NOT_FOUND)
        if (!calendar.rights.canModify || obj.suppressScheduling) return done(ChangeRejection.READ_ONLY)
        val text = readText(obj.id) ?: return done(ChangeRejection.NOT_FOUND)
        val addresses = userAddresses()
        if (addresses.isEmpty()) return done(ChangeRejection.READ_ONLY)
        val parsed = parse(text, zone) ?: return done(ChangeRejection.NOT_FOUND)
        val occurrence = occurrenceOf(parsed, ref.recurrenceKey, zone, addresses) ?: return done(ChangeRejection.NOT_FOUND)
        if (!occurrence.content.isInvitation) return done(ChangeRejection.READ_ONLY)
        val answered = AttendeeLines.answer(text, answer.status, addresses, now) ?: return done(ChangeRejection.READ_ONLY)
        if (answered == text) return Plan.Done(saved(emptyList(), null))
        return Plan.Write(obj.id, obj.localVersion, text) { current ->
            val written = store.applyLocalEdit(current.id, answered, DerivedColumns.of(answered, addresses), now, QueuePosition.KEEP)
            if (written == LocalEditResult.WRITTEN) saved(listOf(current.id), null) else reject(ChangeRejection.NOT_FOUND)
        }
    }

    /**
     * TN-01: the user as organizer: the first address of `calendar-user-address-set` and the display name as `CN`; null if the account has
     * no address (then nobody can be invited).
     */
    private fun organizerIdentity(): Attendee? {
        val row = store.database.accountQueries.selectAccount().executeAsOneOrNull() ?: return null
        val address = row.user_addresses.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        val key = Attendee.keyOf(address).takeIf { it.isNotEmpty() } ?: return null
        return Attendee(address = key, name = row.display_name?.trim()?.takeIf { it.isNotEmpty() })
    }

    // ---- delete ----

    private fun planDelete(ref: OccurrenceRef, scope: SeriesScope, now: Instant, zone: ZoneId): Plan {
        val obj = store.storedObject(ref.objectId)
        if (obj == null || obj.deleted || obj.component != ComponentType.VEVENT) return done(ChangeRejection.NOT_FOUND)
        val calendar = store.calendar(obj.calendarId) ?: return done(ChangeRejection.NOT_FOUND)
        if (!calendar.rights.canDelete) return done(ChangeRejection.READ_ONLY)
        val text = readText(obj.id) ?: return done(ChangeRejection.NOT_FOUND)
        val addresses = userAddresses()
        val parsed = parse(text, zone) ?: return done(ChangeRejection.NOT_FOUND)
        val occurrence = occurrenceOf(parsed, ref.recurrenceKey, zone, addresses) ?: return done(ChangeRejection.NOT_FOUND)
        if (isInvitation(occurrence, parsed, addresses)) return done(ChangeRejection.READ_ONLY)

        // The series editor checks whether anything is left (an expansion over decades): this runs before the transaction.
        return when (val result = seriesEditor.delete(text, ref.recurrenceKey, scope, now, zone)) {
            is EditResult.Rejected -> done(result.reason)
            EditResult.DeleteObject -> Plan.Write(obj.id, obj.localVersion, text) { deleteObject(it, text, now) }
            is EditResult.Changed ->
                if (!calendar.rights.canModify) done(ChangeRejection.READ_ONLY)
                else Plan.Write(obj.id, obj.localVersion, text) { editInPlace(it, text, result.text, now, addresses) }
            else -> Plan.Done(saved(emptyList(), null))
        }
    }

    private fun deleteObject(obj: StoredObject, text: String, now: Instant): Outcome {
        val old = before(obj, text)
        val outcome = store.deleteLocally(obj.id, now)
        if (outcome == DeleteOutcome.NOT_FOUND) return reject(ChangeRejection.NOT_FOUND)
        return saved(listOf(obj.id), listOf(UndoStep.Restore(old, expectAfterDelete(obj.id, outcome), obj.etag)))
    }

    // ---- undo ----

    private fun undoNow(steps: List<UndoStep>, now: Instant): Outcome {
        val changed = ArrayList<ObjectId>()
        val addresses = userAddresses()
        for (step in steps) {
            when (step) {
                is UndoStep.Restore -> changed += restore(step, now, addresses)
                is UndoStep.Discard -> discard(step, now)?.let { changed += it }
            }
        }
        return saved(changed, null)
    }

    /** Puts the object back as [step] says; refuses (and so rolls back the whole undo) if it is not as the change left it or a right is gone. */
    private fun restore(step: UndoStep.Restore, now: Instant, addresses: List<String>): ObjectId {
        val before = step.before
        val calendar = store.calendar(before.calendarId) ?: throw UndoRefused(ChangeRejection.NOT_FOUND)
        val current = store.storedObject(before.id)
        return when (val expect = step.expect) {
            is Expect.InPlace -> {
                if (current == null || current.deleted || current.localVersion != expect.written.version) throw UndoRefused(ChangeRejection.NOT_FOUND)
                val currentText = readText(current.id) ?: throw UndoRefused(ChangeRejection.NOT_FOUND)
                if (!IcsEquivalence.sameContent(currentText, expect.written.text)) throw UndoRefused(ChangeRejection.NOT_FOUND)
                if (!calendar.rights.canModify) throw UndoRefused(ChangeRejection.READ_ONLY)
                // The change went to the server (or the server has it now): the old text goes out as a newer version of it, never as an older one.
                val uploaded = current.state == ObjectState.CLEAN || current.etag != step.etagAtChange
                val text = if (uploaded) restamp(before.text, currentText, now) else before.text
                if (store.applyLocalEdit(current.id, text, DerivedColumns.of(text, addresses), now, QueuePosition.KEEP) != LocalEditResult.WRITTEN) {
                    throw UndoRefused(ChangeRejection.NOT_FOUND)
                }
                current.id
            }
        is Expect.Deleted -> if (current != null) {
                if (!current.deleted || current.localVersion != expect.tombstoneVersion) throw UndoRefused(ChangeRejection.NOT_FOUND)
                if (!calendar.rights.canModify) throw UndoRefused(ChangeRejection.READ_ONLY)
                if (!store.restoreTombstone(current.id, now)) throw UndoRefused(ChangeRejection.NOT_FOUND)
                current.id
            } else {
                // The server already deleted it (or it never reached the server): create it again at the same address with the same UID.
                if (!calendar.acceptsNewEvents) throw UndoRefused(ChangeRejection.READ_ONLY)
                val taken = store.database.calendarObjectQueries.selectObjectByHref(calendar.id.value, before.href).executeAsOneOrNull() != null
                if (taken || uidInCalendar(before.uid, calendar.id, except = null)) throw UndoRefused(ChangeRejection.NOT_FOUND)
                store.insertLocalObject(
                    before.calendarId, before.href, before.uid, before.text, DerivedColumns.of(before.text, addresses), now,
                    suppressScheduling = before.suppressScheduling,
                )
            }
        }
    }

    /** Deletes an object the undone change created, if it is still as the change left it; null if it is gone already. */
    private fun discard(step: UndoStep.Discard, now: Instant): ObjectId? {
        val current = store.storedObject(step.id) ?: return null
        if (current.deleted) return null
        if (current.localVersion != step.written.version) throw UndoRefused(ChangeRejection.NOT_FOUND)
        val text = readText(current.id) ?: throw UndoRefused(ChangeRejection.NOT_FOUND)
        if (!IcsEquivalence.sameContent(text, step.written.text)) throw UndoRefused(ChangeRejection.NOT_FOUND)
        val calendar = store.calendar(current.calendarId) ?: throw UndoRefused(ChangeRejection.NOT_FOUND)
        if (!calendar.rights.canDelete) throw UndoRefused(ChangeRejection.READ_ONLY)
        store.deleteLocally(current.id, now, QueuePosition.END)
        return current.id
    }

    /**
     * The old text as a newer version (m4): every VEVENT gets SEQUENCE one above the higher one of the old text and of the text it
     * replaces (the change that is taken back, which a server or another client may have seen), DTSTAMP and LAST-MODIFIED of now; all other
     * lines stay as they were. An unreadable text is returned as it is.
     */
    private fun restamp(oldText: String, currentText: String, now: Instant): String {
        val old = try {
            IcsParser.parse(oldText)
        } catch (_: IcsParseException) {
            return oldText
        }
        val current = try {
            IcsParser.parse(currentText)
        } catch (_: IcsParseException) {
            return oldText
        }
        val seen = HashMap<String, Int>()
        for (event in current.events) seen.merge(recurrenceIdOf(event), sequenceOf(event), ::maxOf)
        val stamp = IcsDateTime.Utc(now.truncatedTo(ChronoUnit.SECONDS)).format()
        for (event in old.events) {
            event.setProperty(IcsProperty("SEQUENCE", value = (maxOf(sequenceOf(event), seen[recurrenceIdOf(event)] ?: 0) + 1).toString()))
            event.setProperty(IcsProperty("DTSTAMP", value = stamp))
            event.setProperty(IcsProperty("LAST-MODIFIED", value = stamp))
        }
        return IcsWriter.write(old)
    }

    private fun recurrenceIdOf(event: IcsComponent): String = event.property("RECURRENCE-ID")?.value?.trim().orEmpty()

    private fun sequenceOf(event: IcsComponent): Int = event.property("SEQUENCE")?.value?.trim()?.toIntOrNull() ?: 0

    companion object {
        /** `CalendarId` of the form when no calendar takes new events (the form shows no preselection and cannot save). */
        val NO_CALENDAR = CalendarId(0)

        /** How long an undo token stays valid: the snackbar shows 8 s, the window is 10 s (9.9). */
        val UNDO_TTL: Duration = Duration.ofSeconds(10)

        /** How many undo tokens are kept. */
        const val MAX_UNDO_ENTRIES = 8

        /** How many opened forms are remembered for the merge of [updateEvent]. */
        const val MAX_FORMS = 32

        private const val MAX_PLAN_ATTEMPTS = 3
        private const val MINUTES_PER_DAY = 1440

        /** The time of day for a reminder that is converted to an all-day event (ES-06 offers 9:00 and 18:00; 9:00 is the earlier one). */
        private val DEFAULT_ALL_DAY_TIME: LocalTime = LocalTime.of(9, 0)
    }
}
