package de.lulurobb.nckalender.core.store

import app.cash.sqldelight.TransactionCallbacks
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOne
import app.cash.sqldelight.coroutines.mapToOneOrNull
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.store.db.NcDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

/**
 * Access to the local database for everything that is not a plain query (3.2, 5, 7.6): transactions, the raw
 * text of objects (inline or, over 1 MB, as a file, 5.2), the local queue rules, and the mapping between rows
 * and `:model` types. `:core` uses the generated queries of [database] directly for everything else.
 *
 * Writes follow SY-03: every method here is one transaction (it joins an enclosing [transaction]), so a caller
 * combines an object write, occurrences, reminders and the queue row in one atomic step. Files cannot be
 * rolled back, so they are handled around the commit: a new file is deleted if the transaction rolls back, an
 * old file is deleted only after the commit (of the outermost transaction).
 *
 * The methods block. Call them from a background dispatcher; flows run their queries on [ioDispatcher].
 *
 * Read-then-write decisions (for example "download this object if it is CLEAN") belong into one [transaction] of the
 * caller; the guards of [replaceFromServer] and [saveConflict] re-check the state inside the write as a second line.
 *
 * @param objectsDirectory folder for objects over [largeObjectBytes] (`noBackupFilesDir/objects`), created on demand.
 * @param time only used by [removeOrphanedFiles] (age of files).
 * @param listener called inside the transaction whenever the raw text of an object was written. The final wiring
 * passes the occurrence materializer here; [ObjectWriteListener.None] is for tests and the UI-only phase.
 * @param largeObjectBytes size in UTF-8 bytes above which an object goes into a file.
 */
class LocalStore(
    val database: NcDatabase,
    objectsDirectory: File,
    private val time: TimeSource,
    private val listener: ObjectWriteListener,
    val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val largeObjectBytes: Int = LARGE_OBJECT_BYTES,
) {
    private val files = ObjectFiles(objectsDirectory)
    private val objects get() = database.calendarObjectQueries
    private val queue get() = database.pendingOpQueries
    private val conflicts get() = database.conflictQueries

    /** Runs [body] in one database transaction and returns its result; an exception rolls everything back. Nesting joins the outer transaction. */
    fun <T> transaction(body: () -> T): T = database.transactionWithResult { body() }

    // ---- calendars (KA-01 to KA-03, TE-14, TE-15) ----

    /** All calendars in display order, with the effective colour. */
    fun calendars(): List<CalendarInfo> {
        val defaultHref = database.accountQueries.selectAccount().executeAsOneOrNull()?.default_calendar_href
        return database.calendarQueries.selectAllCalendars().executeAsList().map { it.toInfo(defaultHref) }
    }

    /** One calendar, or null if it does not exist (any more). */
    fun calendar(id: CalendarId): CalendarInfo? {
        val defaultHref = database.accountQueries.selectAccount().executeAsOneOrNull()?.default_calendar_href
        return database.calendarQueries.selectCalendarById(id.value).executeAsOneOrNull()?.toInfo(defaultHref)
    }

    /**
     * The calendar list as a flow: emits now and after every change of a calendar or of the account's default calendar,
     * but only when the list really changed. The queries run on [ioDispatcher].
     */
    fun observeCalendars(): Flow<List<CalendarInfo>> =
        combine(
            database.calendarQueries.selectAllCalendars().asFlow().mapToList(ioDispatcher),
            database.accountQueries.selectAccount().asFlow().mapToOneOrNull(ioDispatcher),
        ) { rows, account ->
            rows.map { it.toInfo(account?.default_calendar_href) }
        }.distinctUntilChanged()

    /** The local id of the calendar with this href, or null. */
    fun calendarIdByHref(href: String): CalendarId? =
        database.calendarQueries.selectCalendarByHref(href).executeAsOneOrNull()?.let { CalendarId(it.id) }

    /** `account.last_used_calendar_href` (TE-15), null before the first event was created. */
    fun lastUsedCalendarHref(): String? = database.accountQueries.selectAccount().executeAsOneOrNull()?.last_used_calendar_href

    // ---- account, notices, sync overview ----

    /** The account as the UI sees it, or null before the setup is done. */
    fun accountView(): AccountView? = database.accountQueries.selectAccount().executeAsOneOrNull()?.toView()

    /** Notices the user has not acknowledged yet (SY-07, SY-10), oldest first, as a flow. */
    fun observeOpenNotices(): Flow<List<Notice>> =
        database.noticeQueries.selectOpenNotices().asFlow().mapToList(ioDispatcher)
            .map { rows -> rows.mapNotNull { it.toNotice() } }
            .distinctUntilChanged()

    /**
     * What the database knows for the sync hint (SY-09, SY-10, 7.10): queue length, oldest waiting change, conflicts,
     * rejected objects, last success, problem, the stored offline flag and the account state. `running` is always
     * false: `SyncCoordinator` adds the live run state and may replace `offline` with the live network state.
     * Emits only when the overview changed.
     */
    fun observeSyncOverview(): Flow<SyncOverview> {
        val counts = combine(
            database.pendingOpQueries.pendingCount().asFlow().mapToOne(ioDispatcher),
            database.pendingOpQueries.oldestPendingEnqueuedAt().asFlow().mapToOneOrNull(ioDispatcher),
            database.conflictQueries.conflictCount().asFlow().mapToOne(ioDispatcher),
            database.calendarObjectQueries.rejectedCount().asFlow().mapToOne(ioDispatcher),
        ) { pending, oldest, conflictCount, rejected -> Counts(pending.toInt(), oldest, conflictCount.toInt(), rejected.toInt()) }
        val state = combine(
            database.syncStateQueries.selectSyncState().asFlow().mapToOneOrNull(ioDispatcher),
            database.accountQueries.selectAccount().asFlow().mapToOneOrNull(ioDispatcher),
        ) { sync, account -> sync to account }
        return combine(counts, state) { c, (sync, account) ->
            SyncOverview(
                running = false,
                offline = sync?.offline ?: false,
                pendingCount = c.pending,
                conflictCount = c.conflicts,
                rejectedCount = c.rejected,
                authInvalid = account?.state == AccountState.AUTH_INVALID.name,
                problem = sync?.problem.toSyncProblem(),
                lastSuccessAt = sync?.last_success_at?.let(Instant::ofEpochMilli),
                oldestPendingAt = c.oldestPendingAt?.let(Instant::ofEpochMilli),
                lastUploadFailed = sync?.last_upload_failed ?: false,
            )
        }.distinctUntilChanged()
    }

    private class Counts(val pending: Int, val oldestPendingAt: Long?, val conflicts: Int, val rejected: Int)

    // ---- occurrences (SY-03: the views read only the database) ----

    /**
     * Occurrences of visible calendars that overlap [from, to) (5.4, `selectInRange`), as a flow that emits again
     * when the result changed. Does not extend the expansion window; the event queries (5.3 rule 2) do that first.
     * The zone of a timed occurrence comes from the row (null = floating, TE-12), the flow holds no device zone, so it
     * stays right when the device zone changes.
     *
     * For the later event service: for an existing event, the zone of a change is always taken from the stored event
     * (the raw text), never from a value that came back from the UI (TE-12, TE-13).
     */
    fun observeOccurrences(from: Instant, to: Instant): Flow<List<Occurrence>> =
        database.occurrenceQueries.selectInRange(from.toEpochMilli(), to.toEpochMilli()).asFlow().mapToList(ioDispatcher)
            .map { rows -> rows.map { it.toOccurrence() } }
            .distinctUntilChanged()

    /**
     * A cheap change signal for the occurrences in [from, to) of the visible calendars (the widgets, WI-03): emits once at the
     * start and again after every write to a table the range query reads (occurrences, calendars, objects). The result list is
     * not read, so nothing is loaded or mapped.
     */
    fun observeOccurrenceChanges(from: Instant, to: Instant): Flow<Unit> =
        database.occurrenceQueries.selectInRange(from.toEpochMilli(), to.toEpochMilli()).asFlow().map { }

    /** The same as [observeOccurrences], read once. */
    fun occurrences(from: Instant, to: Instant): List<Occurrence> =
        database.occurrenceQueries.selectInRange(from.toEpochMilli(), to.toEpochMilli()).executeAsList().map { it.toOccurrence() }

    // ---- objects ----

    /** The object without its raw text, or null. */
    fun storedObject(id: ObjectId): StoredObject? = objects.selectObjectById(id.value).executeAsOneOrNull()?.toStoredObject()

    /** The operation waiting for the object, or null. */
    fun queuedOp(id: ObjectId): QueueOp? = queue.selectOpOfObject(id.value).executeAsOneOrNull()?.op?.toQueueOp()

    /**
     * The raw iCalendar text of the object: the `ics` column or, for objects over 1 MB, the file (M10: the only way
     * the text is read). Null if the object does not exist.
     *
     * Row and file are two reads. If a concurrent edit switched the file in between, the row is read again once
     * and the new reference is used. For an upload use [objectSnapshot], which also gives the version.
     *
     * @throws ObjectContentUnavailableException when the file named by the row is missing or unreadable.
     */
    fun objectContent(id: ObjectId): String? = readContent(id)?.content

    /**
     * The raw text and the `local_version` it belongs to (7.5 step 3). The uploader reads the snapshot, sends the text and
     * then applies the result with a guard on exactly this version ([ReplaceGuard.LocalVersion],
     * `setObjectStateIfVersion` and the other `...IfVersion` writers): an edit made during the upload has a higher
     * version and is never overwritten or marked clean. Null if the object does not exist.
     */
    fun objectSnapshot(id: ObjectId): ObjectSnapshot? = readContent(id)

    private fun readContent(id: ObjectId): ObjectSnapshot? {
        var attempt = 0
        while (true) {
            val (row, version) = database.transactionWithResult {
                objects.objectContent(id.value).executeAsOneOrNull() to
                    objects.selectObjectById(id.value).executeAsOneOrNull()?.local_version
            }
            if (row == null || version == null) return null
            row.ics?.let { return ObjectSnapshot(it, version) }
            val name = row.ics_file ?: return null
            try {
                return ObjectSnapshot(files.read(name), version)
            } catch (e: IOException) {
                attempt++
                val current = objects.selectObjectById(id.value).executeAsOneOrNull()?.ics_file
                // Retry once if the row points to another file now (a concurrent edit switched it).
                if (attempt >= 2 || current == name) throw ObjectContentUnavailableException(id, e)
            }
        }
    }

    /**
     * Creates an object locally (TE-01, IM-01): state PENDING, no ETag, `local_version` 1, and a PUT at the end of the
     * queue (SY-04), all in one transaction. The caller chooses [href] ("<calendar href><uuid>.ics") and [uid].
     */
    fun insertLocalObject(
        calendarId: CalendarId,
        href: String,
        uid: String,
        ics: String,
        derived: ObjectDerived,
        now: Instant,
        component: ComponentType = ComponentType.VEVENT,
        suppressScheduling: Boolean = false,
    ): ObjectId = writeContent(ics) { inline, file ->
        objects.insertObject(
            calendarId = calendarId.value, href = href, uid = uid, component = component.name, etag = null,
            ics = inline, icsFile = file, state = ObjectState.PENDING.name, localVersion = 1,
            suppressScheduling = suppressScheduling, summary = derived.summary, location = derived.location,
            description = derived.description, isRecurring = derived.isRecurring, isInvitation = derived.isInvitation,
            firstStartUtc = derived.firstStartUtc, lastEndUtc = derived.lastEndUtc, updatedAt = now.toEpochMilli(),
        )
        val id = ObjectId(objects.selectObjectIdByHref(calendarId.value, href).executeAsOne())
        queue.replaceOp(id.value, QueueOp.PUT.name, now.toEpochMilli())
        listener.objectWritten(id, ics)
        id
    }

    /** Creates an object downloaded from the server: state CLEAN, [etag] as received, no queue row (7.5 step 4). */
    fun insertServerObject(
        calendarId: CalendarId,
        href: String,
        uid: String,
        component: ComponentType,
        etag: String?,
        ics: String,
        derived: ObjectDerived,
        now: Instant,
    ): ObjectId = writeContent(ics) { inline, file ->
        objects.insertObject(
            calendarId = calendarId.value, href = href, uid = uid, component = component.name, etag = etag,
            ics = inline, icsFile = file, state = ObjectState.CLEAN.name, localVersion = 0, suppressScheduling = false,
            summary = derived.summary, location = derived.location, description = derived.description,
            isRecurring = derived.isRecurring, isInvitation = derived.isInvitation,
            firstStartUtc = derived.firstStartUtc, lastEndUtc = derived.lastEndUtc, updatedAt = now.toEpochMilli(),
        )
        val id = ObjectId(objects.selectObjectIdByHref(calendarId.value, href).executeAsOne())
        listener.objectWritten(id, ics)
        id
    }

    /**
     * Replaces the content with a server version: state CLEAN, tombstone and rejection cleared. Because the object is in
     * sync afterwards, its queue row and conflict row (with the server text file) are removed in the same transaction (5.5).
     *
     * The [guard] is checked inside the write transaction (see [ReplaceGuard]): a download uses
     * [ReplaceGuard.CleanOnly], the reload after an upload [ReplaceGuard.LocalVersion], and only the user's explicit
     * "take server version" uses [ReplaceGuard.Unconditional]. A caller that decided "this object needs a download"
     * from a read should do the read and this write in one [transaction].
     *
     * With [ReplaceGuard.Unconditional] the `local_version` is raised by one, so the result of an upload that is still in
     * flight (guarded by the old version) is never applied over the server version that was just taken (7.5 step 3).
     *
     * @return false if nothing was written (object gone, or the guard did not hold).
     */
    fun replaceFromServer(
        id: ObjectId,
        uid: String,
        component: ComponentType,
        etag: String?,
        ics: String,
        derived: ObjectDerived,
        now: Instant,
        guard: ReplaceGuard,
    ): Boolean = writeContent(ics) { inline, file ->
        val before = objects.selectObjectById(id.value).executeAsOneOrNull()
        val allowed = before != null && when (guard) {
            ReplaceGuard.CleanOnly -> before.state.toObjectState() == ObjectState.CLEAN
            is ReplaceGuard.LocalVersion ->
                before.state.toObjectState() == ObjectState.PENDING && !before.deleted && before.local_version == guard.version
            ReplaceGuard.Unconditional -> true
        }
        if (allowed) {
            val oldFiles = fileNamesOf(id)
            objects.replaceObjectFromServer(
                uid = uid, component = component.name, etag = etag, ics = inline, icsFile = file,
                summary = derived.summary, location = derived.location, description = derived.description,
                isRecurring = derived.isRecurring, isInvitation = derived.isInvitation,
                firstStartUtc = derived.firstStartUtc, lastEndUtc = derived.lastEndUtc,
                updatedAt = now.toEpochMilli(), id = id.value,
            )
            if (guard == ReplaceGuard.Unconditional) {
                // The user took the server version: an upload still in flight must not match any more (like resetObjectToServer).
                // :store has no query that only raises the version, so reuse resetObjectToServer and put the ETag back.
                objects.resetObjectToServer(id.value)
                objects.setObjectEtag(etag, id.value)
            }
            queue.deleteOpOfObject(id.value)
            conflicts.deleteConflict(id.value)
            afterCommit { oldFiles.forEach(files::delete) }
            listener.objectWritten(id, ics)
        } else {
            discardNewFile(file)
        }
        allowed
    }

    /**
     * A local edit (TE-06, GE-03): new text and derived columns, `local_version` + 1, queue per 7.6:
     *
     * - CLEAN or PENDING: state PENDING and a PUT. With [QueuePosition.KEEP] an existing queue row keeps its place, with
     *   [QueuePosition.END] it moves to the end; a CLEAN object is appended in both cases.
     * - REJECTED: state PENDING again, a fresh queue row at the end, attempts 0 (new attempt with the new content).
     * - CONFLICT: the object stays CONFLICT and blocked, the open conflict now remembers a PUT as the local operation.
     */
    fun applyLocalEdit(
        id: ObjectId,
        ics: String,
        derived: ObjectDerived,
        now: Instant,
        queuePosition: QueuePosition = QueuePosition.KEEP,
    ): LocalEditResult = writeContent(ics) { inline, file ->
        val before = objects.selectObjectById(id.value).executeAsOneOrNull()
        if (before == null || before.deleted) {
            discardNewFile(file)
            if (before == null) LocalEditResult.NOT_FOUND else LocalEditResult.TOMBSTONE
        } else {
            val nowMs = now.toEpochMilli()
            objects.updateObjectLocalEdit(
                ics = inline, icsFile = file, summary = derived.summary, location = derived.location,
                description = derived.description, isRecurring = derived.isRecurring,
                isInvitation = derived.isInvitation, firstStartUtc = derived.firstStartUtc,
                lastEndUtc = derived.lastEndUtc, updatedAt = nowMs, id = id.value,
            )
            before.ics_file?.let { old -> afterCommit { files.delete(old) } }
            when (before.state.toObjectState()) {
                ObjectState.CONFLICT -> {
                    conflicts.updateConflictLocalOp(QueueOp.PUT.name, id.value)
                    queue.replaceOp(id.value, QueueOp.PUT.name, nowMs)
                }
                ObjectState.REJECTED -> enqueue(id, QueueOp.PUT, nowMs, QueuePosition.END)
                ObjectState.CLEAN, ObjectState.PENDING -> enqueue(id, QueueOp.PUT, nowMs, queuePosition)
            }
            listener.objectWritten(id, ics)
            LocalEditResult.WRITTEN
        }
    }

    /**
     * A local delete (TE-09, 7.6, M4):
     *
     * - never sent (state PENDING or REJECTED, no ETag, `ever_sent` 0): the object and everything that hangs on it is
     *   removed at once. A CLEAN object without an ETag exists on the server and is not "never sent";
     * - a CONFLICT whose server side is already deleted: both sides want it gone, the object is removed;
     * - otherwise: a tombstone (`deleted` 1, hidden in the UI) and a DELETE in the queue (position per
     *   [queuePosition], REJECTED always at the end). A CONFLICT with a changed server version stays blocked and
     *   remembers the DELETE as its local operation.
     */
    fun deleteLocally(id: ObjectId, now: Instant, queuePosition: QueuePosition = QueuePosition.KEEP): DeleteOutcome =
        database.transactionWithResult {
            val row = objects.selectObjectById(id.value).executeAsOneOrNull()
            if (row == null) {
                DeleteOutcome.NOT_FOUND
            } else if (row.deleted) {
                DeleteOutcome.TOMBSTONED
            } else {
                val state = row.state.toObjectState()
                val serverGone = state == ObjectState.CONFLICT &&
                    conflicts.selectConflict(id.value).executeAsOneOrNull()?.kind?.toConflictKind() == ConflictKind.DELETED_ON_SERVER
                val neverSent = (state == ObjectState.PENDING || state == ObjectState.REJECTED) && row.etag == null && !row.ever_sent
                if (neverSent || serverGone) {
                    removeInTransaction(id, this)
                    DeleteOutcome.REMOVED
                } else {
                    val nowMs = now.toEpochMilli()
                    objects.markObjectDeleted(nowMs, id.value)
                    when (state) {
                        ObjectState.CONFLICT -> {
                            conflicts.updateConflictLocalOp(QueueOp.DELETE.name, id.value)
                            queue.replaceOp(id.value, QueueOp.DELETE.name, nowMs)
                        }
                        ObjectState.REJECTED -> enqueue(id, QueueOp.DELETE, nowMs, QueuePosition.END)
                        ObjectState.CLEAN, ObjectState.PENDING -> enqueue(id, QueueOp.DELETE, nowMs, queuePosition)
                    }
                    DeleteOutcome.TOMBSTONED
                }
            }
        }

    /**
     * An upload (PUT) was confirmed by the server (7.5 step 3.3). In one transaction:
     *
     * - the object does not exist any more: nothing is written, [UploadConfirmation.GONE];
     * - the object is in CONFLICT (the conflict dialog decides the ETag) or CLEAN (the user took the server version or the
     *   write access was revoked meanwhile, which sets the ETag back on purpose: the next download must replace the text
     *   and not skip it as an echo): nothing is written, [UploadConfirmation.NOT_APPLIED];
     * - otherwise (PENDING, also a tombstone, or REJECTED) the new [etag] is **always** stored: an edit made during the
     *   upload, a tombstone or a rejection must not keep the old ETag, because the next PUT or DELETE would get a 412 and a
     *   false conflict against the user's own edits;
     * - and only while the object still has the [sentVersion] that was uploaded, is PENDING and not a tombstone, it
     *   becomes CLEAN and its queue row is removed ([UploadConfirmation.APPLIED]). An edit made during the upload has a
     *   higher version and keeps its own queue row; a tombstone keeps its DELETE row, which now runs with this ETag.
     *
     * Use this instead of combining the guarded "mark clean" with an unguarded removal of the queue row.
     */
    fun confirmUpload(id: ObjectId, sentVersion: Long, etag: String): UploadConfirmation =
        database.transactionWithResult {
            val row = objects.selectObjectById(id.value).executeAsOneOrNull()
            if (row == null) {
                UploadConfirmation.GONE
            } else if (row.state.toObjectState().let { it == ObjectState.CONFLICT || it == ObjectState.CLEAN }) {
                UploadConfirmation.NOT_APPLIED
            } else {
                objects.setObjectEtag(etag, id.value)
                val applies = !row.deleted && row.local_version == sentVersion && row.state.toObjectState() == ObjectState.PENDING
                if (applies) {
                    objects.markObjectCleanIfVersion(id.value, sentVersion)
                    queue.deleteOpOfObject(id.value)
                    UploadConfirmation.APPLIED
                } else {
                    UploadConfirmation.NOT_APPLIED
                }
            }
        }

    /**
     * A DELETE was confirmed by the server (or the server no longer has the object): the tombstone, its queue row and files
     * are removed, but only while the object is still the tombstone that was sent ([sentVersion], PENDING). If the
     * object changed meanwhile (for example the user took the server version, which raises the version) nothing is removed.
     *
     * @return true if the object was removed.
     */
    fun confirmDelete(id: ObjectId, sentVersion: Long): Boolean =
        database.transactionWithResult {
            val row = objects.selectObjectById(id.value).executeAsOneOrNull()
            val applies = row != null && row.deleted && row.local_version == sentVersion && row.state.toObjectState() == ObjectState.PENDING
            if (applies) removeInTransaction(id, this)
            applies
        }

    /**
     * Gives up the local change of an object and goes back to the server's side (7.5 step 2, write access revoked): state
     * CLEAN, no tombstone, ETag NULL (so the next download does not skip it as an echo), `local_version` + 1 (an upload in
     * flight no longer applies), and the queue row and the conflict row (with its server text file) are removed, all in
     * one transaction. The local text stays until the download replaces it; the caller makes sure that a download follows
     * (`force_full_sync`). Only for objects that have an ETag; an object without one has nothing to go back to
     * ([removeObject]).
     *
     * The listener is called with the current text, because the reset can make a tombstone visible again and the
     * occurrences must then be right at once (a forced download replaces the text later, which writes them again). The
     * sync must use this method and never the raw `resetObjectToServer` query. If the text cannot be read (a missing
     * file) the listener is skipped and the rows stay as they are.
     *
     * @return false if there is no such object.
     */
    fun resetToServer(id: ObjectId): Boolean =
        database.transactionWithResult {
            val exists = objects.selectObjectById(id.value).executeAsOneOrNull() != null
            if (exists) {
                val conflictFile = conflicts.selectConflict(id.value).executeAsOneOrNull()?.server_ics_file
                objects.resetObjectToServer(id.value)
                queue.deleteOpOfObject(id.value)
                conflicts.deleteConflict(id.value)
                conflictFile?.let { old -> afterCommit { files.delete(old) } }
                val text = try {
                    readContent(id)?.content
                } catch (_: ObjectContentUnavailableException) {
                    null
                }
                if (text != null) listener.objectWritten(id, text)
            }
            exists
        }

    /**
     * Lifts a local tombstone (undo of a delete, an import onto a deleted copy): the object is visible again with its text,
     * `local_version` + 1 (a DELETE that is on its way no longer applies), state PENDING (a CONFLICT stays blocked and now
     * remembers a PUT) and a PUT in the queue (an existing row keeps its place). The raw text is not changed, the listener
     * is called with it so the occurrences are right at once, all in one transaction.
     *
     * The object does not go back to CLEAN even if nothing changed: the store cannot know whether the DELETE already reached the
     * server, and a PUT with the old ETag is right in both cases (a 412 for a deleted object ends in the normal conflict
     * dialog, nothing is lost silently).
     *
     * @return false if there is no such object or it is not a tombstone.
     */
    fun restoreTombstone(id: ObjectId, now: Instant): Boolean =
        database.transactionWithResult {
            val row = objects.selectObjectById(id.value).executeAsOneOrNull()
            if (row == null || !row.deleted) {
                false
            } else {
                val nowMs = now.toEpochMilli()
                objects.restoreObjectTombstone(nowMs, id.value)
                if (row.state.toObjectState() == ObjectState.CONFLICT) conflicts.updateConflictLocalOp(QueueOp.PUT.name, id.value)
                queue.replaceOp(id.value, QueueOp.PUT.name, nowMs)
                val text = try {
                    readContent(id)?.content
                } catch (_: ObjectContentUnavailableException) {
                    null
                }
                if (text != null) listener.objectWritten(id, text)
                true
            }
        }

    /**
     * Sets whether the next PUT of the object carries `x-nc-scheduling: false` (imported foreign invitations, 10.1 step 5). No new
     * version and no queue change; call it in the transaction of the write that needs it.
     */
    fun setSuppressScheduling(id: ObjectId, suppress: Boolean) {
        objects.setObjectSuppressScheduling(suppress, id.value)
    }

    private fun enqueue(id: ObjectId, op: QueueOp, nowMs: Long, position: QueuePosition) {
        when (position) {
            QueuePosition.KEEP -> queue.replaceOp(id.value, op.name, nowMs)
            QueuePosition.END -> {
                queue.deleteOpOfObject(id.value)
                queue.insertOp(id.value, op.name, nowMs)
            }
        }
    }

    /**
     * Removes an object for good (deletion confirmed by the server, deleted on the server and no local change):
     * the row, its queue row, conflict, occurrences and reminders (cascade) and its files. Returns false if there was none.
     */
    fun removeObject(id: ObjectId): Boolean = database.transactionWithResult { removeInTransaction(id, this) }

    /** Removes a calendar with all its objects (7.5 step 2) and their files. Returns false if there was none. */
    fun removeCalendar(id: CalendarId): Boolean =
        database.transactionWithResult {
            val exists = database.calendarQueries.selectCalendarById(id.value).executeAsOneOrNull() != null
            if (exists) {
                val names = objects.selectObjectSyncInfo(id.value).executeAsList().flatMap { fileNamesOf(ObjectId(it.id)) }
                database.calendarQueries.deleteCalendar(id.value)
                afterCommit { names.forEach(files::delete) }
            }
            exists
        }

    private fun removeInTransaction(id: ObjectId, callbacks: TransactionCallbacks): Boolean {
        val exists = objects.selectObjectById(id.value).executeAsOneOrNull() != null
        if (exists) {
            val names = fileNamesOf(id)
            objects.deleteObject(id.value)
            callbacks.afterCommit { names.forEach(files::delete) }
        }
        return exists
    }

    // ---- conflicts (SY-08, 7.7) ----

    /** The open conflict of the object without the server text, or null. */
    fun conflict(id: ObjectId): ConflictRecord? =
        conflicts.selectConflict(id.value).executeAsOneOrNull()?.let {
            ConflictRecord(id, it.kind.toConflictKind(), it.local_op.toQueueOp(), it.server_etag, Instant.ofEpochMilli(it.detected_at))
        }

    /** The server version of an open conflict; null if the conflict does not exist or the object was deleted on the server. */
    fun conflictServerContent(id: ObjectId): String? {
        val row = conflicts.selectConflict(id.value).executeAsOneOrNull() ?: return null
        row.server_ics?.let { return it }
        val name = row.server_ics_file ?: return null
        return try {
            files.read(name)
        } catch (e: IOException) {
            throw ObjectContentUnavailableException(id, e)
        }
    }

    /**
     * Records that the server version differs from a waiting local change (7.5 steps 3.4 and 4.4) and blocks the object
     * (5.5: a CONFLICT object has a blocked queue row). In one transaction:
     *
     * - the object becomes CONFLICT; a CLEAN object has no local change and cannot conflict (nothing is written);
     * - a new conflict remembers what waits locally (the operation of the queue row, else DELETE for a tombstone, else
     *   PUT). An open conflict keeps its local operation and its detection time and only takes the newer server version
     *   (so a local delete made in between stays a delete);
     * - a missing queue row is created.
     *
     * The server text [serverIcs] is null when the object was deleted on the server; a large text goes into a file.
     *
     * @param onlyIfLocalVersion for an upload result: nothing is written if the object was edited since (higher version).
     * @return false if nothing was written (object missing, CLEAN, or version guard).
     */
    fun saveConflict(
        id: ObjectId,
        kind: ConflictKind,
        serverIcs: String?,
        serverEtag: String?,
        now: Instant,
        onlyIfLocalVersion: Long? = null,
    ): Boolean {
        val spilled = serverIcs?.let(::spill)
        try {
            return database.transactionWithResult {
                spilled?.file?.let { new -> afterRollback { files.delete(new) } }
                val obj = objects.selectObjectById(id.value).executeAsOneOrNull()
                val applies = obj != null && obj.state.toObjectState() != ObjectState.CLEAN &&
                    (onlyIfLocalVersion == null || obj.local_version == onlyIfLocalVersion)
                if (applies) {
                    val existing = conflicts.selectConflict(id.value).executeAsOneOrNull()
                    val queued = queue.selectOpOfObject(id.value).executeAsOneOrNull()
                    val localOp = existing?.local_op?.toQueueOp()
                        ?: queued?.op?.toQueueOp()
                        ?: if (obj.deleted) QueueOp.DELETE else QueueOp.PUT
                    if (existing == null) {
                        conflicts.upsertConflict(id.value, kind.name, localOp.name, spilled?.inline, spilled?.file, serverEtag, now.toEpochMilli())
                    } else {
                        conflicts.updateConflictServerVersion(
                            kind = kind.name, serverIcs = spilled?.inline, serverIcsFile = spilled?.file,
                            serverEtag = serverEtag, objectId = id.value,
                        )
                        existing.server_ics_file?.let { old -> afterCommit { files.delete(old) } }
                    }
                    if (queued == null) queue.replaceOp(id.value, localOp.name, now.toEpochMilli())
                    objects.setObjectState(ObjectState.CONFLICT.name, id.value)
                } else {
                    discardNewFile(spilled?.file)
                }
                applies
            }
        } catch (e: Throwable) {
            spilled?.file?.let(files::delete)
            throw e
        }
    }

    /**
     * Resolves a conflict with "keep mine" (ConflictChoice.KEEP_MINE, 7.7), in one transaction: the conflict row (and its
     * server text file) is removed, the object is PENDING again and its queue row is kept (attempts reset) with the
     * operation that was waiting. The ETag is set so that the next upload overwrites the server's version
     * (`If-Match` with the ETag of the server version found, or create-only when the server deleted the object).
     * If a local DELETE meets a server that deleted the object already, nothing is left to do and the object is removed.
     *
     * "Take server version" is [replaceFromServer] with [ReplaceGuard.Unconditional]; accepting a deletion on the server
     * is [removeObject]. Both end the conflict completely.
     *
     * @return false if the object has no open conflict.
     */
    fun resolveKeepMine(id: ObjectId, now: Instant): Boolean =
        database.transactionWithResult {
            val obj = objects.selectObjectById(id.value).executeAsOneOrNull()
            val conflict = conflicts.selectConflict(id.value).executeAsOneOrNull()
            if (obj == null || conflict == null || obj.state.toObjectState() != ObjectState.CONFLICT) {
                false
            } else {
                val kind = conflict.kind.toConflictKind()
                val localOp = conflict.local_op.toQueueOp()
                if (kind == ConflictKind.DELETED_ON_SERVER && localOp == QueueOp.DELETE) {
                    removeInTransaction(id, this)
                } else {
                    objects.setObjectEtag(if (kind == ConflictKind.MODIFIED_ON_SERVER) conflict.server_etag else null, id.value)
                    objects.setObjectState(ObjectState.PENDING.name, id.value)
                    queue.replaceOp(id.value, localOp.name, now.toEpochMilli())
                    conflicts.deleteConflict(id.value)
                    conflict.server_ics_file?.let { old -> afterCommit { files.delete(old) } }
                }
                true
            }
        }

    // ---- files ----

    /**
     * Deletes files in the objects folder that no object or conflict refers to (left by a crash between writing a
     * file and committing). Meant for the app start. Files younger than [ORPHAN_MIN_AGE] (by the modification time
     * against [time]) are never touched: they may belong to a transaction that is still running, and temporary
     * files are written there first. The references come from one query (`selectReferencedFileNames`: `ics_file` of the
     * objects and `server_ics_file` of the conflicts), which is consistent without a transaction. Returns the number of
     * deleted files.
     */
    fun removeOrphanedFiles(): Int {
        val cutoff = time.now().minus(ORPHAN_MIN_AGE).toEpochMilli()
        val candidates = files.entries().filter { (_, modified) -> modified < cutoff }.map { it.first }
        if (candidates.isEmpty()) return 0
        val referenced = objects.selectReferencedFileNames().executeAsList().toHashSet()
        val orphans = candidates.filter { it !in referenced }
        orphans.forEach(files::delete)
        return orphans.size
    }

    /** The files an object holds: its own text and the server text of its conflict. Reads columns, not the raw text of the object. */
    private fun fileNamesOf(id: ObjectId): List<String> =
        listOfNotNull(
            objects.selectObjectById(id.value).executeAsOneOrNull()?.ics_file,
            conflicts.selectConflict(id.value).executeAsOneOrNull()?.server_ics_file,
        )

    private class Spilled(val inline: String?, val file: String?)

    private fun spill(text: String): Spilled = if (isLarge(text)) Spilled(null, files.write(text)) else Spilled(text, null)

    /** UTF-8 size above the limit. A UTF-16 char takes at most 3 bytes, so short texts need no encoding. */
    private fun isLarge(text: String): Boolean =
        when {
            text.length.toLong() * MAX_UTF8_BYTES_PER_CHAR <= largeObjectBytes -> false
            text.length > largeObjectBytes -> true
            else -> text.toByteArray(Charsets.UTF_8).size > largeObjectBytes
        }

    /**
     * Writes [text] as inline text or file and runs [body] in a transaction with the two column values. A new file is
     * removed if the transaction rolls back (also an enclosing one). If the body does not use the file it calls
     * [discardNewFile].
     */
    private fun <T> writeContent(text: String, body: TransactionCallbacks.(inline: String?, file: String?) -> T): T {
        val spilled = spill(text)
        try {
            return database.transactionWithResult {
                spilled.file?.let { new -> afterRollback { files.delete(new) } }
                body(this, spilled.inline, spilled.file)
            }
        } catch (e: Throwable) {
            // The rollback callback above already removed the file if the transaction was entered; this also covers a
            // failure before it started.
            spilled.file?.let(files::delete)
            throw e
        }
    }

    private fun TransactionCallbacks.discardNewFile(file: String?) {
        if (file != null) afterCommit { files.delete(file) }
    }

    companion object {
        /** 5.2: raw texts over 1 MB (1,048,576 bytes) go into a file. */
        const val LARGE_OBJECT_BYTES: Int = 1_048_576

        /** Files younger than this are never deleted as orphans. */
        val ORPHAN_MIN_AGE: Duration = Duration.ofMinutes(10)

        private const val MAX_UTF8_BYTES_PER_CHAR = 3L
    }
}
