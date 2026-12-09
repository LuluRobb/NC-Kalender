package de.lulurobb.nckalender.core.sync

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import de.lulurobb.nckalender.core.reminder.ReminderRefresher
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant

/**
 * A change the server refused for good (M6, SY-10, 7.7): what the sync details list, with the title, the calendar and the
 * status of the refusal. [toString] hides the title (SE-02).
 *
 * @property status the HTTP status of the refusal, null if unknown.
 * @property knownToServer the object has an ETag, so the server has a version of it.
 */
data class RejectedSummary(
    val objectId: ObjectId,
    val calendarId: CalendarId,
    val calendarName: String,
    val title: String,
    val status: Int?,
    val knownToServer: Boolean,
    val updatedAt: Instant,
) {
    override fun toString(): String = "RejectedSummary(object=${objectId.value}, status=$status)"
}

/**
 * The sync details' actions for rejected objects (SY-10, 7.7): "try again" and "take the server version". Both only
 * change the database and ask for a run (offline first, SY-03).
 *
 * Editing a rejected object also puts it back into the queue (`LocalStore.applyLocalEdit`, 7.6), and deleting it follows the
 * normal delete rules.
 */
class RejectedObjectService(
    private val store: LocalStore,
    private val reminders: ReminderRefresher,
    private val scheduler: SyncScheduler,
    private val time: TimeSource,
) {
    private val database get() = store.database

    /** The rejected objects, oldest first, as a flow. */
    fun observeRejected(): Flow<List<RejectedSummary>> =
        database.calendarObjectQueries.selectRejectedObjects().asFlow().mapToList(store.ioDispatcher)
            .map { rows ->
                rows.map {
                    RejectedSummary(
                        ObjectId(it.id), CalendarId(it.calendar_id), it.calendar_name, it.summary.orEmpty(),
                        it.reject_status?.toInt(), it.etag != null, Instant.ofEpochMilli(it.updated_at),
                    )
                }
            }
            .distinctUntilChanged()

    /**
     * "Try again": the object is PENDING again, its attempts start at 0 and its queue row moves to the end (7.7). Returns false
     * if the object is not rejected (any more).
     */
    suspend fun retry(id: ObjectId): Boolean =
        withContext(store.ioDispatcher) {
            val done = store.transaction {
                val row = database.calendarObjectQueries.selectObjectById(id.value).executeAsOneOrNull()
                if (row == null || row.state != ObjectState.REJECTED.name) {
                    false
                } else {
                    val op = database.pendingOpQueries.selectOpOfObject(id.value).executeAsOneOrNull()?.op
                        ?: if (row.deleted) QueueOp.DELETE.name else QueueOp.PUT.name
                    database.calendarObjectQueries.setObjectState(ObjectState.PENDING.name, id.value)
                    database.pendingOpQueries.deleteOpOfObject(id.value)
                    database.pendingOpQueries.insertOp(id.value, op, time.now().toEpochMilli())
                    true
                }
            }
            if (done) scheduler.requestSoon(SyncTrigger.LOCAL_CHANGE)
            done
        }

    /**
     * "Take the server version": with an ETag the object goes back to the server's side and the calendar gets a full comparison
     * that fetches the server version (the local text stays until then); without an ETag (the server never accepted it) the
     * object is removed locally. Returns false if the object is not rejected (any more).
     */
    suspend fun takeServerVersion(id: ObjectId): Boolean =
        withContext(store.ioDispatcher) {
            val done = store.transaction {
                val row = database.calendarObjectQueries.selectObjectById(id.value).executeAsOneOrNull()
                if (row == null || row.state != ObjectState.REJECTED.name) {
                    false
                } else if (row.etag == null) {
                    store.removeObject(id)
                } else {
                    store.resetToServer(id)
                    database.calendarQueries.updateCalendarForceFullSync(true, row.calendar_id)
                    true
                }
            }
            if (done) {
                reminders.objectsChanged(listOf(id))
                scheduler.requestSoon(SyncTrigger.LOCAL_CHANGE)
            }
            done
        }
}
