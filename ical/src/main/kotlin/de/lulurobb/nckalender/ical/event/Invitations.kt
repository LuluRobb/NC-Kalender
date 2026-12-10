package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsProperty
import java.util.Locale

/**
 * Detection of invitations from other organizers (TN-04, docs/architektur.md 6.4, 6.11, 14.1 Nr. 7).
 *
 * An event is an invitation if it has an ORGANIZER whose address is not one of the user's addresses, and an
 * ATTENDEE that has one of the user's addresses. Addresses are compared case-insensitively, with and without
 * `mailto:`; an `EMAIL` parameter counts as an additional address of the line. Without any user address nothing
 * is an invitation (the event stays editable).
 *
 * Stateless, safe to share between threads.
 */
object Invitations {

    /** True if [event] is an invitation for a user with [userAddresses] (with or without `mailto:`, any case). */
    fun isInvitation(event: IcsComponent, userAddresses: Collection<String>, fallback: IcsComponent? = null): Boolean {
        val own = userAddresses.map { normalize(it) }.filter { it.isNotEmpty() }.toSet()
        if (own.isEmpty()) return false
        // An override often repeats only some of the lines: what it lacks is taken from the master ([fallback]).
        val organizers = event.properties("ORGANIZER").ifEmpty { fallback?.properties("ORGANIZER").orEmpty() }
        if (organizers.isEmpty()) return false
        if (organizers.any { addressesOf(it).any { address -> address in own } }) return false
        val attendees = event.properties("ATTENDEE").ifEmpty { fallback?.properties("ATTENDEE").orEmpty() }
        return attendees.any { attendee -> addressesOf(attendee).any { it in own } }
    }

    /** Lower case, without spaces, quotes and a leading `mailto:`; the form in which addresses are compared. */
    fun normalize(address: String): String {
        val text = address.trim().trim('"').trim()
        val withoutScheme = if (text.regionMatches(0, "mailto:", 0, 7, ignoreCase = true)) text.substring(7) else text
        return withoutScheme.trim().lowercase(Locale.ROOT)
    }

    private fun addressesOf(property: IcsProperty): List<String> =
        listOfNotNull(property.value, property.paramValue("EMAIL")).map { normalize(it) }.filter { it.isNotEmpty() }
}
