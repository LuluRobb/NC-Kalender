package de.lulurobb.nckalender.model.event

import de.lulurobb.nckalender.model.ObjectId

/** Both versions of a conflict (SY-08). [mine] null = own change was a deletion; [server] null = deleted on the server. */
data class ConflictView(val objectId: ObjectId, val mine: EventDetail?, val server: EventDetail?)

/** Resolution of a conflict. For DELETED_ON_SERVER: keep own version / accept the deletion. */
enum class ConflictChoice { KEEP_MINE, TAKE_SERVER }

/** Valid while the snackbar shows. */
@JvmInline
value class UndoToken(val id: Long)

/** Why a change was not saved. */
enum class ChangeRejection { READ_ONLY, NOT_FOUND, END_BEFORE_START, SCOPE_NOT_ALLOWED }

/** Result of saving or deleting an event. */
sealed interface ChangeResult {
    data class Saved(val undo: UndoToken?) : ChangeResult
    data class Rejected(val reason: ChangeRejection) : ChangeResult
}
