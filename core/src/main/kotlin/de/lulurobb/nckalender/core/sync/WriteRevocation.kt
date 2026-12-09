package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.remote.dav.RemoteRights
import de.lulurobb.nckalender.store.db.Calendar

/**
 * Write access was taken away from a calendar (7.5 step 2, step 3.7, 14.1 Nr. 4, TE-14). Used by the calendar list (rights
 * changed on the server) and by the upload (a 403 and the rights say "read only").
 */
internal object WriteRevocation {

    /** True if a right the calendar had is gone. */
    fun lost(old: Calendar, now: RemoteRights): Boolean =
        (old.can_create && !now.canCreate) || (old.can_modify && !now.canModify) || (old.can_delete && !now.canDelete)

    /**
     * Gives up the waiting changes of the calendar that need a right [now] does not give: a new object needs create, an edited
     * one modify, a tombstone delete. An object the server knows (it has an ETag) goes back to the server version, the next
     * full comparison fetches it (`force_full_sync`); a new object the server never confirmed is kept and becomes REJECTED (it
     * stays visible, the user can retry later or delete it, M1). One notice [NoticeKind.WRITE_REVOKED] with the number. Blocked objects
     * (conflict, rejected) are left as they are. Returns the number of objects given up; ids of changed objects are added to [changed].
     */
    fun drop(store: LocalStore, time: TimeSource, calendarId: Long, name: String, now: RemoteRights, changed: MutableCollection<ObjectId>): Int {
        val objects = store.database.calendarObjectQueries
        var count = 0
        store.transaction<Unit> {
            for (waiting in objects.selectUnsyncedObjectsOfCalendar(calendarId).executeAsList()) {
                val allowed = when {
                    waiting.deleted -> now.canDelete
                    waiting.etag == null -> now.canCreate
                    else -> now.canModify
                }
                if (allowed) continue
                val id = ObjectId(waiting.id)
                if (waiting.etag != null) {
                    store.resetToServer(id)
                    changed.add(id)
                } else if (waiting.deleted) {
                    // A tombstone of an object the server never confirmed: the delete stands, nothing is left to send.
                    store.removeObject(id)
                    changed.add(id)
                } else if (waiting.state == ObjectState.PENDING.name) {
                    // A never confirmed new object is kept and shown as rejected: the user can try again later or delete it.
                    val version = store.storedObject(id)?.localVersion ?: continue
                    objects.markObjectRejectedIfVersion(403L, id.value, version)
                } else {
                    continue
                }
                count++
            }
            if (count > 0) {
                store.database.calendarQueries.updateCalendarForceFullSync(true, calendarId)
                store.database.noticeQueries.insertNotice(NoticeKind.WRITE_REVOKED.name, name, null, count.toLong(), time.now().toEpochMilli())
            }
        }
        return count
    }
}
