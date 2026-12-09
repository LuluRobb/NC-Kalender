package de.lulurobb.nckalender.core.store

import app.cash.sqldelight.TransactionCallbacks
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOne
import app.cash.sqldelight.coroutines.mapToOneOrNull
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
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException
import java.time.Instant

/**
 * Access to the local database for everything that is not a plain query (3.2, 5, 7.6): transactions, the raw
 * text of objects (inline or, over 1 MB, as a file, 5.2), the local queue rules, and the mapping between rows
 * and `:model` types. `:core` uses the generated queries of [database] directly for everything else.
 *
 * Writes follow SY-03: every method here is one transaction (it joins an enclosing [transaction]), so a caller
 * combines an object write, occurrences, reminders and the queue row in one atomic step. Files cannot be
 * rolled back, so they are handled around the commit: a new file is deleted if the transaction rolls back, an
 * old file is deleted only after the commit.
 *
 * The methods block. Call them from a background dispatcher; flows run their queries on [ioDispatcher].
 *
 * @param objectsDirectory folder for objects over [largeObjectBytes] (`noBackupFilesDir/objects`), created on demand.
 * @param listener called inside the transaction whenever the raw text of an object was written.
 * @param largeObjectBytes size in UTF-8 bytes above which an object goes into a file.
 */
class LocalStore(
    val database: NcDatabase,
    objectsDirectory: File,
    val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val listener: ObjectWriteListener = ObjectWriteListener.None,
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

    /** The calendar list as a flow: emits now and after every change of a calendar or of the account's default calendar. */
    fun observeCalendars(): Flow<List<CalendarInfo>> =
        combine(
            database.calendarQueries.selectAllCalendars().asFlow().mapToList(ioDispatcher),
            database.accountQueries.selectAccount().asFlow().mapToOneOrNull(ioDispatcher),
        ) { rows, account ->
            rows.map { it.toInfo(account?.default_calendar_href) }
        }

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
        database.noticeQueries.selectOpenNotices().asFlow().mapToList(ioDispatcher).map { rows -> rows.mapNotNull { it.toNotice() } }

    /**
     * What the database knows for the sync hint (SY-09, SY-10, 7.10): queue length, oldest waiting change, conflicts,
     * rejected objects, last success, problem, the stored offline flag and the account state. `running` is always
     * false: `SyncCoordinator` adds the live run state and may replace `offline` with the live network state.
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
        }
    }

    private class Counts(val pending: Int, val oldestPendingAt: Long?, val conflicts: Int, val rejected: Int)

    // ---- occurrences (SY-03: the views read only the database) ----

    /**
     * Occurrences of visible calendars that overlap [from, to) (5.4, `selectInRange`), as a flow that emits again
     * after every change. Does not extend the expansion window; the event queries (5.3 rule 2) do that first.
     * [zoneId] goes into the timed occurrences, see [toOccurrence].
     */
    fun observeOccurrences(from: Instant, to: Instant, zoneId: String?): Flow<List<Occurrence>> =
        database.occurrenceQueries.selectInRange(from.toEpochMilli(), to.toEpochMilli()).asFlow().mapToList(ioDispatcher)
            .map { rows -> rows.map { it.toOccurrence(zoneId) } }

    /** The same as [observeOccurrences], read once. */
    fun occurrences(from: Instant, to: Instant, zoneId: String?): List<Occurrence> =
        database.occurrenceQueries.selectInRange(from.toEpochMilli(), to.toEpochMilli()).executeAsList().map { it.toOccurrence(zoneId) }

    // ---- objects ----

    /** The object without its raw text, or null. */
    fun storedObject(id: ObjectId): StoredObject? = objects.selectObjectById(id.value).executeAsOneOrNull()?.toStoredObject()

    /** The operation waiting for the object, or null. */
    fun queuedOp(id: ObjectId): QueueOp? = queue.selectOpOfObject(id.value).executeAsOneOrNull()?.op?.toQueueOp()

    /**
     * The raw iCalendar text of the object: the `ics` column or, for objects over 1 MB, the file (M10: the only way
     * the text is read). Null if the object does not exist.
     * @throws ObjectContentUnavailableException when the file named by the row is missing or unreadable.
     */
    fun objectContent(id: ObjectId): String? {
        val row = objects.objectContent(id.value).executeAsOneOrNull() ?: return null
        row.ics?.let { return it }
        val name = row.ics_file ?: return null
        return readFile(id, name)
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
     * Replaces the content with a server version (download, "take server", reload after an upload with a changed
     * server copy): state CLEAN, tombstone and rejection cleared. Because the object is in sync afterwards, its queue
     * row and conflict row (with the server text file) are removed in the same transaction (5.5).
     *
     * @param onlyIfLocalVersion when set, the write applies only if the object still has this `local_version`, is
     * PENDING and no tombstone (reload after `Stored(null)`, 7.5 step 3.3): a newer local edit is never overwritten.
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
        onlyIfLocalVersion: Long? = null,
    ): Boolean = writeContent(ics) { inline, file ->
        val oldFiles = fileNamesOf(id)
        val updated = if (onlyIfLocalVersion == null) {
            objects.replaceObjectFromServer(
                uid = uid, component = component.name, etag = etag, ics = inline, icsFile = file,
                summary = derived.summary, location = derived.location, description = derived.description,
                isRecurring = derived.isRecurring, isInvitation = derived.isInvitation,
                firstStartUtc = derived.firstStartUtc, lastEndUtc = derived.lastEndUtc,
                updatedAt = now.toEpochMilli(), id = id.value,
            ).value
        } else {
            objects.replaceObjectFromServerIfVersion(
                uid = uid, component = component.name, etag = etag, ics = inline, icsFile = file,
                summary = derived.summary, location = derived.location, description = derived.description,
                isRecurring = derived.isRecurring, isInvitation = derived.isInvitation,
                firstStartUtc = derived.firstStartUtc, lastEndUtc = derived.lastEndUtc,
                updatedAt = now.toEpochMilli(), id = id.value, localVersion = onlyIfLocalVersion,
            ).value
        }
        if (updated > 0L) {
            queue.deleteOpOfObject(id.value)
            conflicts.deleteConflict(id.value)
            afterCommit { oldFiles.forEach(files::delete) }
            listener.objectWritten(id, ics)
            true
        } else {
            discardNewFile(file)
            false
        }
    }

    /**
     * A local edit (TE-06, GE-03): new text and derived columns, `local_version` + 1, queue per 7.6:
     *
     * - CLEAN or PENDING: state PENDING and a PUT. An existing queue row keeps its place (the review of the queue
     *   keeps pairs like "new series, then old series" in order); a CLEAN object is appended at the end.
     * - REJECTED: state PENDING again, a fresh queue row at the end, attempts 0 (new attempt with the new content).
     * - CONFLICT: the object stays CONFLICT and blocked, the open conflict now remembers a PUT as the local operation.
     *
     * @return false if the object does not exist or is a tombstone (nothing is written).
     */
    fun applyLocalEdit(id: ObjectId, ics: String, derived: ObjectDerived, now: Instant): Boolean =
        writeContent(ics) { inline, file ->
            val before = objects.selectObjectById(id.value).executeAsOneOrNull()
            if (before == null || before.deleted) {
                discardNewFile(file)
                false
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
                    ObjectState.REJECTED -> {
                        queue.deleteOpOfObject(id.value)
                        queue.insertOp(id.value, QueueOp.PUT.name, nowMs)
                    }
                    ObjectState.CLEAN, ObjectState.PENDING -> queue.replaceOp(id.value, QueueOp.PUT.name, nowMs)
                }
                listener.objectWritten(id, ics)
                true
            }
        }

    /**
     * A local delete (TE-09, 7.6, M4):
     *
     * - never sent (no ETag, `ever_sent` 0): the object and everything that hangs on it is removed at once;
     * - otherwise: a tombstone (`deleted` 1, hidden in the UI) and a DELETE in the queue (kept in place for PENDING,
     *   at the end for REJECTED). A CONFLICT stays blocked and remembers the DELETE as its local operation.
     */
    fun deleteLocally(id: ObjectId, now: Instant): DeleteOutcome =
        database.transactionWithResult {
            val row = objects.selectObjectById(id.value).executeAsOneOrNull()
            if (row == null) {
                DeleteOutcome.NOT_FOUND
            } else if (row.deleted) {
                DeleteOutcome.TOMBSTONED
            } else {
                val state = row.state.toObjectState()
                if (row.etag == null && !row.ever_sent && state != ObjectState.CONFLICT) {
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
                        ObjectState.REJECTED -> {
                            queue.deleteOpOfObject(id.value)
                            queue.insertOp(id.value, QueueOp.DELETE.name, nowMs)
                        }
                        ObjectState.CLEAN, ObjectState.PENDING -> queue.replaceOp(id.value, QueueOp.DELETE.name, nowMs)
                    }
                    DeleteOutcome.TOMBSTONED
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
        return readFile(id, name)
    }

    /**
     * Records a conflict (or updates an open one, which keeps its detection time) and sets the object to CONFLICT
     * (5.5). The server text [serverIcs] is null when the object was deleted on the server; a large text goes
     * into a file like the object's own text.
     */
    fun saveConflict(
        id: ObjectId,
        kind: ConflictKind,
        localOp: QueueOp,
        serverIcs: String?,
        serverEtag: String?,
        now: Instant,
    ) {
        val spilled = serverIcs?.let(::spill)
        try {
            database.transaction {
                spilled?.file?.let { new -> afterRollback { files.delete(new) } }
                val oldFiles = conflicts.selectConflict(id.value).executeAsOneOrNull()?.server_ics_file?.let(::listOf).orEmpty()
                conflicts.upsertConflict(id.value, kind.name, localOp.name, spilled?.inline, spilled?.file, serverEtag, now.toEpochMilli())
                objects.setObjectState(ObjectState.CONFLICT.name, id.value)
                if (oldFiles.isNotEmpty()) afterCommit { oldFiles.forEach(files::delete) }
            }
        } catch (e: Throwable) {
            spilled?.file?.let(files::delete)
            throw e
        }
    }

    /**
     * Deletes the conflict row and its server text file. Does not change the object state: the resolution decides
     * (PENDING when the user keeps his version, CLEAN when he takes the server's, see [replaceFromServer]).
     */
    fun deleteConflict(id: ObjectId) {
        database.transaction {
            val names = conflicts.selectConflict(id.value).executeAsOneOrNull()?.server_ics_file?.let(::listOf).orEmpty()
            conflicts.deleteConflict(id.value)
            if (names.isNotEmpty()) afterCommit { names.forEach(files::delete) }
        }
    }

    // ---- files ----

    /**
     * Deletes files in the objects folder that no object or conflict refers to (left by a crash between writing a
     * file and committing). Meant for the app start; reads no raw text. Returns the number of deleted files.
     */
    fun removeOrphanedFiles(): Int {
        val present = files.names()
        if (present.isEmpty()) return 0
        val referenced = HashSet<String>()
        for (calendar in database.calendarQueries.selectAllCalendars().executeAsList()) {
            for (info in objects.selectObjectSyncInfo(calendar.id).executeAsList()) {
                referenced += fileNamesOf(ObjectId(info.id))
            }
        }
        val orphans = present.filter { it !in referenced }
        orphans.forEach(files::delete)
        return orphans.size
    }

    private fun fileNamesOf(id: ObjectId): List<String> =
        listOfNotNull(
            objects.objectContent(id.value).executeAsOneOrNull()?.ics_file,
            conflicts.selectConflict(id.value).executeAsOneOrNull()?.server_ics_file,
        )

    private fun readFile(id: ObjectId, name: String): String =
        try {
            files.read(name)
        } catch (e: IOException) {
            throw ObjectContentUnavailableException(id, e)
        }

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
            // The transaction callbacks above already removed the file if the transaction was entered; this also
            // covers a failure before it started (for example opening the transaction).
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

        private const val MAX_UTF8_BYTES_PER_CHAR = 3L
    }
}
