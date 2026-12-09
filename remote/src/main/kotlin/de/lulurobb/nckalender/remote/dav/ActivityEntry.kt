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
 * Shape as a real server sends it: `user` is always the author's user id, there is no `affecteduser`, no `subject_id` and no
 * `_self` marker. The rich parameters of `subject_rich` are numbered when entries are aggregated and also for a single update
 * (`event`, `event1`, `event2`, `calendar`, `calendar1`, ...), `actor` exists for entries of others. The calendar parameter carries
 * the numeric id and the name of the calendar as its owner calls it, no URI.
 *
 * @property id the activity id (`activity_id`), larger is newer.
 * @property atMillis the time of the entry (`datetime`), epoch milliseconds; null if missing or unreadable.
 * @property actorId the user who made the change (`user`, else the rich parameter `actor`), null if unknown.
 * @property actorName the display name of the actor from the rich parameters, null if the server sends none.
 * @property eventUids the UIDs of all events of the entry (rich parameters `event`, `event1`, ..., or `object`, `object1`, ... only if there is no event parameter, field `id`), empty if unknown.
 * @property eventName the title of the first event as the server shows it.
 * @property calendarId the numeric id of the first calendar parameter, null if not sent.
 * @property calendarNames the names of all calendar parameters (`calendar`, `calendar1`, ...), empty if not sent.
 *
 * Note: if the user switched off "own actions" in the Activity settings of the server, the server writes no entry for web changes
 * of the user, and ER-09 for them falls back to "notify without author".
 */
class ActivityEntry(
    val id: Long,
    val atMillis: Long?,
    val actorId: String?,
    val actorName: String?,
    val eventUids: List<String>,
    val eventName: String?,
    val calendarId: String? = null,
    val calendarNames: List<String> = emptyList(),
) {
    /**
     * True if the account's own user made the change (ER-09), false if somebody else did, null if it cannot be told. [ownUserId]
     * is the user id the app knows from the principal of the account (not the login name, which may differ).
     */
    fun byOwner(ownUserId: String?): Boolean? {
        val actor = actorId ?: return null
        val own = ownUserId?.takeIf { it.isNotEmpty() } ?: return null
        return actor == own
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
            // object* is only the fallback of older servers: it is read when the entry has no event* parameter at all.
            val events = rich?.numbered(EVENT_KEY).orEmpty().ifEmpty { rich?.numbered(OBJECT_KEY).orEmpty() }
            val calendars = rich?.numbered(CALENDAR_KEY).orEmpty()
            return ActivityEntry(
                id = id,
                atMillis = o.stringOrNull("datetime")?.let(::parseTime),
                actorId = o.stringOrNull("user") ?: actor?.stringOrNull("id"),
                actorName = actor?.stringOrNull("name"),
                eventUids = events.mapNotNull { it.text("id") }.distinct(),
                eventName = events.firstNotNullOfOrNull { it.text("name") },
                calendarId = calendars.firstNotNullOfOrNull { it.text("id") },
                calendarNames = calendars.mapNotNull { it.text("name") }.distinct(),
            )
        }

        /** Parameter names of the events and calendars: the plain name or the name with a number (aggregated entries, single updates). */
        private val EVENT_KEY = Regex("""event(\d*)""")
        private val OBJECT_KEY = Regex("""object(\d*)""")
        private val CALENDAR_KEY = Regex("""calendar(\d*)""")

        /** The object parameters whose name matches [key], plain name first, then by number. */
        private fun JsonObject.numbered(key: Regex): List<JsonObject> =
            entries.mapNotNull { (name, value) ->
                val number = key.matchEntire(name)?.groupValues?.get(1) ?: return@mapNotNull null
                (value as? JsonObject)?.let { (number.toIntOrNull() ?: 0) to it }
            }.sortedBy { it.first }.map { it.second }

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
