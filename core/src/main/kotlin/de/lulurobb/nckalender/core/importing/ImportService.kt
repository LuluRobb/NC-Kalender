package de.lulurobb.nckalender.core.importing

import de.lulurobb.nckalender.core.calendar.DefaultCalendarChooser
import de.lulurobb.nckalender.core.calendar.acceptsNewEvents
import de.lulurobb.nckalender.core.event.DerivedColumns
import de.lulurobb.nckalender.core.reminder.ReminderRefresher
import de.lulurobb.nckalender.core.store.LocalEditResult
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectContentUnavailableException
import de.lulurobb.nckalender.core.store.QueuePosition
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.ical.importing.IcsImportSplitter
import de.lulurobb.nckalender.ical.importing.ImportCandidate
import de.lulurobb.nckalender.ical.importing.ImportSplit
import de.lulurobb.nckalender.ical.importing.ReplaceResult
import de.lulurobb.nckalender.ical.text.IcsEquivalence
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.importing.ImportItem
import de.lulurobb.nckalender.model.importing.ImportPreview
import de.lulurobb.nckalender.model.importing.ImportProblem
import de.lulurobb.nckalender.model.importing.ImportResult
import de.lulurobb.nckalender.model.importing.ImportTarget
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.UUID

/**
 * Imports .ics files into the local database (IM-01 to IM-05, docs/architektur.md 6.11, 10.1). It works offline: the result is
 * queued like every other local change (SY-04) and a sync is requested ([SyncTrigger.LOCAL_CHANGE], SY-05).
 *
 * **Flow.** [preview] parses the file once ([IcsImportSplitter]) and keeps the result in a session (`sessionId`, in memory, the
 * last [maxSessions] sessions); [retarget] computes the targets again when the user picks another calendar chip; [commit] writes
 * all events in one transaction in file order (7.6) and ends the session; [cancel] drops it.
 *
 * **Target rule (6.11 step 5, IM-04, 14.1 Nr. 8).** For every event of the file the copies with the same UID are looked up
 * (tombstones do not count). A copy in the chosen calendar is updated ([ImportTarget.Update]); otherwise the first copy in a calendar
 * that allows changing, in the order of the calendars; otherwise the event is created in the chosen calendar
 * ([ImportTarget.New]). A copy only in read-only calendars therefore gives a new event in the chosen calendar.
 *
 * **Update.** The stored object is changed by `IcsImportSplitter.replaceInto`: the VEVENTs of the file replace the old ones, local alarms stay if
 * the file has none, an older version (lower SEQUENCE, or the same SEQUENCE and an older DTSTAMP) is not applied and counts
 * neither as created nor as updated; with the same version the user's own PARTSTAT stays. Equal content writes nothing and
 * queues nothing (it counts as updated). The queue row keeps its place.
 *
 * **New events.** The text of the candidate is stored as it is: no default reminder is added (8.7, ER-02), and an event without alarms stays
 * without. The address is `<calendar href><uuid>.ics`. If the file says the user is invited by someone else, the object gets
 * `suppress_scheduling` (the upload then sends `x-nc-scheduling: false`, 10.1 step 5) and is read-only afterwards (14.1 Nr. 7).
 * The calendar for new events must allow creating; otherwise nothing is imported (the screen offers only such calendars, IM-02).
 *
 * The calendar chosen last for an import is not remembered as the last used calendar (TE-15 is about events the user creates).
 *
 * @param requestSync asks for a sync run (`SyncCoordinator.request`)
 * @param newFileName the file name of a new object (`<uuid>.ics`); tests pass a counter
 * @param maxSessions how many open previews are kept; the oldest goes first
 */
class ImportService(
    private val store: LocalStore,
    private val splitter: IcsImportSplitter,
    private val chooser: DefaultCalendarChooser,
    private val reminders: ReminderRefresher,
    private val requestSync: (SyncTrigger) -> Unit,
    private val time: TimeSource,
    private val newFileName: () -> String = { UUID.randomUUID().toString() + ".ics" },
    private val maxSessions: Int = MAX_SESSIONS,
) {
    private class Session(val fileName: String?, val split: ImportSplit)

    private val lock = Mutex()
    private val sessions = LinkedHashMap<Long, Session>()
    private var nextSession = 1L

    /**
     * Reads [text] (IM-01, IM-02) and returns what the import screen shows, with the targets for [calendarId] (null = the calendar of TE-15).
     * A file that cannot be imported gives a preview without items and with the [ImportPreview.problem].
     */
    suspend fun preview(text: String, fileName: String?, calendarId: CalendarId?): ImportPreview {
        val zone = time.zone()
        val split = withContext(store.ioDispatcher) { splitter.split(text, zone, userAddresses()) }
        return open(fileName, split, calendarId)
    }

    /** The same for the bytes of a file; the encoding is read from the bytes (UTF-8, fallback windows-1252, 6.2). */
    suspend fun preview(bytes: ByteArray, fileName: String?, calendarId: CalendarId?): ImportPreview {
        val zone = time.zone()
        val split = withContext(store.ioDispatcher) { splitter.split(bytes, zone, userAddresses()) }
        return open(fileName, split, calendarId)
    }

    /**
     * The preview of an open session for another calendar (IM-02, IM-04): the targets are computed again. An unknown or lost
     * session gives a preview without items and with [ImportProblem.UNREADABLE] (the session lives in memory only).
     */
    suspend fun retarget(sessionId: Long, calendarId: CalendarId): ImportPreview {
        val session = lock.withLock { sessions[sessionId] }
            ?: return ImportPreview(sessionId, null, emptyList(), 0, ImportProblem.UNREADABLE)
        return withContext(store.ioDispatcher) { buildPreview(sessionId, session, calendarId) }
    }

    /**
     * Writes the file into [calendarId] (IM-02, IM-04, 10.1 step 5) and ends the session. All events are written in one transaction, in
     * the order of the file. An unknown session imports nothing (`ImportResult(0, 0)`); a calendar that does not take new events
     * imports nothing either and leaves the session open, so the user can pick another calendar.
     */
    suspend fun commit(sessionId: Long, calendarId: CalendarId): ImportResult {
        val session = lock.withLock { sessions[sessionId] } ?: return ImportResult(0, 0)
        val now = time.now()
        val changed = ArrayList<ObjectId>()
        val result = withContext(store.ioDispatcher) { store.transaction { write(session, calendarId, now, changed) } }
            // The calendar cannot take the events: the session stays, the user may pick another one.
            ?: return ImportResult(0, 0)
        lock.withLock { sessions.remove(sessionId) }
        if (changed.isNotEmpty()) {
            reminders.objectsChanged(changed)
            requestSync(SyncTrigger.LOCAL_CHANGE)
        }
        return result
    }

    /** Drops the session (the user left the import screen). */
    suspend fun cancel(sessionId: Long) {
        lock.withLock { sessions.remove(sessionId) }
    }

    // ---- internals ----

    private suspend fun open(fileName: String?, split: ImportSplit, calendarId: CalendarId?): ImportPreview {
        val chosen = calendarId ?: chooser.choose()
        val session = Session(fileName, split)
        val id = lock.withLock {
            val created = nextSession++
            sessions[created] = session
            while (sessions.size > maxSessions) sessions.remove(sessions.keys.first())
            created
        }
        return withContext(store.ioDispatcher) { buildPreview(id, session, chosen) }
    }

    private fun buildPreview(sessionId: Long, session: Session, chosen: CalendarId?): ImportPreview {
        val calendars = store.calendars()
        val items = session.split.candidates.mapIndexed { index, candidate ->
            ImportItem(index, candidate.title, candidate.time, candidate.location, targetFor(candidate.uid, chosen, calendars))
        }
        return ImportPreview(sessionId, session.fileName, items, session.split.skippedTasks, session.split.problem)
    }

    /** The target rule of 6.11 step 5. */
    private fun targetFor(uid: String, chosen: CalendarId?, calendars: List<CalendarInfo>): ImportTarget {
        val rights = calendars.associateBy { it.id.value }
        val copies = store.database.calendarObjectQueries.objectsByUid(uid).executeAsList()
            .filter { !it.deleted }
            .filter { rights[it.calendar_id]?.rights?.canModify == true }
            .sortedBy { it.id }
        val inChosen = copies.firstOrNull { chosen != null && it.calendar_id == chosen.value }
        if (inChosen != null) return ImportTarget.Update(ObjectId(inChosen.id), CalendarId(inChosen.calendar_id))
        // The calendars come in display order: the first copy in that order wins.
        val order = calendars.withIndex().associate { it.value.id.value to it.index }
        val first = copies.minWithOrNull(compareBy({ order[it.calendar_id] ?: Int.MAX_VALUE }, { it.id }))
        return if (first != null) ImportTarget.Update(ObjectId(first.id), CalendarId(first.calendar_id)) else ImportTarget.New
    }

    private fun write(session: Session, calendarId: CalendarId, now: Instant, changed: MutableList<ObjectId>): ImportResult? {
        val calendar = store.calendar(calendarId)
        val row = store.database.calendarQueries.selectCalendarById(calendarId.value).executeAsOneOrNull()
        if (calendar == null || row == null || !calendar.acceptsNewEvents) return null
        val addresses = userAddresses()
        val calendars = store.calendars()
        var created = 0
        var updated = 0
        for (candidate in session.split.candidates) {
            when (val target = targetFor(candidate.uid, calendarId, calendars)) {
                ImportTarget.New -> {
                    val prefix = if (row.href.endsWith("/")) row.href else row.href + "/"
                    val id = store.insertLocalObject(
                        calendarId, prefix + newFileName(), candidate.uid, candidate.text, DerivedColumns.of(candidate.text, addresses), now,
                        suppressScheduling = candidate.isInvitation,
                    )
                    changed += id
                    created++
                }
                is ImportTarget.Update -> when (update(target.objectId, candidate, addresses, now)) {
                    UpdateOutcome.WRITTEN -> {
                        changed += target.objectId
                        updated++
                    }
                    UpdateOutcome.EQUAL -> updated++
                    UpdateOutcome.SKIPPED -> Unit
                }
            }
        }
        return ImportResult(created, updated)
    }

    private enum class UpdateOutcome { WRITTEN, EQUAL, SKIPPED }

    private fun update(id: ObjectId, candidate: ImportCandidate, addresses: List<String>, now: Instant): UpdateOutcome {
        val stored: String? = try {
            store.objectContent(id)
        } catch (_: ObjectContentUnavailableException) {
            null
        }
        if (stored == null) return UpdateOutcome.SKIPPED
        val newText = when (val replaced = splitter.replaceInto(stored, candidate, addresses)) {
            is ReplaceResult.Updated -> replaced.text
            ReplaceResult.StoredIsNewer, ReplaceResult.Unreadable -> return UpdateOutcome.SKIPPED
        }
        if (IcsEquivalence.sameContent(stored, newText)) return UpdateOutcome.EQUAL
        return if (store.applyLocalEdit(id, newText, DerivedColumns.of(newText, addresses), now, QueuePosition.KEEP) == LocalEditResult.WRITTEN) UpdateOutcome.WRITTEN else UpdateOutcome.SKIPPED
    }

    private fun userAddresses(): List<String> =
        store.database.accountQueries.selectAccount().executeAsOneOrNull()?.user_addresses.orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        /** How many open previews are kept. */
        const val MAX_SESSIONS = 4
    }
}
