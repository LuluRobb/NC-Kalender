package de.lulurobb.nckalender.core.store

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.ObjectId
import java.time.Instant

/** State of a calendar object (5.5). The database stores the name. */
enum class ObjectState { CLEAN, PENDING, CONFLICT, REJECTED }

/** Operation waiting in the queue (SY-04, 7.6). */
enum class QueueOp { PUT, DELETE }

/** Kind of a conflict (SY-08, 7.7). */
enum class ConflictKind { MODIFIED_ON_SERVER, DELETED_ON_SERVER }

/**
 * Columns of `calendar_object` that are derived from the raw text (5.1) and used by list queries. The caller
 * fills them from the parsed text (`:ical`); this module never parses iCalendar.
 *
 * @property firstStartUtc epoch milliseconds, null if unknown.
 * @property lastEndUtc epoch milliseconds, null = endless series.
 */
class ObjectDerived(
    val summary: String? = null,
    val location: String? = null,
    val description: String? = null,
    val isRecurring: Boolean = false,
    val isInvitation: Boolean = false,
    val firstStartUtc: Long? = null,
    val lastEndUtc: Long? = null,
) {
    fun copy(
        summary: String? = this.summary,
        location: String? = this.location,
        description: String? = this.description,
        isRecurring: Boolean = this.isRecurring,
        isInvitation: Boolean = this.isInvitation,
        firstStartUtc: Long? = this.firstStartUtc,
        lastEndUtc: Long? = this.lastEndUtc,
    ): ObjectDerived = ObjectDerived(summary, location, description, isRecurring, isInvitation, firstStartUtc, lastEndUtc)

    override fun equals(other: Any?): Boolean =
        other is ObjectDerived && summary == other.summary && location == other.location &&
            description == other.description && isRecurring == other.isRecurring &&
            isInvitation == other.isInvitation && firstStartUtc == other.firstStartUtc && lastEndUtc == other.lastEndUtc

    override fun hashCode(): Int =
        listOf(summary, location, description, isRecurring, isInvitation, firstStartUtc, lastEndUtc).hashCode()

    /** Hides the event content (SE-02). */
    override fun toString(): String = "ObjectDerived(recurring=$isRecurring, invitation=$isInvitation)"
}

/**
 * A calendar object without its raw text (read it with [LocalStore.objectContent]). [toString] shows only the
 * id and the state: the href holds the user name and the derived columns hold event content (SE-02).
 *
 * @property localVersion +1 per local edit, guards uploads against concurrent edits (7.5).
 * @property rejectStatus HTTP status of the final rejection (M6), only in state [ObjectState.REJECTED].
 * @property largeContent the raw text lives in a file (over 1 MB, 5.2).
 */
class StoredObject(
    val id: ObjectId,
    val calendarId: CalendarId,
    val href: String,
    val uid: String,
    val component: ComponentType,
    val etag: String?,
    val state: ObjectState,
    val deleted: Boolean,
    val everSent: Boolean,
    val localVersion: Long,
    val rejectStatus: Int?,
    val derived: ObjectDerived,
    val suppressScheduling: Boolean,
    val updatedAt: Instant,
    val largeContent: Boolean,
) {
    override fun toString(): String = "StoredObject(id=${id.value}, state=$state, deleted=$deleted)"
}

/**
 * Where a local change puts the queue row of an object (SY-04, 7.6). The caller chooses:
 *
 * - [KEEP]: an existing row keeps its place, an object without a row is appended. For ordinary edits and deletes.
 * - [END]: an existing row is removed and appended again. For the second object of an ordered pair (series split,
 *   calendar move): write the new object first, then the old one with [END], so the new one always uploads first.
 *
 * A REJECTED object always gets a fresh row at the end (new attempt).
 */
enum class QueuePosition { KEEP, END }

/** Result of [LocalStore.applyLocalEdit]. */
enum class LocalEditResult {
    /** The edit was stored and queued. */
    WRITTEN,

    /** No such object. */
    NOT_FOUND,

    /** The object is a tombstone (deleted locally); nothing was written. */
    TOMBSTONE,
}

/**
 * Precondition of [LocalStore.replaceFromServer]. The state is checked inside the write transaction, so a local edit that
 * happened after the caller looked is never lost.
 */
sealed interface ReplaceGuard {
    /** A download: applies only to an object that is CLEAN. PENDING, REJECTED and CONFLICT objects are left alone (7.5 step 4). */
    data object CleanOnly : ReplaceGuard

    /** The reload after an upload with a changed server copy: applies only while the object is PENDING, not deleted and still has [version] (7.5 step 3.3). */
    data class LocalVersion(val version: Long) : ReplaceGuard

    /** Only for explicit user actions such as "take the server version" (7.7). Discards any local change. */
    data object Unconditional : ReplaceGuard
}

/** Raw text and the `local_version` it belongs to, read together (see [LocalStore.objectSnapshot]). [toString] hides the content. */
class ObjectSnapshot(val content: String, val localVersion: Long) {
    override fun toString(): String = "ObjectSnapshot(localVersion=$localVersion)"
}

/** What [LocalStore.confirmUpload] did with the result of a PUT (7.5 step 3.3). */
enum class UploadConfirmation {
    /** The object is CLEAN now, its ETag is the new one and its queue row is gone. */
    APPLIED,

    /**
     * The object exists but the result does not apply to its current state (edited during the upload, tombstone,
     * rejected, conflict, or already back on the server's side). The new ETag was stored if a local change still waits
     * (PENDING or REJECTED), so the next PUT or DELETE goes out with it; state and queue row are untouched (the newer change
     * or the DELETE waits and runs next). For a CONFLICT or a CLEAN object nothing was written.
     */
    NOT_APPLIED,

    /** The object is gone (only possible if its calendar was removed meanwhile): the engine deletes the server copy with the ETag (M4). */
    GONE,
}

/** What [LocalStore.deleteLocally] did (7.6). */
enum class DeleteOutcome {
    /** No such object. */
    NOT_FOUND,

    /** The object was never sent: row, queue entry and files are gone. */
    REMOVED,

    /** The object may exist on the server: it is a tombstone and a DELETE waits in the queue. */
    TOMBSTONED,
}

/** An open conflict without the server text (read it with [LocalStore.conflictServerContent]). */
data class ConflictRecord(
    val objectId: ObjectId,
    val kind: ConflictKind,
    val localOp: QueueOp,
    val serverEtag: String?,
    val detectedAt: Instant,
)

/** The raw text of an object could not be read: the file named in `ics_file` is missing or unreadable. */
class ObjectContentUnavailableException(val objectId: ObjectId, cause: Throwable? = null) :
    RuntimeException("Content of object ${objectId.value} is unavailable", cause)
