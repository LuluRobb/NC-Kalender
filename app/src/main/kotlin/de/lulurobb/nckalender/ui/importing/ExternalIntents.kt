package de.lulurobb.nckalender.ui.importing

import java.util.Locale

/** What an intent from another app carries, as plain values (the activity copies them from the `Intent`). [extras] holds only the keys of [ExternalIntents.INSERT_EXTRA_KEYS]. */
data class ExternalIntentData(
    val action: String?,
    val mimeType: String?,
    /** `Intent.getData()` as text. */
    val dataUri: String?,
    /** `EXTRA_STREAM` as text. */
    val streamUri: String?,
    val extras: Map<String, Any?> = emptyMap(),
)

/** What a call from outside asks for (IM-01, IM-03, 10.1). */
sealed interface ExternalRequest {
    /** Open the import screen for this file (`ACTION_VIEW`, `ACTION_SEND`). */
    data class ImportFile(val uri: String) : ExternalRequest

    /** Open the new event form prefilled with these extras (`ACTION_INSERT`, `ACTION_EDIT`). */
    data class InsertEvent(val extras: Map<String, Any?>) : ExternalRequest

    /** Anything else; the activity says so and closes. */
    data object Unsupported : ExternalRequest
}

/**
 * Reads an intent from another app (IM-01, IM-03, 10.1). Pure: no Android class, so the rules are tested on the JVM. The intent comes from
 * another app, so nothing is trusted: only `content` addresses are read as files (a `file` address is refused: since Android 7 a foreign app cannot hand one over, and it would let another app make us read our private files), only the known actions and types count.
 *
 * - `ACTION_VIEW` with data: a file if the type is a calendar type, or the path ends in `.ics` and the type is missing or generic
 * - `ACTION_SEND` with `EXTRA_STREAM`: the same rule for the stream address
 * - `ACTION_INSERT` and `ACTION_EDIT` with the type `vnd.android.cursor.dir/event` or `vnd.android.cursor.item/event`: the new event form with the
 *   extras (an app cannot edit a foreign event in the Android calendar storage, so edit is taken as insert, 10.1)
 */
object ExternalIntents {
    const val ACTION_VIEW = "android.intent.action.VIEW"
    const val ACTION_SEND = "android.intent.action.SEND"
    const val ACTION_INSERT = "android.intent.action.INSERT"
    const val ACTION_EDIT = "android.intent.action.EDIT"

    const val TYPE_EVENT_DIR = "vnd.android.cursor.dir/event"
    const val TYPE_EVENT_ITEM = "vnd.android.cursor.item/event"

    /** The extras the platform maps for "Zum Kalender hinzufuegen" (`InsertIntentMapper`). */
    val INSERT_EXTRA_KEYS: List<String> = listOf("title", "description", "eventLocation", "beginTime", "endTime", "allDay", "rrule")

    private val CALENDAR_TYPES = setOf("text/calendar", "text/x-vcalendar", "application/ics")
    private val GENERIC_TYPES = setOf("application/octet-stream", "*/*", "text/plain")

    fun parse(data: ExternalIntentData): ExternalRequest {
        val type = data.mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        return when (data.action) {
            ACTION_VIEW -> fileRequest(data.dataUri, type)
            ACTION_SEND -> fileRequest(data.streamUri, type)
            ACTION_INSERT, ACTION_EDIT ->
                if (type == TYPE_EVENT_DIR || type == TYPE_EVENT_ITEM) ExternalRequest.InsertEvent(data.extras) else ExternalRequest.Unsupported
            else -> ExternalRequest.Unsupported
        }
    }

    private fun fileRequest(uri: String?, type: String?): ExternalRequest {
        if (uri.isNullOrBlank() || !isFileAddress(uri)) return ExternalRequest.Unsupported
        val calendarType = type in CALENDAR_TYPES
        val icsName = pathOf(uri).lowercase(Locale.ROOT).endsWith(".ics")
        return if (calendarType || (icsName && (type == null || type in GENERIC_TYPES))) ExternalRequest.ImportFile(uri) else ExternalRequest.Unsupported
    }

    private fun isFileAddress(uri: String): Boolean = uri.substringBefore(':', "").lowercase(Locale.ROOT) == "content"

    /** The path part of an address without query and fragment. */
    private fun pathOf(uri: String): String = uri.substringBefore('#').substringBefore('?')
}
