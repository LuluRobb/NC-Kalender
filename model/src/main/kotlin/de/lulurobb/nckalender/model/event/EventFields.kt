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
)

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
)
