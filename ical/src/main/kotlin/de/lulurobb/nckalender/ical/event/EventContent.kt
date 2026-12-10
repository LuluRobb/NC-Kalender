package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.alarm.AlarmInfo
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.ReminderSpec

/**
 * The fields of one occurrence as the app shows them (TE-01 to TE-03, TE-07, ER-01, WH-07, TE-08, docs/architektur.md 6.4). Everything the app does not
 * evaluate (attendees, attachments, colour, class, categories, X- properties) is not in here and stays in the text (TE-13).
 *
 * @param title the SUMMARY unescaped; empty if missing (the UI shows "(Ohne Titel)")
 * @param description the DESCRIPTION unescaped; null if missing or empty
 * @param location the LOCATION unescaped; null if missing or empty
 * @param time start and end of this occurrence
 * @param alarms the alarms of the source component with their form view (6.9)
 * @param recurrence what the master says about repetition (also for an occurrence taken from an override)
 * @param isRecurring true if the master repeats (RRULE or RDATE)
 * @param isInvitation true if the user is invited by someone else (14.1 Nr. 7)
 * @param color the `COLOR` value as written (TE-05), null if missing or empty
 * @param visibility the `CLASS` (TE-06); a missing or unknown value is public
 * @param isCancelled true if the source has `STATUS:CANCELLED`; such an occurrence is treated as deleted (6.4)
 * @param attendees TN-01, TN-02: the `ATTENDEE` lines of the source (an override without attendees and organizer shows the master's)
 * @param organizer TN-02: the `ORGANIZER`, null if there is none
 */
data class EventContent(
    val uid: String,
    val title: String,
    val description: String?,
    val location: String?,
    val time: EventTime,
    val alarms: List<AlarmInfo>,
    val recurrence: RecurrenceInfo,
    val isRecurring: Boolean,
    val isInvitation: Boolean,
    val isCancelled: Boolean,
    val color: String? = null,
    val visibility: EventVisibility = EventVisibility.PUBLIC,
    val attendees: List<Attendee> = emptyList(),
    val organizer: Attendee? = null,
) {
    /** The reminders as the form shows them, in the order of the alarms; [ReminderSpec.Kept] with `visible = false` is in there too. */
    val reminders: List<ReminderSpec> get() = alarms.map { it.spec }

    /**
     * The detail screen view. Edit and delete rights come from the calendar ([calendarCanModify],
     * [calendarCanDelete]); an invitation can be neither changed nor deleted in the MVP (14.1 Nr. 7).
     */
    fun toDetail(
        ref: OccurrenceRef,
        calendarId: CalendarId,
        calendarCanModify: Boolean,
        calendarCanDelete: Boolean,
        hasConflict: Boolean = false,
        uploadRejected: Boolean = false,
    ): EventDetail =
        EventDetail(
            ref = ref,
            calendarId = calendarId,
            title = title,
            time = time,
            description = description,
            location = location,
            reminders = reminders,
            recurrence = recurrence,
            canEdit = calendarCanModify && !isInvitation,
            canDelete = calendarCanDelete && !isInvitation,
            isInvitation = isInvitation,
            hasConflict = hasConflict,
            uploadRejected = uploadRejected,
            color = color,
            visibility = visibility,
            attendees = people(),
            ownAnswer = if (isInvitation) attendees.firstOrNull { it.isUser }?.status else null,
        )

    /** TN-02: the organizer first, then the attendees without the organizer's own line; empty without attendees. */
    private fun people(): List<Attendee> {
        if (attendees.isEmpty()) return emptyList()
        val head = listOfNotNull(organizer)
        val organizerKey = organizer?.key
        return head + attendees.filter { it.key != organizerKey }
    }
}
