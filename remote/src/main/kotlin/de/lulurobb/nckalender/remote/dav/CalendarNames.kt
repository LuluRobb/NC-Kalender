package de.lulurobb.nckalender.remote.dav

/**
 * Calendar names as the server shows them. A calendar that is shared with the user carries the owner's display name in
 * brackets after the name (`Family (Anna Example)`); the owner and the Activity stream know the plain name (`Family`).
 */
object CalendarNames {

    /**
     * True if a calendar stored as [localName] is the one the server calls [serverName] (for example in an Activity entry). The
     * local name may still carry the owner suffix of a shared copy (stored before the suffix was removed), so a trailing
     * bracket group after the server's name counts as the same calendar.
     */
    fun sameCalendar(localName: String, serverName: String): Boolean =
        localName == serverName || (localName.startsWith("$serverName (") && localName.endsWith(")"))
}
