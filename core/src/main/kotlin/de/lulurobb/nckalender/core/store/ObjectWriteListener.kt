package de.lulurobb.nckalender.core.store

import de.lulurobb.nckalender.model.ObjectId

/**
 * Seam for work that has to happen in the same transaction as a write of an object's raw text (7.1: object,
 * occurrences and reminders are written together). [LocalStore] calls it inside its transaction after the
 * object row was written; the occurrence materializer (5.3) plugs in here.
 *
 * The listener gets the new text, so it does not read the object back. It must use the same database (the
 * transaction is the caller's) and must not start work outside of it. An exception rolls the whole write back.
 */
fun interface ObjectWriteListener {
    /** The raw text of [id] was written (new object, local edit or server version). */
    fun objectWritten(id: ObjectId, ics: String)

    companion object {
        /** Does nothing. */
        val None: ObjectWriteListener = ObjectWriteListener { _, _ -> }
    }
}
