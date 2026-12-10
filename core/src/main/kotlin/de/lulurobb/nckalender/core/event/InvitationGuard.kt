package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.ical.text.IcsComponent

/**
 * The safe reading of "is this an invitation" while the account has no addresses yet (14.1 Nr. 7, 6.4). `Invitations` needs the
 * addresses of the user to tell an invitation from an own event; without them it says "no". Until they are known, an event that has an
 * ORGANIZER and at least one ATTENDEE counts as an invitation, so it stays read-only instead of being changed and mailed to the
 * attendees by mistake.
 */
internal object InvitationGuard {

    /** True if [event] (or, for a line it lacks, [fallback], normally the master) has an ORGANIZER and an ATTENDEE. */
    fun hasOrganizerAndAttendee(event: IcsComponent, fallback: IcsComponent? = null): Boolean {
        val organizers = event.properties("ORGANIZER").ifEmpty { fallback?.properties("ORGANIZER").orEmpty() }
        val attendees = event.properties("ATTENDEE").ifEmpty { fallback?.properties("ATTENDEE").orEmpty() }
        return organizers.isNotEmpty() && attendees.isNotEmpty()
    }
}
