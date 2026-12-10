package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.SeriesScope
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

/** What a change wrote to an object: the `local_version` it left and the text. An undo only goes on if the object still has exactly this (M2). */
internal class Written(val version: Long, val text: String) {
    override fun toString(): String = "Written(version=$version)"
}

/** The state an undo expects to find; anything else means the object was changed since and the undo is refused (M2). */
internal sealed interface Expect {

    /** The object is there, is no tombstone, has the version and an equivalent text of [written]. */
    class InPlace(val written: Written) : Expect

    /**
     * The change deleted the object: it is a tombstone with [tombstoneVersion], or gone (the server confirmed the DELETE, or it was
     * removed at once because it never reached the server; [tombstoneVersion] null).
     */
    class Deleted(val tombstoneVersion: Long?) : Expect
}

/** One step of an undo. The steps of one token run in order inside one transaction. */
internal sealed interface UndoStep {

    /**
     * The object returns to [before] ([expect] says what it must look like now). An object that is still there gets the old text
     * as a new change; a tombstone is lifted; an object that is gone is created again with the same UID and the same address.
     * [etagAtChange] is the ETag the object had when the change was made: another one now means the change was uploaded (m4).
     */
    class Restore(val before: ObjectBefore, val expect: Expect, val etagAtChange: String?) : UndoStep {
        override fun toString(): String = "Restore(id=${before.id.value})"
    }

    /** An object that the undone change created (the new series of a split, the copy in the new calendar) is deleted again if it is still as [written] left it. */
    class Discard(val id: ObjectId, val written: Written) : UndoStep {
        override fun toString(): String = "Discard(id=${id.value})"
    }
}

/**
 * Remembers the undo steps of the last changes in memory (9.9, GE-03, 14.1 Nr. 6). A token is valid for [ttl] and is
 * used up after its undo went through ([peek] reads, [remove] consumes); at most [maxEntries] tokens are kept, the oldest ones go
 * first. A token is added only after its change was committed. Nothing is persisted: after a restart of the app the snackbar is
 * gone with it.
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

    /** The steps of [token] without using it up; null if it is unknown, used or expired. */
    @Synchronized
    fun peek(token: UndoToken, now: Instant): List<UndoStep>? {
        prune(now)
        return entries[token.id]?.steps
    }

    /** Uses [token] up. */
    @Synchronized
    fun remove(token: UndoToken) {
        entries.remove(token.id)
    }

    /** [peek] and [remove] in one step. */
    @Synchronized
    fun take(token: UndoToken, now: Instant): List<UndoStep>? = peek(token, now).also { remove(token) }

    private fun prune(now: Instant) {
        entries.values.removeIf { Duration.between(it.at, now) > ttl }
    }
}

/**
 * The forms handed out by `fieldsForEdit` (M1): what the user saw, by occurrence and scope. `updateEvent` compares the saved form with it,
 * so only the fields the user touched are written and a change that arrived meanwhile (a sync) is kept. At most [maxEntries], oldest first.
 */
internal class FormBases(private val maxEntries: Int) {
    private val entries = LinkedHashMap<Pair<OccurrenceRef, SeriesScope>, EventFields>()

    @Synchronized
    fun put(ref: OccurrenceRef, scope: SeriesScope, fields: EventFields) {
        val key = ref to scope
        entries.remove(key)
        entries[key] = fields
        while (entries.size > maxEntries) entries.remove(entries.keys.first())
    }

    @Synchronized
    fun get(ref: OccurrenceRef, scope: SeriesScope): EventFields? = entries[ref to scope]
}
