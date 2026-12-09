package de.lulurobb.nckalender.core.importing

import de.lulurobb.nckalender.core.calendar.DefaultCalendarChooser
import de.lulurobb.nckalender.core.calendar.acceptsNewEvents
import de.lulurobb.nckalender.core.event.DerivedColumns
import de.lulurobb.nckalender.core.event.InvitationGuard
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
import de.lulurobb.nckalender.ical.text.IcsParseException
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.EventTime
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
 * queued like every other local change (SY-04) and a sync is requested ([SyncTrigger.LOCAL_CHANGE], SY-05; best effort, an
 * exception from it or from the reminder hook never turns a finished import into a failure).
 *
 * **Flow.** [preview] parses the file once ([IcsImportSplitter]) and keeps the texts of the events in a session (`sessionId`, in memory,
 * the last [maxSessions] sessions, no parsed tree); [retarget] computes the targets again when the user picks another calendar chip;
 * [commit] writes all events in one transaction in file order (7.6) and returns its result again for a second call with the same session
 * (a double tap imports once); [cancel] drops the session. A file that cannot be imported gives a preview with the problem and no session
 * (`sessionId` 0).
 *
 * **Target rule (6.11 step 5, IM-04, 14.1 Nr. 8).** For every event of the file the copies with the same UID are looked up. A copy in the
 * chosen calendar is updated ([ImportTarget.Update]), a tombstone in the chosen calendar included (it is lifted: the event comes back as one
 * change of the old object, never as a second object with the same UID, which would block both on the server); otherwise the first
 * copy in a calendar that allows changing, in the order of the calendars (tombstones there do not count); otherwise the event is created in the chosen
 * calendar ([ImportTarget.New]). A copy only in read-only calendars therefore gives a new event in the chosen calendar. A copy in the chosen
 * calendar that cannot be changed is shown as update and skipped at commit (never a second object).
 *
 * **Update.** The stored object is changed by `IcsImportSplitter.replaceInto`: the VEVENTs of the file replace the old ones, local alarms stay if
 * the file has none, an older version (lower SEQUENCE, or the same SEQUENCE and an older DTSTAMP) is not applied and counts
 * in `olderSkipped` (preview and result) and neither as created nor as updated; with the same version the user's own PARTSTAT stays. Equal content
 * writes nothing and queues nothing (it counts as updated; a tombstone is lifted all the same). The queue row keeps its place. An update of an event
 * that is an invitation from someone else sets `suppress_scheduling` like a new one.
 *
 * **New events.** The text of the candidate is stored as it is: no default reminder is added (8.7, ER-02), and an event without alarms stays
 * without. The address is `<calendar href><uuid>.ics`. If the file says the user is invited by someone else, the object gets
 * `suppress_scheduling` (the upload then sends `x-nc-scheduling: false`, 10.1 step 5) and is read-only afterwards (14.1 Nr. 7). As long as the account
 * has no addresses, an event with an ORGANIZER and an ATTENDEE counts as an invitation ([InvitationGuard]). The calendar for new events must allow
 * creating; it is only needed if the file has a new event, otherwise only updates are written.
 *
 * The calendar chosen last for an import is not remembered as the last used calendar (TE-15 is about events the user creates).
 *
 * @param requestSync asks for a sync run (`SyncCoordinator.request`)
 * @param newFileName the file name of a new object (`<uuid>.ics`); tests pass a counter
 * @param maxSessions how many sessions are kept; the oldest goes first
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
    /** One event of the file as it is kept: the text and what the preview shows; no parsed tree. */
    private class Entry(
        val uid: String,
        val text: String,
        val title: String,
        val time: EventTime,
        val location: String?,
        val isSeries: Boolean,
        val isInvitation: Boolean,
        val sequence: Int,
        val dtstamp: Instant?,
        val lastModified: Instant?,
    ) {
        /** The candidate again (parsed from [text]); null if the text cannot be read. */
        fun candidate(): ImportCandidate? =
            try {
                ImportCandidate(uid, IcsParser.parse(text), text, title, time, location, isSeries, isInvitation, sequence, dtstamp, lastModified)
            } catch (_: IcsParseException) {
                null
            }
    }

    private class Session(val fileName: String?, var entries: List<Entry>, val skippedTasks: Int) {
        /** One commit at a time; a second one finds [result]. */
        val commitLock = Mutex()

        @Volatile
        var result: ImportResult? = null
    }

    private val lock = Mutex()
    private val sessions = LinkedHashMap<Long, Session>()
    private var nextSession = 1L

    /**
     * Reads [text] (IM-01, IM-02) and returns what the import screen shows, with the targets for [calendarId] (null = the calendar of TE-15).
     * A file that cannot be imported (too large, unreadable, no events) gives a preview without items, with the [ImportPreview.problem] and
     * `sessionId` 0.
     */
    suspend fun preview(text: String, fileName: String?, calendarId: CalendarId?): ImportPreview {
        val zone = time.zone()
        // The limit is in bytes: a text of fewer chars can still be larger in UTF-8.
        if (text.length > IcsImportSplitter.MAX_BYTES || (text.length * 3L > IcsImportSplitter.MAX_BYTES && utf8Size(text) > IcsImportSplitter.MAX_BYTES)) {
            return ImportPreview(0, fileName, emptyList(), 0, ImportProblem.TOO_LARGE)
        }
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
     * The preview of an open session for another calendar (IM-02, IM-04): the targets are computed again. An unknown or lost session
     * (the app was restarted, newer sessions replaced it, it was imported already) gives a preview without items and with
     * [ImportProblem.SESSION_GONE].
     */
    suspend fun retarget(sessionId: Long, calendarId: CalendarId): ImportPreview {
        val session = lock.withLock { sessions[sessionId] }
        if (session == null || session.result != null) return ImportPreview(sessionId, null, emptyList(), 0, ImportProblem.SESSION_GONE)
        return withContext(store.ioDispatcher) { buildPreview(sessionId, session, calendarId) }
    }

    /**
     * Writes the file into [calendarId] (IM-02, IM-04, 10.1 step 5). All events are written in one transaction, in the order of the file; if
     * anything fails nothing is written and the session stays. Commits of one session are serialised: a second call returns the result of the
     * first without importing again. An unknown session imports nothing (`ImportResult(0, 0)`); so does a calendar that does not take
     * new events when the file has a new event, and then the session stays open, so the user can pick another calendar.
     */
    suspend fun commit(sessionId: Long, calendarId: CalendarId): ImportResult {
        val session = lock.withLock { sessions[sessionId] } ?: return ImportResult(0, 0)
        return session.commitLock.withLock {
            session.result?.let { return@withLock it }
            val now = time.now()
            val changed = ArrayList<ObjectId>()
            val result = withContext(store.ioDispatcher) { store.transaction { write(session, calendarId, now, changed) } }
            if (result == null) {
                ImportResult(0, 0)
            } else {
                session.result = result
                session.entries = emptyList()
                if (changed.isNotEmpty()) notifyChanged(changed)
                result
            }
        }
    }

    /** Drops the session (the user left the import screen). */
    suspend fun cancel(sessionId: Long) {
        lock.withLock { sessions.remove(sessionId) }
    }

    // ---- internals ----

    private suspend fun open(fileName: String?, split: ImportSplit, calendarId: CalendarId?): ImportPreview {
        if (split.problem != null) return ImportPreview(0, fileName, emptyList(), split.skippedTasks, split.problem)
        val addresses = withContext(store.ioDispatcher) { userAddresses() }
        val entries = split.candidates.map { c ->
            val invitation = c.isInvitation || (addresses.isEmpty() && c.document.events.any { InvitationGuard.hasOrganizerAndAttendee(it) })
            Entry(c.uid, c.text, c.title, c.time, c.location, c.isSeries, invitation, c.sequence, c.dtstamp, c.lastModified)
        }
        val session = Session(fileName, entries, split.skippedTasks)
        val chosen = calendarId ?: chooser.choose()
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
        val addresses = userAddresses()
        var older = 0
        val items = session.entries.mapIndexed { index, entry ->
            val target = targetFor(entry.uid, chosen, calendars)
            if (target is ImportTarget.Update && isOlder(target.objectId, entry, addresses)) older++
            ImportItem(index, entry.title, entry.time, entry.location, target)
        }
        return ImportPreview(sessionId, session.fileName, items, session.skippedTasks, null, older)
    }

    private fun isOlder(id: ObjectId, entry: Entry, addresses: List<String>): Boolean {
        val stored = readText(id) ?: return false
        val candidate = entry.candidate() ?: return false
        return splitter.replaceInto(stored, candidate, addresses) == ReplaceResult.StoredIsNewer
    }

    private fun readText(id: ObjectId): String? =
        try {
            store.objectContent(id)
        } catch (_: ObjectContentUnavailableException) {
            null
        }

    /** The target rule of 6.11 step 5 (see the class description). */
    private fun targetFor(uid: String, chosen: CalendarId?, calendars: List<CalendarInfo>): ImportTarget {
        val rows = store.database.calendarObjectQueries.objectsByUid(uid).executeAsList()
        val inChosen = rows.filter { chosen != null && it.calendar_id == chosen.value }.minWithOrNull(compareBy({ it.deleted }, { it.id }))
        if (inChosen != null) return ImportTarget.Update(ObjectId(inChosen.id), CalendarId(inChosen.calendar_id))
        val writable = calendars.filter { it.rights.canModify }.associate { it.id.value to it }
        // The calendars come in display order: the first copy in that order wins. Tombstones in other calendars do not count.
        val order = calendars.withIndex().associate { it.value.id.value to it.index }
        val first = rows.filter { !it.deleted && it.calendar_id in writable }.minWithOrNull(compareBy({ order[it.calendar_id] ?: Int.MAX_VALUE }, { it.id }))
        return if (first != null) ImportTarget.Update(ObjectId(first.id), CalendarId(first.calendar_id)) else ImportTarget.New
    }

    /** Null if the calendar cannot take the new events of the file; the session stays then. */
    private fun write(session: Session, calendarId: CalendarId, now: Instant, changed: MutableList<ObjectId>): ImportResult? {
        val calendars = store.calendars()
        val targets = session.entries.map { it to targetFor(it.uid, calendarId, calendars) }
        val calendar = calendars.firstOrNull { it.id == calendarId }
        val row = store.database.calendarQueries.selectCalendarById(calendarId.value).executeAsOneOrNull()
        if (targets.any { it.second == ImportTarget.New } && (calendar == null || row == null || !calendar.acceptsNewEvents)) return null
        val addresses = userAddresses()
        val modifiable = calendars.filter { it.rights.canModify }.map { it.id.value }.toSet()
        var created = 0
        var updated = 0
        var older = 0
        for ((entry, target) in targets) {
            when (target) {
                ImportTarget.New -> {
                    val prefix = if (row!!.href.endsWith("/")) row.href else row.href + "/"
                    val id = store.insertLocalObject(
                        calendarId, prefix + newFileName(), entry.uid, entry.text, DerivedColumns.of(entry.text, addresses), now,
                        suppressScheduling = entry.isInvitation,
                    )
                    changed += id
                    created++
                }
                is ImportTarget.Update -> when (update(target, entry, addresses, now, target.calendarId.value in modifiable)) {
                    UpdateOutcome.WRITTEN -> {
                        changed += target.objectId
                        updated++
                    }
                    UpdateOutcome.EQUAL -> updated++
                    UpdateOutcome.OLDER -> older++
                    UpdateOutcome.SKIPPED -> Unit
                }
            }
        }
        return ImportResult(created, updated, older)
    }

    private enum class UpdateOutcome { WRITTEN, EQUAL, OLDER, SKIPPED }

    private fun update(target: ImportTarget.Update, entry: Entry, addresses: List<String>, now: Instant, modifiable: Boolean): UpdateOutcome {
        // A copy that cannot be changed is never answered with a second object of the same UID.
        if (!modifiable) return UpdateOutcome.SKIPPED
        val id = target.objectId
        val stored = store.storedObject(id) ?: return UpdateOutcome.SKIPPED
        val storedText = readText(id) ?: return UpdateOutcome.SKIPPED
        val candidate = entry.candidate() ?: return UpdateOutcome.SKIPPED
        val newText = when (val replaced = splitter.replaceInto(storedText, candidate, addresses)) {
            is ReplaceResult.Updated -> replaced.text
            ReplaceResult.StoredIsNewer -> return UpdateOutcome.OLDER
            ReplaceResult.Unreadable -> return UpdateOutcome.SKIPPED
        }
        val equal = IcsEquivalence.sameContent(storedText, newText)
        if (equal && !stored.deleted) return UpdateOutcome.EQUAL
        // The tombstone comes back as this object (a PUT with its ETag), then the text of the file is written over it.
        if (stored.deleted && !store.restoreTombstone(id, now)) return UpdateOutcome.SKIPPED
        if (!equal && store.applyLocalEdit(id, newText, DerivedColumns.of(newText, addresses), now, QueuePosition.KEEP) != LocalEditResult.WRITTEN) {
            return UpdateOutcome.SKIPPED
        }
        if (entry.isInvitation && !stored.suppressScheduling) store.setSuppressScheduling(id, true)
        return UpdateOutcome.WRITTEN
    }

    /** Best effort after the commit: the import is saved whatever these two do. */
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

    private fun userAddresses(): List<String> =
        store.database.accountQueries.selectAccount().executeAsOneOrNull()?.user_addresses.orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }

    private fun utf8Size(text: String): Int = text.toByteArray(Charsets.UTF_8).size

    companion object {
        /** How many sessions are kept. */
        const val MAX_SESSIONS = 2
    }
}
