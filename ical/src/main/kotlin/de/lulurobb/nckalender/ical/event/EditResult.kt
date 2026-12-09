package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.model.event.ChangeRejection

/**
 * What an edit of a stored calendar object produced (TE-13, WH-05, WH-06, docs/architektur.md 6.6, 6.7). The
 * editors never throw for a change the user can make; they return what the caller must store.
 */
sealed interface EditResult {

    /** The object changed: [text] is the new text of the same object (same UID, same address). */
    data class Changed(val text: String) : EditResult

    /**
     * A series was split ("this and all following", 6.7): [oldText] is the new text of the old object, [newObject] the
     * complete new object (own UID, suggested file name `<uid>.ics`). The caller queues [newObject] first and the
     * change of the old object second (7.6: better briefly twice than briefly lost).
     */
    data class Split(val oldText: String, val newObject: NewEvent) : EditResult

    /** Nothing changed (equal content): nothing is rewritten and nothing is queued. */
    data object Unchanged : EditResult

    /** The whole object is to be deleted (deleting a single event, all occurrences, or from the first occurrence on). */
    data object DeleteObject : EditResult

    /** The change cannot be made; [reason] says why (a typed result, no exception). */
    data class Rejected(val reason: ChangeRejection) : EditResult
}
