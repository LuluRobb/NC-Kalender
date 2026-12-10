package de.lulurobb.nckalender.core.sync

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import de.lulurobb.nckalender.core.reminder.ReminderRefresher
import de.lulurobb.nckalender.core.store.ConflictKind
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectContentUnavailableException
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.core.store.ReplaceGuard
import de.lulurobb.nckalender.core.store.toConflictKind
import de.lulurobb.nckalender.core.store.toQueueOp
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.model.event.ConflictView
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * An open conflict as the list shows it (SY-08, 7.7). The title is the one of the local version (empty if it has none).
 * [toString] hides the title (SE-02).
 */
data class ConflictSummary(
    val objectId: ObjectId,
    val calendarId: CalendarId,
    val calendarName: String,
    val title: String,
    val kind: ConflictKind,
    val localOp: QueueOp,
    val detectedAt: Instant,
) {
    override fun toString(): String = "ConflictSummary(object=${objectId.value}, kind=$kind, localOp=$localOp)"
}

/**
 * Conflicts between a waiting local change and the server (SY-08, 7.7): the list, both versions for the dialog, and the
 * user's choice. Everything works on the local database; a choice that has to reach the server asks the scheduler for a run.
 *
 * The automatic resolution when both sides become equal is not here: the download ([ObjectApplier]) and the upload
 * ([QueueUploader]) do it where they meet a server version (7.7, M5).
 *
 * | kind | [ConflictChoice.KEEP_MINE] | [ConflictChoice.TAKE_SERVER] |
 * |---|---|---|
 * | MODIFIED_ON_SERVER | PENDING again with the server's ETag, the next PUT or DELETE overwrites the server version | the server text replaces ours, CLEAN |
 * | DELETED_ON_SERVER | PENDING with no ETag, the next PUT creates it again (a local delete: both agree, the object is removed) | the object is removed locally |
 */
class ConflictService(
    private val store: LocalStore,
    private val reader: EventReader,
    private val reminders: ReminderRefresher,
    private val scheduler: SyncScheduler,
    private val time: TimeSource,
) {
    private val database get() = store.database

    /** The open conflicts, oldest first, as a flow (a conflict that is solved leaves the list). */
    fun observeConflicts(): Flow<List<ConflictSummary>> =
        database.conflictQueries.selectConflicts().asFlow().mapToList(store.ioDispatcher)
            .map { rows ->
                rows.map {
                    ConflictSummary(
                        objectId = ObjectId(it.object_id),
                        calendarId = CalendarId(it.calendar_id),
                        calendarName = it.calendar_name,
                        title = it.summary.orEmpty(),
                        kind = it.kind.toConflictKind(),
                        localOp = it.local_op.toQueueOp(),
                        detectedAt = Instant.ofEpochMilli(it.detected_at),
                    )
                }
            }
            .distinctUntilChanged()

    /** The open conflicts, read once. */
    suspend fun conflicts(): List<ConflictSummary> = withContext(store.ioDispatcher) { observeOnce() }

    private fun observeOnce(): List<ConflictSummary> =
        database.conflictQueries.selectConflicts().executeAsList().map {
            ConflictSummary(
                ObjectId(it.object_id), CalendarId(it.calendar_id), it.calendar_name, it.summary.orEmpty(),
                it.kind.toConflictKind(), it.local_op.toQueueOp(), Instant.ofEpochMilli(it.detected_at),
            )
        }

    /**
     * Both versions for the dialog (3.5): [ConflictView.mine] is null if the own change was a deletion, [ConflictView.server]
     * is null if the object was deleted on the server. Null if the object has no open conflict. A version whose text cannot
     * be read is null, too.
     */
    suspend fun view(objectId: ObjectId): ConflictView? =
        withContext(store.ioDispatcher) {
            val snapshot = store.transaction {
                val conflict = store.conflict(objectId)
                val obj = store.storedObject(objectId)
                val calendar = obj?.let { store.calendar(it.calendarId) }
                if (conflict == null || obj == null || calendar == null) {
                    null
                } else {
                    val mine = if (conflict.localOp == QueueOp.DELETE) null else readOrNull { store.objectContent(objectId) }
                    val server = if (conflict.kind == ConflictKind.DELETED_ON_SERVER) null else readOrNull { store.conflictServerContent(objectId) }
                    Triple(calendar, mine, server)
                }
            } ?: return@withContext null
            val (calendar, mine, server) = snapshot
            ConflictView(objectId, mine?.let { detail(objectId, it, calendar) }, server?.let { detail(objectId, it, calendar) })
        }

    /**
     * Applies the user's [choice] (7.7). Returns false if the object has no open conflict (solved meanwhile). A choice that
     * keeps a local change asks the scheduler for a run; the reminder planning is told about changed objects.
     */
    suspend fun resolve(objectId: ObjectId, choice: ConflictChoice): Boolean =
        withContext(store.ioDispatcher) {
            val done = when (choice) {
                ConflictChoice.KEEP_MINE -> store.resolveKeepMine(objectId, time.now())
                ConflictChoice.TAKE_SERVER -> takeServer(objectId)
            }
            if (done) {
                reminders.objectsChanged(listOf(objectId))
                if (choice == ConflictChoice.KEEP_MINE) scheduler.requestSoon(SyncTrigger.LOCAL_CHANGE)
            }
            done
        }

    private fun takeServer(id: ObjectId): Boolean =
        store.transaction {
            val conflict = store.conflict(id)
            if (conflict == null) {
                false
            } else if (conflict.kind == ConflictKind.DELETED_ON_SERVER) {
                store.removeObject(id)
            } else {
                val text = readOrNull { store.conflictServerContent(id) }
                val server = text?.let { readServerText(it.toByteArray(Charsets.UTF_8), reader) }
                if (text == null || server == null) {
                    false
                } else {
                    store.replaceFromServer(id, server.uid, server.component, conflict.serverEtag, server.text, ObjectDerived(), time.now(), ReplaceGuard.Unconditional)
                }
            }
        }

    // ---- reading a version ----

    /** The detail of the object's first occurrence in [text] (the master for a series), with the rights of [calendar]. */
    private fun detail(id: ObjectId, text: String, calendar: CalendarInfo): EventDetail? =
        try {
            val zone = time.zone()
            val parsed = reader.parse(IcsParser.parse(text), zone)
            val start = parsed?.masterStart
            if (parsed == null || start == null) {
                null
            } else {
                val approx = approximate(start)
                val window = TimeWindow(approx.minusSeconds(2 * DAY), approx.plusSeconds(3 * DAY))
                val first = reader.occurrences(parsed, window, zone).occurrences.minByOrNull { startOf(it.time, zone) }
                if (first == null) {
                    null
                } else {
                    val addresses = database.accountQueries.selectAccount().executeAsOneOrNull()?.user_addresses.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
                    reader.content(parsed, first.source, first.time, zone, addresses)
                        .toDetail(OccurrenceRef(id, first.recurrenceKey), calendar.id, calendar.rights.canModify, calendar.rights.canDelete, hasConflict = true)
                }
            }
        } catch (_: Exception) {
            null
        }

    private fun startOf(time: EventTime, zone: ZoneId): Instant =
        when (time) {
            is EventTime.AllDay -> time.start.atStartOfDay(zone).toInstant()
            is EventTime.Timed -> time.start
        }

    /** The start as if its local time were UTC: off by at most 14 hours, enough to bound a search window. */
    private fun approximate(value: IcsDateTime): Instant =
        when (value) {
            is IcsDateTime.Date -> value.date.atStartOfDay(ZoneOffset.UTC).toInstant()
            is IcsDateTime.Floating -> value.dateTime.toInstant(ZoneOffset.UTC)
            is IcsDateTime.Utc -> value.instant
            is IcsDateTime.Zoned -> value.dateTime.toInstant(ZoneOffset.UTC)
        }

    private inline fun readOrNull(block: () -> String?): String? =
        try {
            block()
        } catch (_: ObjectContentUnavailableException) {
            null
        }

    private companion object {
        const val DAY = 86_400L
    }
}
