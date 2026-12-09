package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.http.objectOrNull
import de.lulurobb.nckalender.remote.http.stringOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * One entry of the Nextcloud Activity stream about a calendar event (ER-08, ER-09; docs/prototyp-ergebnisse.md 9.5).
 *
 * @property id the activity id (`activity_id`), larger is newer.
 * @property atMillis the time of the entry (`datetime`), epoch milliseconds; null if missing or unreadable.
 * @property actorId the user who made the change (`user`, else the rich parameter `actor`), null if unknown.
 * @property actorName the display name of the actor from the rich parameters, null if the server sends none.
 * @property affectedUser the user whose stream this is (`affecteduser`), that is the user of the account.
 * @property eventUid the UID of the event (rich parameter `event` or `object`, field `id`), null if unknown.
 * @property eventName the title of the event as the server shows it.
 * @property selfSubject true if the server marked the entry as the user's own action (a subject key ending in `_self`, `subject_id`).
 * @property calendarUri the calendar's URI from the rich parameter `calendar` (`uri`), null if not sent.
 * @property calendarId the calendar's id from that parameter, null if not sent.
 * @property calendarName the calendar's name from that parameter, null if not sent.
 *
 * Note: if the user switched off "own actions" in the Activity settings of the server, the server writes no entry for web changes
 * of the user, and ER-09 for them falls back to "notify without author".
 */
class ActivityEntry(
    val id: Long,
    val atMillis: Long?,
    val actorId: String?,
    val actorName: String?,
    val affectedUser: String?,
    val eventUid: String?,
    val eventName: String?,
    val selfSubject: Boolean = false,
    val calendarUri: String? = null,
    val calendarId: String? = null,
    val calendarName: String? = null,
) {
    /**
     * True if the account's own user made the change (ER-09), false if somebody else did, null if it cannot be told. Own when the
     * server marked the entry `_self`, or the actor is the account's user id ([ownUserId], from the account) or the owner of the
     * stream (`affecteduser`): three signals, so no single field has to be right (the login may differ from the user id).
     */
    fun byOwner(ownUserId: String?): Boolean? {
        if (selfSubject) return true
        val actor = actorId ?: return null
        val own = listOfNotNull(ownUserId?.takeIf { it.isNotEmpty() }, affectedUser)
        return if (own.isEmpty()) null else actor in own
    }

    /** Counts and flags only, no names or titles (SE-02). */
    override fun toString(): String = "ActivityEntry(id=$id)"

    internal companion object {
        /** Reads one element of `ocs.data`; null if it is not an object with an `activity_id`. */
        fun parse(element: JsonElement): ActivityEntry? {
            val o = element as? JsonObject ?: return null
            val id = (o["activity_id"] as? JsonPrimitive)?.content?.toLongOrNull() ?: return null
            val rich = ((o["subject_rich"] as? JsonArray)?.getOrNull(1) as? JsonObject)
            val actor = rich?.objectOrNull("actor")
            val event = rich?.objectOrNull("event") ?: rich?.objectOrNull("object")
            val calendar = rich?.objectOrNull("calendar")
            return ActivityEntry(
                id = id,
                atMillis = o.stringOrNull("datetime")?.let(::parseTime),
                actorId = o.stringOrNull("user") ?: actor?.stringOrNull("id"),
                actorName = actor?.stringOrNull("name"),
                affectedUser = o.stringOrNull("affecteduser"),
                eventUid = event?.stringOrNull("id"),
                eventName = event?.stringOrNull("name"),
                selfSubject = o.stringOrNull("subject_id")?.endsWith("_self") == true,
                calendarUri = calendar?.text("uri"),
                calendarId = calendar?.text("id"),
                calendarName = calendar?.text("name"),
            )
        }

        /** Reads a string or number member as text. */
        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() }

        private fun parseTime(text: String): Long? =
            try {
                OffsetDateTime.parse(text).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {
                null
            }
    }
}
