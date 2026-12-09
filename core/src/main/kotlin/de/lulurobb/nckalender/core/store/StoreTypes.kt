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
