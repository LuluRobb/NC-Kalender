package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.event.UndoToken
import java.time.Duration
import java.time.Instant

/**
 * What an object looked like before a change (9.9): its place and its raw text. The text is event content, so
 * [toString] shows nothing of it (SE-02).
 */
internal class ObjectBefore(
    val id: ObjectId,
    val calendarId: CalendarId,
    val href: String,
    val uid: String,
    val text: String,
    val suppressScheduling: Boolean,
) {
    override fun toString(): String = "ObjectBefore(id=${id.value})"
}

/** One step of an undo. The steps of one token run in order inside one transaction. */
internal sealed interface UndoStep {

    /**
     * The object returns to [before]: as a new local change with the old text (an object that is still there), after
     * lifting the tombstone (a deletion that was not sent yet), or created again with the same UID and the same address
     * (a deletion the server already has, or an object that never reached the server).
     */
    class Restore(val before: ObjectBefore) : UndoStep {
        override fun toString(): String = "Restore(id=${before.id.value})"
    }

    /** An object that the undone change created (the new series of a split, the copy in the new calendar) is deleted again. */
    class Discard(val id: ObjectId) : UndoStep {
        override fun toString(): String = "Discard(id=${id.value})"
    }
}

/**
 * Remembers the undo steps of the last changes in memory (9.9, GE-03, 14.1 Nr. 6). A token is valid for [ttl] and is
 * used up by its first use; at most [maxEntries] tokens are kept, the oldest ones go first. Nothing is persisted: after
 * a restart of the app the snackbar is gone with it.
 */
internal class UndoRegistry(private val ttl: Duration, private val maxEntries: Int) {

    private class Entry(val steps: List<UndoStep>, val at: Instant)

    private val entries = LinkedHashMap<Long, Entry>()
    private var next = 1L

    @Synchronized
    fun add(steps: List<UndoStep>, now: Instant): UndoToken {
        prune(now)
        val id = next++
        entries[id] = Entry(steps, now)
        while (entries.size > maxEntries) entries.remove(entries.keys.first())
        return UndoToken(id)
    }

    /** The steps of [token], and the token is gone; null if it is unknown, used or expired. */
    @Synchronized
    fun take(token: UndoToken, now: Instant): List<UndoStep>? {
        prune(now)
        return entries.remove(token.id)?.steps
    }

    private fun prune(now: Instant) {
        entries.values.removeIf { Duration.between(it.at, now) > ttl }
    }
}
