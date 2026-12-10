package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsParseException
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsWriter

/**
 * The iCalendar file of an event that is shared through the Android share sheet (TE-10).
 *
 * The result is one VCALENDAR with the events of the first UID of the stored object (a series with all its overrides),
 * every VTIMEZONE that one of them uses, and nothing else. The personal VALARMs are left out (a reminder is the
 * sender's own business); attendees, organizer and all other properties stay as they are (TE-13). Other components of the
 * object (other UIDs, tasks) are not part of the share.
 */
object EventSharing {

    /** The share file text for the stored object [ics], or null if it cannot be read or has no event. */
    fun icsFor(ics: String): String? {
        val document = try {
            IcsParser.parse(ics)
        } catch (_: IcsParseException) {
            return null
        }
        val root = document.root
        val first = root.components("VEVENT").firstOrNull() ?: return null
        val uid = first.property("UID")?.value
        val keep = root.components("VEVENT").filter { it.property("UID")?.value == uid }
        for (event in keep) event.children.removeAll { it is IcsComponent && it.name == "VALARM" }
        val used = HashSet<String>()
        for (event in keep) collectZones(event, used)
        root.children.removeAll { child ->
            child is IcsComponent && when (child.name) {
                "VEVENT" -> keep.none { it === child }
                "VTIMEZONE" -> child.property("TZID")?.value?.trim() !in used
                else -> true
            }
        }
        return IcsWriter.write(document)
    }

    private fun collectZones(component: IcsComponent, into: MutableSet<String>) {
        for (property in component.children.filterIsInstance<de.lulurobb.nckalender.ical.text.IcsProperty>()) {
            property.paramValue("TZID")?.trim()?.let { into.add(it) }
        }
    }
}
