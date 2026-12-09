package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.store.ConflictKind
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectContentUnavailableException
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.ObjectSnapshot
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.ReplaceGuard
import de.lulurobb.nckalender.core.store.UploadConfirmation
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.text.IcsEquivalence
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.DeleteOutcome
import de.lulurobb.nckalender.remote.dav.FetchedObject
import de.lulurobb.nckalender.remote.dav.MultigetEntry
import de.lulurobb.nckalender.remote.dav.Precondition
import de.lulurobb.nckalender.remote.dav.PutOutcome
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.store.db.NextOps

/**
 * Step 3 of the sync run (7.5, 7.6, 7.7, 7.8; SY-01, SY-04, SY-07, SY-08, TE-09, M4, M5, M6): the upload of the queue, strictly
 * in `seq` order, one waiting operation per object. Plug it into the engine: `SyncEngine(..., uploads = QueueUploader(...))`.
 *
 * What is sent is always the current text of the object ([LocalStore.objectSnapshot], with the `local_version` it belongs
 * to); the result is applied only while the object still has that version (SY-03), so an edit made during the upload is never
 * lost and never marked clean.
 *
 * **Order.** Rows are taken one by one in queue order; the queue is read again after every row. A pair that was queued in a
 * fixed order (series split: new series first, calendar move: new object first, 7.6) is protected: the old object of a pair
 * waits (it is skipped in this run, not uploaded) while the new one is not CLEAN. The pair is found by the UID (the moved
 * object lives under the same UID in the other calendar) or by `RELATED-TO;RELTYPE=SIBLING` (the series split).
 *
 * **Failures (7.8).** Run level (offline, certificate, 401, 429, 503, an unreadable answer): the result carries `abort`, the
 * run ends. Upload phase: 500, 502, 504 and the like count one attempt for the object, five attempts make it REJECTED, below
 * that the phase ends and the order stays; 507 ends the phase without counting (problem STORAGE_FULL). Object level: 400,
 * 405, 409 (other), 413, 415, 422 reject the object at once, a 403 does so unless the calendar rights say that write access
 * is gone (then the waiting changes are given up as in 7.5 step 2); a rejected object never blocks the rest. Reads that only
 * look (the GET after a PUT or a 412, the REPORT and GET of a tombstone) never decide about rights: Forbidden, a client error,
 * a server error or a document problem (too large, bad encoding, truncated) there counts one attempt like a 500, and so does a
 * read that gives no usable answer (no object, unreadable text, no ETag), see [readFailure].
 *
 * **Tombstones (delete).** With an ETag the DELETE is sent with it. Without one, one multiget of the href is read first and
 * the UID is checked: ours is deleted with the ETag of that same answer, a foreign non-empty UID or a missing object drops
 * the tombstone without a DELETE. Reads that give no answer (unparseable text, empty UID, no usable ETag, 403, 4xx, 5xx, a
 * document problem) count one attempt like a server error: the fifth makes the object REJECTED with a notice and the queue
 * behind it goes on. Only the failures that end the run (offline, certificate, 401, 429, 503) abort. The write-rights
 * check (WriteRevocation) is never entered from a read. A 404 on the REPORT removes the tombstone only when the calendar is
 * confirmed gone (missing from the list, see M7); for a calendar that is still listed it counts like any other failure.
 */
class QueueUploader(
    private val store: LocalStore,
    private val time: TimeSource,
    private val reader: EventReader,
) : UploadPhase {
    override suspend fun upload(context: UploadContext): UploadResult = Run(context.dav).execute()

    private companion object {
        /** Status kept with a REJECTED tombstone whose server state could not be read (counts like a bad gateway). */
        const val STATUS_UNREADABLE = 502
    }

    private sealed interface Next {
        data object Continue : Next
        class Stop(val problem: SyncProblem) : Next
        class Abort(val failure: RemoteFailure) : Next
    }

    /** One row being processed: the queue row and the version the sent content belongs to. */
    private class Item(val row: NextOps, val version: Long) {
        val id: ObjectId get() = ObjectId(row.object_id)
    }

    private inner class Run(private val dav: DavClient) {
        private val objects get() = store.database.calendarObjectQueries
        private val queue get() = store.database.pendingOpQueries
        private val calendars get() = store.database.calendarQueries

        private var uploaded = 0
        private var newConflicts = 0
        private var newRejected = 0
        private var stopProblem: SyncProblem? = null
        private var calendarsReset = 0
        private val changed = LinkedHashSet<ObjectId>()

        /** Rows already handled in this run (object, version, ETag, operation), so a row that stays in the queue is not tried again and again. */
        private val handled = HashSet<List<Any?>>()

        /** Objects whose ETag or address was taken over from the server once in this run; a second time it is a conflict. */
        private val adopted = HashSet<Long>()

        suspend fun execute(): UploadResult {
            while (true) {
                val row = nextRow() ?: break
                when (val next = process(row)) {
                    Next.Continue -> Unit
                    is Next.Stop -> {
                        stopProblem = next.problem
                        break
                    }
                    is Next.Abort -> return result(abort = next.failure)
                }
            }
            return result()
        }

        private fun result(abort: RemoteFailure? = null): UploadResult =
            UploadResult(
                uploaded = uploaded,
                newConflicts = newConflicts,
                newRejected = newRejected,
                problem = stopProblem,
                lastUploadFailed = stopProblem != null || abort != null,
                abort = abort,
                changed = changed,
                calendarsReset = calendarsReset,
            )

        /** The first row in queue order that was not handled yet and is not held back by an unfinished partner. */
        private fun nextRow(): NextOps? {
            for (row in queue.nextOps().executeAsList()) {
                val key = listOf(row.object_id, row.local_version, row.etag, row.deleted)
                if (key in handled) continue
                if (waitsForPartner(row)) continue
                handled.add(key)
                return row
            }
            return null
        }

        // ---- pairs (7.6) ----

        /** True if the old object of an ordered pair must wait because the new one is not CLEAN yet. */
        private fun waitsForPartner(row: NextOps): Boolean {
            val partners = HashSet<String>()
            if (row.deleted) {
                // A calendar move leaves a tombstone under the UID of the new copy. A tombstone of the new series of a split (the undo
                // of a split) still carries RELATED-TO: its DELETE must not run before the restored old series was uploaded (AP-15 m2).
                partners.add(row.uid)
                partners.addAll(siblingUids(ObjectId(row.object_id)))
            } else if (row.etag != null) {
                partners.addAll(siblingUids(ObjectId(row.object_id)))
            }
            for (uid in partners) {
                val unfinished = objects.objectsByUid(uid).executeAsList().any { it.id != row.object_id && !it.deleted && it.state != ObjectState.CLEAN.name }
                if (unfinished) return true
            }
            return false
        }

        private fun siblingUids(id: ObjectId): Set<String> {
            val text = try {
                store.objectContent(id)
            } catch (_: ObjectContentUnavailableException) {
                null
            } ?: return emptySet()
            return try {
                IcsParser.parse(text).events
                    .flatMap { it.properties("RELATED-TO") }
                    .filter { it.paramValue("RELTYPE")?.trim().equals("SIBLING", ignoreCase = true) }
                    .map { it.text().trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()
            } catch (_: Exception) {
                emptySet()
            }
        }

        // ---- one row ----

        private suspend fun process(row: NextOps): Next {
            val obj = store.storedObject(ObjectId(row.object_id)) ?: return Next.Continue
            if (obj.state != ObjectState.PENDING) return Next.Continue
            return if (obj.deleted) processDelete(Item(row, obj.localVersion), obj.etag) else processPut(row)
        }

        // ---- PUT (7.5 step 3.1 to 3.5) ----

        private suspend fun processPut(row: NextOps): Next {
            // No readable local content (a missing file): nothing can be sent. Safe to skip uncounted: no request is made, the
            // rest of the queue is not blocked, and the next run reads the content again.
            val snapshot = readSnapshot(ObjectId(row.object_id)) ?: return Next.Continue
            val item = Item(row, snapshot.localVersion)
            // M4: before the PUT starts, so a delete during or after a lost answer knows the server may hold the object.
            objects.setObjectEverSent(row.object_id)
            val precondition = row.etag?.let { Precondition.IfMatch(it) } ?: Precondition.CreateOnly
            return when (val result = dav.put(row.href, snapshot.content, precondition, row.suppress_scheduling)) {
                is DavResult.Failed -> failure(item, result.failure)
                is DavResult.Ok -> when (val outcome = result.value) {
                    is PutOutcome.Stored -> {
                        val stored = outcome.etag
                        if (stored != null) confirm(item, stored, countUpload = true) else reloadAfterStore(item, snapshot)
                    }
                    PutOutcome.PreconditionFailed -> preconditionFailed(item, snapshot, precondition)
                    is PutOutcome.UidConflict -> uidConflict(item, outcome.existingHref)
                }
            }
        }

        /** 7.5 step 3.3: the new ETag is stored; the object becomes CLEAN only if nothing changed meanwhile. */
        private suspend fun confirm(item: Item, etag: String, countUpload: Boolean): Next {
            when (store.confirmUpload(item.id, item.version, etag)) {
                UploadConfirmation.APPLIED, UploadConfirmation.NOT_APPLIED -> if (countUpload) uploaded++
                // M4: the object is gone locally but the PUT created it at the server: delete it again with the ETag.
                UploadConfirmation.GONE -> return when (val result = dav.delete(item.row.href, etag)) {
                    is DavResult.Failed -> if (result.failure.endsRun()) Next.Abort(result.failure) else Next.Continue
                    is DavResult.Ok -> Next.Continue
                }
            }
            return Next.Continue
        }

        /**
         * `Stored(null)`: the server changed the data or sent no usable ETag; read it back (7.5 step 3.3).
         *
         * The server holds our data, but the object is only CLEAN together with the ETag of what is stored (an object without
         * one would send its next edit as a create and run into a 412). So a read-back without an object, without readable
         * text or without a usable ETag header (proxy suffix) is not accepted blindly: it counts one attempt, the retry then
         * meets the stored object with a 412 and [preconditionFailed] confirms it as soon as an ETag can be read. The fifth
         * attempt makes the object REJECTED with a notice, the queue behind it goes on.
         */
        private suspend fun reloadAfterStore(item: Item, snapshot: ObjectSnapshot): Next =
            dav.get(item.row.href).then(item) { fetched ->
                val server = fetched?.let { readServerText(it.ics, reader) }
                val etag = fetched?.etag
                if (fetched == null || server == null || etag == null) {
                    transientFailure(item, STATUS_UNREADABLE)
                } else {
                    val replaced = store.replaceFromServer(
                        item.id, server.uid, server.component, etag, server.text, ObjectDerived(), time.now(), ReplaceGuard.LocalVersion(snapshot.localVersion),
                    )
                    if (replaced) changed.add(item.id) else store.confirmUpload(item.id, item.version, etag)
                    uploaded++
                    Next.Continue
                }
            }

        /** 412 on a PUT (7.5 step 3.4). */
        private suspend fun preconditionFailed(item: Item, snapshot: ObjectSnapshot, precondition: Precondition): Next =
            dav.get(item.row.href).then(item) { fetched ->
                if (fetched == null) {
                    // The object is gone at the server. With If-Match that is a deletion of something we knew. A create that was
                    // refused with 412 and finds nothing is contradictory: counted, so that it is bounded and not a silent loop.
                    if (precondition is Precondition.IfMatch) {
                        conflict(item, ConflictKind.DELETED_ON_SERVER, null, null)
                    } else {
                        transientFailure(item, STATUS_UNREADABLE)
                    }
                } else {
                    val server = readServerText(fetched.ics, reader)
                    val etag = fetched.etag
                    when {
                        // Unreadable text: the conflict cannot be shown. Counted, so that it ends REJECTED, not in a silent loop.
                        server == null -> transientFailure(item, STATUS_UNREADABLE)
                        // M5: an earlier upload of ours arrived and its answer was lost, or the same change was made elsewhere.
                        etag != null && IcsEquivalence.sameContent(server.text, snapshot.content) -> confirm(item, etag, countUpload = false)
                        // The same content, but no usable ETag (proxy suffix): it is our own upload, no conflict. It cannot be
                        // confirmed without the ETag, so the attempt is counted (bounded) instead of a false conflict.
                        etag == null && IcsEquivalence.sameContent(server.text, snapshot.content) -> transientFailure(item, STATUS_UNREADABLE)
                        // A create that found our own earlier upload, changed by the server: ours counts, send it again with If-Match.
                        precondition is Precondition.CreateOnly && etag != null && server.uid == item.row.uid && adopted.add(item.row.object_id) ->
                            adoptEtag(item, etag)
                        else -> conflict(item, ConflictKind.MODIFIED_ON_SERVER, server.text, etag)
                    }
                }
            }

        /** 409 `no-uid-conflict` (7.5 step 3.5): the UID lives at another address of the calendar; use that address and its ETag. */
        private suspend fun uidConflict(item: Item, existingHref: String?): Next {
            if (existingHref == null || !adopted.add(item.row.object_id)) return reject(item, 409)
            val holder = objects.selectObjectByHref(item.row.calendar_id, existingHref).executeAsOneOrNull()
            if (holder != null && holder.id != item.row.object_id) return reject(item, 409)
            return dav.get(existingHref).then(item) { fetched ->
                val etag = fetched?.etag
                if (fetched == null || etag == null) {
                    // Nothing to switch to without the object and its ETag: counted, not a silent loop.
                    transientFailure(item, STATUS_UNREADABLE)
                } else {
                    store.transaction<Unit> {
                        val current = store.storedObject(item.id)
                        if (current != null && current.localVersion == item.version && current.state == ObjectState.PENDING && !current.deleted) {
                            objects.setObjectHref(existingHref, item.row.object_id)
                            objects.setObjectEtag(etag, item.row.object_id)
                        }
                    }
                    Next.Continue
                }
            }
        }

        private fun adoptEtag(item: Item, etag: String): Next {
            store.transaction<Unit> {
                val current = store.storedObject(item.id)
                if (current != null && current.localVersion == item.version && current.state == ObjectState.PENDING && !current.deleted) {
                    objects.setObjectEtag(etag, item.row.object_id)
                }
            }
            return Next.Continue
        }

        // ---- DELETE (7.5 step 3.6) ----

        private suspend fun processDelete(item: Item, etag: String?): Next {
            if (etag != null) return deleteWith(item, etag)
            // A tombstone without ETag: the PUT may have reached the server and its answer got lost (M4). Look first, with one
            // multiget of this href: it returns the ETag and the data in the same answer, so the UID that is checked and the ETag
            // that is sent belong to the same content (an edit by another device in between gives 412, never a lost version).
            val calendar = calendars.selectCalendarById(item.row.calendar_id).executeAsOneOrNull() ?: return Next.Continue
            return when (val result = dav.multiget(calendar.href, listOf(item.row.href))) {
                // This REPORT only reads. Its failures are no verdict on the write rights or on the object: only offline, 401 and
                // the like end the run; everything else counts one attempt (bounded by MAX_UPLOAD_ATTEMPTS, then REJECTED with
                // a notice). A 404 only removes the tombstone when the calendar is confirmed gone (see calendarConfirmedGone).
                is DavResult.Failed -> {
                    val gone = calendarConfirmedGone(calendar.id)
                    // The first 404 is only counted, like a calendar missing from the list: the next run removes the tombstone if
                    // the calendar is still not listed (when it is the only one, the list phase never counts it missing itself),
                    // and a calendar that is listed again is reset by the upsert, so a transient 404 does no harm.
                    if (result.failure == RemoteFailure.NotFound && !gone) calendars.incrementMissingCount(calendar.id)
                    readFailure(item, result.failure, gone)
                }
                is DavResult.Ok -> when (val entry = result.value.firstOrNull()) {
                    is MultigetEntry.Found -> deleteIfOurs(item, entry.value)
                    // Same meaning as a 404 on the GET: the server has nothing of ours under this address.
                    is MultigetEntry.NotFound -> removeTombstone(item)
                    // No answer for the href, or this object alone cannot be read: nothing is known, so the tombstone is neither
                    // dropped nor deleted blindly. The attempt is counted: the fifth makes the object REJECTED with a notice.
                    is MultigetEntry.Unknown, is MultigetEntry.Failed, null -> transientFailure(item, STATUS_UNREADABLE)
                }
            }
        }

        private suspend fun deleteIfOurs(item: Item, fetched: FetchedObject): Next {
            // The text cannot be parsed or carries no UID: nothing is known about what is there. The tombstone is neither dropped
            // (the event could come back) nor deleted on a guess. The attempt is counted: the fifth makes the object REJECTED.
            val server = readServerText(fetched.ics, reader)?.takeIf { it.uid.isNotEmpty() }
                ?: return transientFailure(item, STATUS_UNREADABLE)
            // Someone else's object under this address: nothing of ours to delete.
            if (server.uid != item.row.uid) return removeTombstone(item)
            // Ours, but no usable ETag (proxy suffix): never drop the tombstone silently, the event would come back. Bounded retry.
            val serverEtag = fetched.etag ?: return transientFailure(item, STATUS_UNREADABLE)
            return deleteWith(item, serverEtag)
        }

        private suspend fun deleteWith(item: Item, etag: String): Next =
            when (val result = dav.delete(item.row.href, etag)) {
                is DavResult.Failed -> failure(item, result.failure)
                is DavResult.Ok -> when (result.value) {
                    DeleteOutcome.Deleted, DeleteOutcome.NotFound -> removeTombstone(item)
                    // The object changed. Read it back; this GET only reads, so its failures are handled like those of the multiget.
                    DeleteOutcome.PreconditionFailed -> when (val read = dav.get(item.row.href)) {
                        is DavResult.Failed -> readFailure(item, read.failure, gone = true)
                        is DavResult.Ok -> {
                            val fetched = read.value
                            val server = fetched?.let { readServerText(it.ics, reader) }
                            when {
                                fetched == null -> removeTombstone(item)
                                // Unreadable text: the conflict cannot be shown. Counted, so that it ends REJECTED, not in a silent loop.
                                server == null -> transientFailure(item, STATUS_UNREADABLE)
                                else -> conflict(item, ConflictKind.MODIFIED_ON_SERVER, server.text, fetched.etag)
                            }
                        }
                    }
                }
            }

        /**
         * A failure of a request that only reads (REPORT or GET before or after a DELETE, GET after a PUT). Only failures that
         * end the run abort it; Forbidden, Rejected, ServerError and Protocol are no verdict on the write rights or on the
         * object and count one attempt. NotFound ([gone] true: what was asked for is certainly gone) removes the tombstone
         * of a delete, otherwise it counts like any other failure, so that nothing is ever removed on a guess.
         */
        private fun readFailure(item: Item, failure: RemoteFailure, gone: Boolean): Next =
            when {
                failure == RemoteFailure.NotFound -> if (gone) removeTombstone(item) else transientFailure(item, 404)
                failure.endsRun() -> Next.Abort(failure)
                failure is RemoteFailure.ServerError -> transientFailure(item, failure.status)
                failure is RemoteFailure.Rejected -> transientFailure(item, failure.status)
                failure == RemoteFailure.Forbidden -> transientFailure(item, 403)
                else -> transientFailure(item, STATUS_UNREADABLE)
            }

        /**
         * A 404 on the REPORT of a calendar says the collection is gone. The calendar-list phase removes a calendar only after
         * it was missing from plausible listings (M7), so while nothing counted it missing (missing_count 0) a single 404 is no
         * proof and the tombstone is kept, but the 404 is counted (see processDelete). Once the calendar is counted missing or
         * already removed locally, nothing is left to delete.
         */
        private fun calendarConfirmedGone(calendarId: Long): Boolean =
            (calendars.selectCalendarById(calendarId).executeAsOneOrNull()?.missing_count ?: 1L) >= 1L

        private fun removeTombstone(item: Item): Next {
            if (store.confirmDelete(item.id, item.version)) {
                uploaded++
                changed.add(item.id)
            }
            return Next.Continue
        }

        // ---- conflicts and failures ----

        /** A conflict found during the upload (7.7); the calendar gets a full comparison (7.5 step 3.4). */
        private fun conflict(item: Item, kind: ConflictKind, serverText: String?, serverEtag: String?): Next {
            val saved = store.saveConflict(item.id, kind, serverText, serverEtag, time.now(), onlyIfLocalVersion = item.version)
            if (saved) {
                newConflicts++
                calendars.updateCalendarForceFullSync(true, item.row.calendar_id)
            }
            return Next.Continue
        }

        /**
         * The read-back (GET) after a PUT only reads: a document problem of this one object (too large, bad encoding,
         * truncated), a 403 or any other error is no verdict on the write rights or on the object. It counts one attempt like a
         * 500 (the fifth makes the object REJECTED with a notice, the queue behind it goes on); only failures that end the run
         * (offline, 401, 429, 503, certificate) abort it. See [readFailure].
         */
        private suspend inline fun <T> DavResult<T>.then(item: Item, onOk: (T) -> Next): Next =
            when (this) {
                is DavResult.Ok -> onOk(value)
                is DavResult.Failed -> readFailure(item, failure, gone = false)
            }

        private suspend fun failure(item: Item, failure: RemoteFailure): Next =
            when (failure) {
                RemoteFailure.AuthInvalid, RemoteFailure.Unreachable, RemoteFailure.Certificate, is RemoteFailure.Throttled, is RemoteFailure.Protocol ->
                    Next.Abort(failure)
                is RemoteFailure.ServerError -> if (failure.status == 503) Next.Abort(failure) else transientFailure(item, failure.status)
                // The quota is full: this is no fault of the object, nothing is counted (7.8).
                RemoteFailure.InsufficientStorage -> Next.Stop(SyncProblem.STORAGE_FULL)
                is RemoteFailure.Rejected -> reject(item, failure.status)
                RemoteFailure.Forbidden -> forbidden(item)
                RemoteFailure.NotFound, RemoteFailure.InvalidSyncToken -> transientFailure(item, 404)
            }

        /** 500, 502, 504: one attempt more; the fifth makes the object REJECTED, before that the phase ends with the order kept. */
        private fun transientFailure(item: Item, status: Int): Next {
            val attempts = item.row.attempts.toInt() + 1
            queue.recordOpFailure("SERVER_ERROR", item.row.object_id, item.version)
            return if (attempts >= SyncPolicy.MAX_UPLOAD_ATTEMPTS) reject(item, status) else Next.Stop(SyncProblem.SERVER_ERROR)
        }

        /** 403 (7.5 step 3.7): without write access the changes are given up as for a revoked right, otherwise the object is rejected. */
        private suspend fun forbidden(item: Item): Next {
            val calendar = calendars.selectCalendarById(item.row.calendar_id).executeAsOneOrNull() ?: return reject(item, 403)
            val rights = when (val result = dav.calendarRights(calendar.href)) {
                is DavResult.Ok -> result.value
                is DavResult.Failed -> return if (result.failure.endsRun()) Next.Abort(result.failure) else reject(item, 403)
            }
            val needed = when {
                item.row.deleted -> rights.canDelete
                item.row.etag == null -> rights.canCreate
                else -> rights.canModify
            }
            if (needed) return reject(item, 403)
            calendars.updateCalendarRights(rights.canCreate, rights.canModify, rights.canDelete, calendar.id)
            if (WriteRevocation.drop(store, time, calendar.id, calendar.display_name, rights, changed) > 0) calendarsReset++
            return Next.Continue
        }

        /** M6: the object is REJECTED (only if it still has the version that was sent), a notice tells the user, the rest goes on. */
        private fun reject(item: Item, status: Int): Next {
            val applied = store.transaction {
                val marked = objects.markObjectRejectedIfVersion(status.toLong(), item.row.object_id, item.version).value > 0
                if (marked) {
                    val title = store.storedObject(item.id)?.derived?.summary
                    val calendarName = calendars.selectCalendarById(item.row.calendar_id).executeAsOneOrNull()?.display_name
                    store.database.noticeQueries.insertNotice(NoticeKind.OBJECT_REJECTED.name, calendarName, title, 1, time.now().toEpochMilli())
                }
                marked
            }
            if (applied) newRejected++
            return Next.Continue
        }

        private fun readSnapshot(id: ObjectId): ObjectSnapshot? =
            try {
                store.objectSnapshot(id)
            } catch (_: ObjectContentUnavailableException) {
                null
            }
    }
}
