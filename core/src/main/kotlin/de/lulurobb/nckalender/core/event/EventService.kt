package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.calendar.DefaultCalendarChooser
import de.lulurobb.nckalender.core.calendar.acceptsNewEvents
import de.lulurobb.nckalender.core.intent.InsertEventRequest
import de.lulurobb.nckalender.core.reminder.ReminderRefresher
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.store.LocalEditResult
import de.lulurobb.nckalender.core.store.DeleteOutcome
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectContentUnavailableException
import de.lulurobb.nckalender.core.store.QueuePosition
import de.lulurobb.nckalender.core.store.StoredObject
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.ical.alarm.AlarmCodec
import de.lulurobb.nckalender.ical.event.EditResult
import de.lulurobb.nckalender.ical.event.EventContent
import de.lulurobb.nckalender.ical.event.EventEditor
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.event.NewEventBuilder
import de.lulurobb.nckalender.ical.event.ParsedEvent
import de.lulurobb.nckalender.ical.event.SeriesEditor
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsParseException
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/**
 * Creates, changes, moves and deletes events and takes the change back (TE-01 to TE-03, TE-07, TE-11, TE-12 to TE-16,
 * WH-05 to WH-07, ER-01, ER-02, ER-11, GE-02, GE-03, GE-08, GE-15, docs/architektur.md 6.6 to 6.10, 7.6, 8.7, 9.9). It works on
 * the local database only (SY-03): every change is one transaction that writes the raw text (the occurrences follow
 * through the store's write listener) and the queue row (7.6); afterwards the reminder planning is told
 * ([ReminderRefresher]) and a sync is requested ([SyncTrigger.LOCAL_CHANGE], SY-05). The text of the change comes from
 * `:ical` (`EventEditor`, `SeriesEditor`, `NewEventBuilder`); this class decides about rights, calendars, queue order and
 * undo. The shape follows `AppPlatform` (9.1), so the later adapter maps one to one.
 *
 * **Rights (TE-14, 14.1 Nr. 7).** A calendar that does not allow it, and every invitation (an event of another organizer
 * that lists the user), is refused with [ChangeRejection.READ_ONLY]; nothing is written. A change needs `canModify`, a
 * delete `canDelete` (a partial delete of a series is a change and needs `canModify` too), a new event or a new object
 * `canCreate`.
 *
 * **Changing ([updateEvent], [moveEvent]).** The editor writes the smallest change (TE-13); equal content gives no change,
 * no queue row and no undo token. The zone of an existing event comes from the stored event, never from the form (TE-12).
 * A different [EventFields.calendarId] moves the object: the object is created in the new calendar (same UID, new address
 * `<uuid>.ics`) and then deleted in the old one, in this order in the queue (7.6). A move needs `canDelete` in the old
 * and `canCreate` in the new calendar and is refused for "only this occurrence" of a series
 * ([ChangeRejection.SCOPE_NOT_ALLOWED]; the form locks the calendar there, 6.7). "This and all following" that splits a
 * series writes the new series into the chosen calendar and leaves the old one where it is: new series first, then
 * the old one with its queue row moved to the end (6.7 step 5, 7.6).
 *
 * **Default reminders (ER-02, 8.7).** Only [newEventFields] and [fieldsForInsert] put the default reminder (ES-05, ES-06) into the
 * form; [createEvent] writes exactly the reminders it gets, so the user can remove it. Changing, moving, importing and
 * undo never add one.
 *
 * **Undo (GE-03, 9.9, 14.1 Nr. 6).** [updateEvent], [moveEvent] and [deleteEvent] return [ChangeResult.Saved] with an
 * [UndoToken] if something was written. The service keeps the old raw texts in memory; [undo] is a new local change that
 * restores them, also after the upload:
 *
 * | change | undo |
 * |---|---|
 * | change, move by gesture, partial delete (EXDATE, UNTIL) | the old text is written as a new change (queue row keeps its place) |
 * | split | old series back to its old text, then the new series is deleted (never sent: removed at once) |
 * | calendar change | the old object comes back in the old calendar (a tombstone is lifted, an object the server already deleted is created again with the same UID and address), then the copy in the new calendar is deleted |
 * | delete of an object, tombstone not sent yet | the tombstone is lifted and the old text is written as a new change; the queue row becomes a PUT |
 * | delete of an object, already deleted on the server (or never sent) | created again with the same UID and the same address (`If-None-Match: *`) |
 *
 * A token is used up by its first use, valid for [undoTtl] (the snackbar shows 8 s) and lost when the process ends. An undo of
 * a change that was overtaken meanwhile (the server version arrived) restores the old text anyway: the user asked
 * for it while the snackbar was visible. A pending DELETE that is already on its way when the tombstone is lifted ends in
 * the normal conflict dialog, nothing is lost silently.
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
        val now = time.now()
        val eventTime = if (allDay) {
            val first = (start ?: LocalDateTime.ofInstant(now, zone)).toLocalDate()
            val last = end?.toLocalDate()?.takeIf { it.isAfter(first) } ?: first
            EventTime.AllDay(first, last)
        } else {
            val begin = (start ?: NewEventDefaults.nextFullHour(now, zone)).atZone(zone).toInstant()
            val finish = end?.atZone(zone)?.toInstant()?.takeIf { it.isAfter(begin) } ?: begin.plus(settings.defaultDuration())
            EventTime.Timed(begin, finish, zone.id)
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

    /**
     * The form for "add to calendar" from another app (IM-03, 10.1): [newEventFields] with the title, description, location,
     * times and recurrence of the [request]. It carries the default reminder (8.7), which the user can remove.
     */
    suspend fun fieldsForInsert(request: InsertEventRequest): EventFields =
        newEventFields(request.start, request.end, request.allDay).copy(
            title = request.title.orEmpty(),
            description = request.description,
            location = request.location,
            recurrence = request.recurrence,
        )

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
     * shows the one of the series, like the detail does. Null if the occurrence does not exist, is cancelled, or cannot be
     * changed (read-only calendar, invitation). [scope] does not change the values.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun fieldsForEdit(ref: OccurrenceRef, scope: SeriesScope): EventFields? =
        withContext(store.ioDispatcher) {
            val zone = time.zone()
            val obj = store.storedObject(ref.objectId)
            val calendar = obj?.let { store.calendar(it.calendarId) }
            val text = obj?.let { readText(it.id) }
            val parsed = text?.let { parse(it, zone) }
            val spec = parsed?.let { reader.occurrence(it, ref.recurrenceKey, zone) }
            if (obj == null || calendar == null || obj.deleted || obj.component != ComponentType.VEVENT || !calendar.rights.canModify || parsed == null || spec == null) {
                null
            } else {
                var content = reader.content(parsed, spec.source, spec.time, zone, userAddresses())
                if (spec.source !== parsed.master) content = inheritMissing(content, spec.source, parsed.master)
                if (content.isCancelled || content.isInvitation) null else fieldsOf(content, calendar.id)
            }
        }

    /**
     * The scopes the series question offers for [ref] (WH-05, WH-06, 14.1 Nr. 13): a single event has only
     * [SeriesScope.ALL]; for a series all three, except that a day shift of a rule the form cannot show offers neither ALL nor
     * THIS_AND_FOLLOWING ([dayShift]; [recurrenceUnchanged] false if the user sets the recurrence anew in the same change).
     * Empty if the occurrence does not exist, the calendar neither allows changing nor deleting, or it is an invitation.
     */
    suspend fun allowedScopes(ref: OccurrenceRef, dayShift: Boolean, recurrenceUnchanged: Boolean = true): Set<SeriesScope> =
        withContext(store.ioDispatcher) {
            val zone = time.zone()
            val obj = store.storedObject(ref.objectId)
            val calendar = obj?.let { store.calendar(it.calendarId) }
            val text = obj?.let { readText(it.id) }
            if (obj == null || calendar == null || text == null || obj.deleted || obj.component != ComponentType.VEVENT ||
                !(calendar.rights.canModify || calendar.rights.canDelete)
            ) {
                emptySet()
            } else {
                val parsed = parse(text, zone)
                val content = parsed?.let { reader.readOccurrence(it, ref.recurrenceKey, zone, userAddresses()) }
                if (content == null || content.isInvitation) emptySet() else seriesEditor.allowedScopes(text, ref.recurrenceKey, dayShift, zone, recurrenceUnchanged)
            }
        }

    // ---- writing ----

    /**
     * Creates a new event (TE-01 to TE-03, TE-07, TE-12, TE-15, TE-16, WH-01 to WH-04, ER-01): the object is written with the
     * device zone and a VTIMEZONE (6.10), queued as a PUT at the end (SY-04), and the calendar becomes the last used one
     * (TE-15). The reminders are exactly [EventFields.reminders]; one that does not fit the kind of the event (a time before start
     * on an all-day event and the other way round) is left out. No undo token ("Termin angelegt" has no undo, 9.9).
     * Refused: an unknown calendar ([ChangeRejection.NOT_FOUND]), one that does not take new events (`READ_ONLY`), an
     * end before the start (`END_BEFORE_START`), a recurrence that cannot be written (`SCOPE_NOT_ALLOWED`).
     */
    suspend fun createEvent(fields: EventFields): ChangeResult = write { now, zone -> create(fields, now, zone) }

    /**
     * Saves the form for [ref] (TE-01, TE-02, TE-07, TE-13, TE-14, WH-05 to WH-07, ER-01): see the class description for the
     * calendar change and the scopes. Returns `Saved(null)` without writing if nothing changed.
     */
    suspend fun updateEvent(ref: OccurrenceRef, scope: SeriesScope, fields: EventFields): ChangeResult =
        write { now, zone -> store.transaction { change(ref, scope, fields, null, now, zone) } }

    /**
     * A move or a change of the duration by gesture (GE-03, WH-05): like [updateEvent] with the values of the event as they are
     * and only [newTime] replaced. The zone in a timed [newTime] is not used, the event keeps its own (TE-12). No default reminder.
     */
    suspend fun moveEvent(ref: OccurrenceRef, scope: SeriesScope, newTime: EventTime): ChangeResult =
        write { now, zone -> store.transaction { change(ref, scope, null, newTime, now, zone) } }

    /**
     * Deletes [ref] with [scope] (TE-09, TE-11, WH-05, WH-06): a single event, "all" and the first occurrence with "this and
     * all following" delete the object (a tombstone and a DELETE in the queue, or removed at once if it never reached the
     * server, 7.6); otherwise the series is changed in place (EXDATE, UNTIL). Needs `canDelete` (and `canModify` for the partial
     * delete); an invitation is refused.
     */
    suspend fun deleteEvent(ref: OccurrenceRef, scope: SeriesScope): ChangeResult =
        write { now, zone -> store.transaction { delete(ref, scope, now, zone) } }

    /**
     * Takes back the change of [token] (GE-03, 9.9, 14.1 Nr. 6): see the class description. `Saved(null)` if it worked;
     * `Rejected(NOT_FOUND)` if the token is unknown, used or expired, or the old state cannot be restored (the calendar is gone, the
     * address is taken again); then nothing was changed.
     */
    suspend fun undo(token: UndoToken): ChangeResult =
        try {
            write { now, _ -> store.transaction { undoNow(token, now) } }
        } catch (_: UndoImpossible) {
            ChangeResult.Rejected(ChangeRejection.NOT_FOUND)
        }

    // ---- plumbing ----

    /** The result of one write: what to answer and which objects to tell the reminder planning about. */
    private class Outcome(val result: ChangeResult, val changed: List<ObjectId> = emptyList())

    private fun reject(reason: ChangeRejection): Outcome = Outcome(ChangeResult.Rejected(reason))

    private fun saved(token: UndoToken?, changed: List<ObjectId>): Outcome = Outcome(ChangeResult.Saved(token), changed)

    /** Thrown inside the undo transaction to roll it back when a step cannot be done; [undo] answers with a rejection. */
    private class UndoImpossible : RuntimeException(null, null, false, false)

    private suspend fun write(block: (Instant, ZoneId) -> Outcome): ChangeResult {
        val outcome = lock.withLock { withContext(store.ioDispatcher) { block(time.now(), time.zone()) } }
        if (outcome.changed.isNotEmpty()) {
            reminders.objectsChanged(outcome.changed)
            requestSync(SyncTrigger.LOCAL_CHANGE)
        }
        return outcome.result
    }

    private class Target(val info: CalendarInfo, val href: String) {
        fun hrefFor(fileName: String): String = (if (href.endsWith("/")) href else "$href/") + fileName
    }

    private fun target(id: CalendarId): Target? {
        val info = store.calendar(id) ?: return null
        val row = store.database.calendarQueries.selectCalendarById(id.value).executeAsOneOrNull() ?: return null
        return Target(info, row.href)
    }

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
        )

    /** An override without SUMMARY, DESCRIPTION or LOCATION shows the series' value, as the detail and the list do. */
    private fun inheritMissing(content: EventContent, override: IcsComponent, master: IcsComponent): EventContent =
        content.copy(
            title = if (override.property("SUMMARY") == null) master.property("SUMMARY")?.text().orEmpty() else content.title,
            description = if (override.property("DESCRIPTION") == null) master.property("DESCRIPTION")?.text()?.takeIf { it.isNotEmpty() } else content.description,
            location = if (override.property("LOCATION") == null) master.property("LOCATION")?.text()?.takeIf { it.isNotEmpty() } else content.location,
        )

    // ---- create ----

    private fun create(fields: EventFields, now: Instant, zone: ZoneId): Outcome {
        val calendar = target(fields.calendarId) ?: return reject(ChangeRejection.NOT_FOUND)
        if (!calendar.info.acceptsNewEvents) return reject(ChangeRejection.READ_ONLY)
        val allDay = fields.time is EventTime.AllDay
        val usable = fields.copy(reminders = fields.reminders.filter { fits(it, allDay) })
        when (builder.check(usable, zone)) {
            null -> Unit
            NewEventBuilder.Problem.END_BEFORE_START -> return reject(ChangeRejection.END_BEFORE_START)
            NewEventBuilder.Problem.RECURRENCE_NOT_WRITABLE, NewEventBuilder.Problem.REMINDER_DOES_NOT_FIT_EVENT -> return reject(ChangeRejection.SCOPE_NOT_ALLOWED)
        }
        val event = builder.build(usable, now, zone)
        val id = store.transaction {
            val created = store.insertLocalObject(calendar.info.id, calendar.hrefFor(event.fileName), event.uid, event.text, DerivedColumns.of(event.text, userAddresses()), now)
            store.database.accountQueries.updateLastUsedCalendar(calendar.href)
            created
        }
        return saved(null, listOf(id))
    }

    private fun fits(reminder: ReminderSpec, allDay: Boolean): Boolean =
        when (reminder) {
            is ReminderSpec.BeforeStart -> !allDay
            is ReminderSpec.AllDayAt -> allDay
            else -> true
        }

    // ---- change ----

    /** [fields] is the form; null with [newTime] is a move by gesture. Runs in a transaction; writes only after all checks. */
    private fun change(ref: OccurrenceRef, scope: SeriesScope, fields: EventFields?, newTime: EventTime?, now: Instant, zone: ZoneId): Outcome {
        val obj = store.storedObject(ref.objectId)
        if (obj == null || obj.deleted || obj.component != ComponentType.VEVENT) return reject(ChangeRejection.NOT_FOUND)
        val source = target(obj.calendarId) ?: return reject(ChangeRejection.NOT_FOUND)
        if (!source.info.rights.canModify) return reject(ChangeRejection.READ_ONLY)
        val text = readText(obj.id) ?: return reject(ChangeRejection.NOT_FOUND)
        val addresses = userAddresses()
        val parsed = parse(text, zone) ?: return reject(ChangeRejection.NOT_FOUND)
        val effective = fields ?: run {
            val content = reader.readOccurrence(parsed, ref.recurrenceKey, zone, addresses) ?: return reject(ChangeRejection.NOT_FOUND)
            fieldsOf(content, obj.calendarId).copy(time = newTime ?: content.time)
        }

        val moving = effective.calendarId != obj.calendarId
        val destination: Target? = if (moving) target(effective.calendarId) ?: return reject(ChangeRejection.NOT_FOUND) else null
        if (destination != null && !destination.info.acceptsNewEvents) return reject(ChangeRejection.READ_ONLY)
        val recurring = RecurrenceCodec.isRecurring(parsed.master) && !parsed.isStandaloneOverride
        if (moving && recurring && scope == SeriesScope.THIS) return reject(ChangeRejection.SCOPE_NOT_ALLOWED)

        return when (val result = editor.apply(text, ref.recurrenceKey, effective, scope, now, zone, addresses)) {
            is EditResult.Rejected -> reject(result.reason)
            EditResult.Unchanged ->
                if (destination == null) saved(null, emptyList()) else moveObject(obj, text, text, source, destination, now, addresses)
            is EditResult.Changed ->
                if (destination == null) editInPlace(obj, text, result.text, now, addresses) else moveObject(obj, text, result.text, source, destination, now, addresses)
            is EditResult.Split -> splitSeries(obj, text, result, destination ?: source, now, addresses)
            EditResult.DeleteObject -> reject(ChangeRejection.NOT_FOUND)
        }
    }

    private fun editInPlace(obj: StoredObject, oldText: String, newText: String, now: Instant, addresses: List<String>): Outcome {
        val written = store.applyLocalEdit(obj.id, newText, DerivedColumns.of(newText, addresses), now, QueuePosition.KEEP)
        if (written != LocalEditResult.WRITTEN) return reject(ChangeRejection.NOT_FOUND)
        val token = undoSteps.add(listOf(UndoStep.Restore(before(obj, oldText))), now)
        return saved(token, listOf(obj.id))
    }

    /** Series split (6.7, 7.6): the new series first, then the old series with its queue row moved to the end. */
    private fun splitSeries(obj: StoredObject, oldText: String, split: EditResult.Split, calendar: Target, now: Instant, addresses: List<String>): Outcome {
        if (!calendar.info.acceptsNewEvents) return reject(ChangeRejection.READ_ONLY)
        val fresh = split.newObject
        val newId = store.insertLocalObject(
            calendar.info.id, calendar.hrefFor(fresh.fileName), fresh.uid, fresh.text, DerivedColumns.of(fresh.text, addresses), now,
            suppressScheduling = obj.suppressScheduling,
        )
        val written = store.applyLocalEdit(obj.id, split.oldText, DerivedColumns.of(split.oldText, addresses), now, QueuePosition.END)
        check(written == LocalEditResult.WRITTEN) { "The object vanished inside the transaction" }
        val token = undoSteps.add(listOf(UndoStep.Restore(before(obj, oldText)), UndoStep.Discard(newId)), now)
        return saved(token, listOf(newId, obj.id))
    }

    /** Calendar change (7.6): create in the new calendar (same UID, new address), then delete in the old one, which goes to the end of the queue. */
    private fun moveObject(obj: StoredObject, oldText: String, newText: String, from: Target, to: Target, now: Instant, addresses: List<String>): Outcome {
        if (!from.info.rights.canDelete) return reject(ChangeRejection.READ_ONLY)
        val newId = store.insertLocalObject(
            to.info.id, to.hrefFor(newFileName()), obj.uid, newText, DerivedColumns.of(newText, addresses), now,
            suppressScheduling = obj.suppressScheduling,
        )
        store.deleteLocally(obj.id, now, QueuePosition.END)
        val token = undoSteps.add(listOf(UndoStep.Restore(before(obj, oldText)), UndoStep.Discard(newId)), now)
        return saved(token, listOf(newId, obj.id))
    }

    // ---- delete ----

    private fun delete(ref: OccurrenceRef, scope: SeriesScope, now: Instant, zone: ZoneId): Outcome {
        val obj = store.storedObject(ref.objectId)
        if (obj == null || obj.deleted || obj.component != ComponentType.VEVENT) return reject(ChangeRejection.NOT_FOUND)
        val calendar = store.calendar(obj.calendarId) ?: return reject(ChangeRejection.NOT_FOUND)
        if (!calendar.rights.canDelete) return reject(ChangeRejection.READ_ONLY)
        val text = readText(obj.id) ?: return reject(ChangeRejection.NOT_FOUND)
        val addresses = userAddresses()
        val parsed = parse(text, zone) ?: return reject(ChangeRejection.NOT_FOUND)
        val content = reader.readOccurrence(parsed, ref.recurrenceKey, zone, addresses) ?: return reject(ChangeRejection.NOT_FOUND)
        if (content.isInvitation) return reject(ChangeRejection.READ_ONLY)

        return when (val result = seriesEditor.delete(text, ref.recurrenceKey, scope, now, zone)) {
            is EditResult.Rejected -> reject(result.reason)
            EditResult.DeleteObject -> {
                val old = before(obj, text)
                when (store.deleteLocally(obj.id, now)) {
                    DeleteOutcome.NOT_FOUND -> reject(ChangeRejection.NOT_FOUND)
                    else -> saved(undoSteps.add(listOf(UndoStep.Restore(old)), now), listOf(obj.id))
                }
            }
            is EditResult.Changed -> {
                if (!calendar.rights.canModify) reject(ChangeRejection.READ_ONLY) else editInPlace(obj, text, result.text, now, addresses)
            }
            else -> saved(null, emptyList())
        }
    }

    // ---- undo ----

    private fun undoNow(token: UndoToken, now: Instant): Outcome {
        val steps = undoSteps.take(token, now) ?: return reject(ChangeRejection.NOT_FOUND)
        val changed = ArrayList<ObjectId>()
        val addresses = userAddresses()
        for (step in steps) {
            when (step) {
                // An exception leaves the transaction: everything written so far is rolled back.
                is UndoStep.Restore -> changed += restore(step.before, now, addresses) ?: throw UndoImpossible()
                is UndoStep.Discard -> if (store.storedObject(step.id) != null) {
                    store.deleteLocally(step.id, now, QueuePosition.END)
                    changed += step.id
                }
            }
        }
        return saved(null, changed)
    }

    /** Puts [before] back; returns the id of the object that now holds it, null if that cannot be done. */
    private fun restore(before: ObjectBefore, now: Instant, addresses: List<String>): ObjectId? {
        val derived = DerivedColumns.of(before.text, addresses)
        val current = store.storedObject(before.id)
        if (current == null) {
            // The server already deleted it (or it never reached the server): create it again at the same address.
            val calendar = store.calendar(before.calendarId) ?: return null
            if (store.database.calendarObjectQueries.selectObjectByHref(calendar.id.value, before.href).executeAsOneOrNull() != null) return null
            return store.insertLocalObject(before.calendarId, before.href, before.uid, before.text, derived, now, suppressScheduling = before.suppressScheduling)
        }
        if (current.deleted) store.database.calendarObjectQueries.setObjectDeletedFlag(false, before.id.value)
        return if (store.applyLocalEdit(before.id, before.text, derived, now, QueuePosition.KEEP) == LocalEditResult.WRITTEN) before.id else null
    }

    companion object {
        /** `CalendarId` of the form when no calendar takes new events (the form shows no preselection and cannot save). */
        val NO_CALENDAR = CalendarId(0)

        /** How long an undo token stays valid; the snackbar shows 8 s (9.9). */
        val UNDO_TTL: Duration = Duration.ofMinutes(2)

        /** How many undo tokens are kept. */
        const val MAX_UNDO_ENTRIES = 16
    }
}
