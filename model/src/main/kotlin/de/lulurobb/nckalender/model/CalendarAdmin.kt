package de.lulurobb.nckalender.model

/**
 * Outcome of a calendar management action that needs the server (KA-04, KA-05, KA-06, KA-08). Nothing is ever queued:
 * every outcome but [DONE] leaves the server and the local data as they were.
 */
enum class CalendarActionResult {
    /** The server confirmed the change and the local data shows it. */
    DONE,

    /** No connection to the server (device offline or server unreachable, KA-06). */
    OFFLINE,

    /** The server refused (403), or the calendar is not the user's own (KA-04, KA-05). */
    NO_PERMISSION,

    /** The calendar does not exist (any more), locally or on the server. */
    NOT_FOUND,

    /** Any other failure (server error, sign-in rejected, unreadable answer, invalid name). */
    FAILED,

    /** A sync run did not end within the waiting time; nothing was sent ("Sync läuft gerade", try again shortly). */
    BUSY,
}

/**
 * What the delete confirmation shows (KA-05): the name, and the number of local changes of this calendar that were not
 * uploaded yet and would be lost.
 */
data class CalendarDeleteInfo(val displayName: String, val pendingChanges: Int)
