package de.lulurobb.nckalender.remote.xml

/**
 * XML namespaces of the WebDAV and CalDAV dialects Nextcloud speaks (prototyp-ergebnisse 2 and 3). These are names, not
 * addresses: no connection is ever made to them.
 */
internal object DavNs {
    const val DAV = "DAV:"
    const val CALDAV = "urn:ietf:params:xml:ns:caldav"

    /** CalendarServer: getctag, subscribed, source. */
    const val CS = "http://calendarserver.org/ns/"

    /** ownCloud: owner-principal, read-only, invite. */
    const val OC = "http://owncloud.org/ns"

    /** Nextcloud: owner-displayname, deleted-calendar, deleted-at. */
    const val NC = "http://nextcloud.com/ns"

    /** Apple iCal extensions: calendar-color, calendar-order. */
    const val IC = "http://apple.com/ns/ical/"

    /** sabre/dav: the sync-token property of a calendar, exception elements. */
    const val SABRE = "http://sabredav.org/ns"
}
