package de.lulurobb.nckalender.model.event

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.OccurrenceRef

/** The fields the event form edits (TE-01, TE-02). */
data class EventFields(
    val title: String,
    val time: EventTime,
    val calendarId: CalendarId,
    val description: String?,
    val location: String?,
    val reminders: List<ReminderSpec>,
    val recurrence: RecurrenceChoice,
    /** TE-05: the `COLOR` value of the event (a CSS3 colour name or any value kept from the server); null = the calendar colour. */
    val color: String? = null,
    /** TE-06: the `CLASS` of the event. */
    val visibility: EventVisibility = EventVisibility.PUBLIC,
)

/** TE-06: who sees what in a shared calendar; `CLASS` PUBLIC (also when missing or unknown), CONFIDENTIAL, PRIVATE. */
enum class EventVisibility(val icsValue: String) {
    PUBLIC("PUBLIC"),
    BUSY("CONFIDENTIAL"),
    PRIVATE("PRIVATE"),
    ;

    companion object {
        /** The visibility of a `CLASS` value; a missing or unknown one counts as [PUBLIC]. */
        fun fromIcs(value: String?): EventVisibility = entries.firstOrNull { it.icsValue.equals(value?.trim(), ignoreCase = true) } ?: PUBLIC
    }
}

/** An event as the detail screen shows it. */
data class EventDetail(
    val ref: OccurrenceRef,
    val calendarId: CalendarId,
    val title: String,
    val time: EventTime,
    val description: String?,
    val location: String?,
    val reminders: List<ReminderSpec>,
    val recurrence: RecurrenceInfo,
    /** Calendar canModify and not an invitation (TE-08, TE-14). */
    val canEdit: Boolean,
    /** Calendar canDelete and not an invitation. */
    val canDelete: Boolean,
    /** Attendee, not organizer. */
    val isInvitation: Boolean,
    val hasConflict: Boolean,
    /** The server rejected the upload of this object. */
    val uploadRejected: Boolean,
    /** Of an invitation: the name of the organizer (ORGANIZER `CN`, else the mail address); null otherwise or when unknown. */
    val organizerName: String? = null,
    /** TE-05: the `COLOR` value of the event, null = calendar colour. */
    val color: String? = null,
    /** TE-06 */
    val visibility: EventVisibility = EventVisibility.PUBLIC,
)
