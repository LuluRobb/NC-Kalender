package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.occurrence.componentOf
import de.lulurobb.nckalender.core.store.ConflictKind
import de.lulurobb.nckalender.core.store.ObjectContentUnavailableException
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.core.store.ReplaceGuard
import de.lulurobb.nckalender.core.store.toObjectState
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.text.IcsEquivalence
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.remote.dav.FetchedObject
import de.lulurobb.nckalender.store.db.SelectObjectByHref
import java.time.Instant
import java.time.LocalDate

/** What applying downloads did (collected over one calendar or one run). */
internal class ApplyTally {
    /** Objects whose text or existence changed: the reminder planning is told (8.9). */
    val changed = LinkedHashSet<ObjectId>()
    var written = 0
    var newConflicts = 0

    /** Downloaded objects that are no iCalendar text at all; they are not stored. */
    var unreadable = 0

    /** `href` and ETag of each unreadable object, to tell the user once per version (M5). */
    val unreadableKeys = ArrayList<String>()

    /** ER-08: true when created, changed and deleted events are to be captured in [detected] (a calendar with notifications on, a real delta). */
    var captureChanges = false

    /** ER-08: the events the download created, changed or deleted (only VEVENT, only while [captureChanges]). */
    internal val detected = ArrayList<DetectedChange>()
}

/**
 * Applies one downloaded object or one deletion reported by the server to the local state (7.5 step 4.4 and 4.5, 7.7).
 * Every call is one transaction that reads the local state again, so a local edit made while the download ran is never
 * overwritten: the state decides (SY-03, SY-08).
 *
 * | local state | server sends a version | server reports a deletion |
 * |---|---|---|
 * | none | stored as CLEAN | nothing |
 * | CLEAN | replaced (unless the ETag is the known one: echo of an own upload) | removed |
 * | PENDING PUT | same content: CLEAN (M5); else conflict MODIFIED_ON_SERVER | with ETag: conflict DELETED_ON_SERVER; never confirmed: nothing |
 * | PENDING DELETE | conflict MODIFIED_ON_SERVER (local operation DELETE) | removed (both sides agree) |
 * | REJECTED | same content: CLEAN; else conflict MODIFIED_ON_SERVER | with ETag: conflict DELETED_ON_SERVER; else nothing |
 * | CONFLICT | server version updated; same content: resolved | kind becomes DELETED_ON_SERVER (a local DELETE: removed) |
 *
 * The text that is stored is the one the writer of `:ical` produces from the parsed bytes (unchanged lines stay byte
 * identical, repaired lines are rewritten, 6.2).
 */
internal class ObjectApplier(
    private val store: LocalStore,
    private val reader: EventReader,
    private val time: TimeSource,
) {
    private val objects get() = store.database.calendarObjectQueries

    fun applyFetched(calendarId: CalendarId, fetched: FetchedObject, tally: ApplyTally) {
        val server = readServerText(fetched.ics, reader)
        if (server == null) {
            tally.unreadable++
            tally.unreadableKeys.add(fetched.href + "\u0000" + fetched.etag)
            return
        }
        val text = server.text
        val uid = server.uid
        val component = server.component
        val etag = fetched.etag
        val now = time.now()
        store.transaction<Unit> {
            val row = objects.selectObjectByHref(calendarId.value, fetched.href).executeAsOneOrNull()
            if (row == null) {
                val id = store.insertServerObject(calendarId, fetched.href, uid, component, etag, text, ObjectDerived(), now)
                tally.written++
                tally.changed.add(id)
                detect(id, uid, component, ChangeKind.CREATED, tally)
            } else if (row.etag == null || row.etag != etag) {
                applyToExisting(row, uid, component, etag, text, tally)
            }
            // The ETag is the known one: the server did not change since we stored or uploaded it (echo, 7.5 step 4.4).
        }
    }

    private fun applyToExisting(
        row: SelectObjectByHref,
        uid: String,
        component: ComponentType,
        etag: String?,
        text: String,
        tally: ApplyTally,
    ) {
        val id = ObjectId(row.id)
        val state = row.state.toObjectState()
        val now = time.now()
        val sameContent = { localText(id)?.let { IcsEquivalence.sameContent(it, text) } ?: false }
        fun replace(guard: ReplaceGuard): Boolean {
            val written = store.replaceFromServer(id, uid, component, etag, text, ObjectDerived(), now, guard)
            if (written) {
                tally.written++
                tally.changed.add(id)
                detect(id, uid, component, ChangeKind.CHANGED, tally)
            }
            return written
        }
        fun conflict() {
            val saved = store.saveConflict(id, ConflictKind.MODIFIED_ON_SERVER, text, etag, now, onlyIfLocalVersion = if (state == ObjectState.CONFLICT) null else row.local_version)
            if (saved && state != ObjectState.CONFLICT) tally.newConflicts++
        }
        when {
            state == ObjectState.CLEAN -> replace(ReplaceGuard.CleanOnly)
            // M6: a tombstone is a delete the user wants; a touched server version never undoes it, whatever the content.
            row.deleted -> conflict()
            state == ObjectState.PENDING ->
                when {
                    sameContent() -> replace(ReplaceGuard.LocalVersion(row.local_version))
                    // m18: our own earlier upload (lost answer), changed at the server since: take its ETag, our version counts.
                    row.etag == null && row.ever_sent && row.uid == uid -> objects.setObjectEtag(etag, row.id)
                    else -> conflict()
                }
            state == ObjectState.CONFLICT || state == ObjectState.REJECTED ->
                if (sameContent()) replace(ReplaceGuard.Unconditional) else conflict()
        }
    }

    /** The server says the object at [href] is gone (sync-collection 404, an address that is missing in the full list, or 404 in a multiget). */
    fun applyDeleted(calendarId: CalendarId, href: String, tally: ApplyTally) {
        val now = time.now()
        store.transaction<Unit> {
            val row = objects.selectObjectByHref(calendarId.value, href).executeAsOneOrNull() ?: return@transaction
            val id = ObjectId(row.id)
            when (row.state.toObjectState()) {
                ObjectState.CLEAN -> removeNoting(id, row.uid, row.component, tally)
                ObjectState.PENDING ->
                    when {
                        row.deleted -> remove(id, tally)
                        row.etag != null -> deletedConflict(id, row.local_version, now, tally)
                        // Never confirmed by the server: nothing to say about its deletion.
                    }
                ObjectState.REJECTED ->
                    when {
                        // M6: a rejected delete is simply done when the server agrees.
                        row.deleted -> remove(id, tally)
                        row.etag != null -> deletedConflict(id, row.local_version, now, tally)
                    }
                ObjectState.CONFLICT -> {
                    val known = store.conflict(id)
                    if (known?.localOp == QueueOp.DELETE) remove(id, tally) else store.saveConflict(id, ConflictKind.DELETED_ON_SERVER, null, null, now)
                }
            }
        }
    }

    /** A deletion by the server: the title and time are read first, the row is gone afterwards (ER-08). */
    private fun removeNoting(id: ObjectId, uid: String, component: String, tally: ApplyTally) {
        val gone = if (tally.captureChanges && component == ComponentType.VEVENT.name) snapshot(id, uid, ChangeKind.DELETED) else null
        if (store.removeObject(id)) {
            tally.changed.add(id)
            if (gone != null) tally.detected.add(gone)
        }
    }

    /** ER-08: notes an event the server created or changed; the derived columns and occurrences are written already (the store listener runs in the same transaction). */
    private fun detect(id: ObjectId, uid: String, component: ComponentType, kind: ChangeKind, tally: ApplyTally) {
        if (!tally.captureChanges || component != ComponentType.VEVENT) return
        tally.detected.add(snapshot(id, uid, kind))
    }

    private fun snapshot(id: ObjectId, uid: String, kind: ChangeKind): DetectedChange {
        val title = objects.selectObjectById(id.value).executeAsOneOrNull()?.summary.orEmpty()
        val rows = store.database.occurrenceQueries.selectOccurrencesOfObject(id.value).executeAsList()
        val now = time.now().toEpochMilli()
        val pick = rows.firstOrNull { it.end_utc >= now } ?: rows.firstOrNull()
        val eventTime = pick?.let {
            if (it.all_day) {
                EventTime.AllDay(LocalDate.ofEpochDay(it.start_day), LocalDate.ofEpochDay(it.end_day))
            } else {
                EventTime.Timed(Instant.ofEpochMilli(it.start_utc), Instant.ofEpochMilli(it.end_utc), it.zone_id)
            }
        }
        return DetectedChange(id, uid, kind, title, eventTime, pick?.recurrence_key.orEmpty())
    }

    private fun remove(id: ObjectId, tally: ApplyTally) {
        if (store.removeObject(id)) tally.changed.add(id)
    }

    private fun deletedConflict(id: ObjectId, localVersion: Long, now: Instant, tally: ApplyTally) {
        if (store.saveConflict(id, ConflictKind.DELETED_ON_SERVER, null, null, now, onlyIfLocalVersion = localVersion)) tally.newConflicts++
    }

    private fun localText(id: ObjectId): String? =
        try {
            store.objectContent(id)
        } catch (_: ObjectContentUnavailableException) {
            null
        }
}

/** A server version read from bytes: the text the store keeps (what the `:ical` writer produces), its UID and main component. */
internal class ServerText(val text: String, val uid: String, val component: ComponentType)

/** Parses downloaded [bytes]; null if they are no iCalendar text at all. Never throws for content problems. */
internal fun readServerText(bytes: ByteArray, reader: EventReader): ServerText? =
    try {
        val document = IcsParser.parse(bytes)
        ServerText(IcsWriter.write(document), reader.uids(document).firstOrNull().orEmpty(), componentOf(document))
    } catch (_: Exception) {
        null
    }
