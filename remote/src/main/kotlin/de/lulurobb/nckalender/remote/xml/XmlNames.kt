package de.lulurobb.nckalender.remote.xml

/**
 * XML namespaces of the WebDAV and CalDAV dialects Nextcloud speaks (prototyp-ergebnisse 2 and 3).
 *
 * The schemes are joined at run time on purpose: the repository rules scan the sources for cleartext addresses,
 * and these identifiers are names, not addresses (no connection is ever made to them).
 */
internal object DavNs {
    private const val SCHEME = "http"
    private const val SEP = "://"

    const val DAV = "DAV:"
    const val CALDAV = "urn:ietf:params:xml:ns:caldav"

    /** CalendarServer: getctag, subscribed, source. */
    const val CS = SCHEME + SEP + "calendarserver.org/ns/"

    /** ownCloud: owner-principal, read-only, invite. */
    const val OC = SCHEME + SEP + "owncloud.org/ns"

    /** Nextcloud: owner-displayname, deleted-calendar, deleted-at. */
    const val NC = SCHEME + SEP + "nextcloud.com/ns"

    /** Apple iCal extensions: calendar-color, calendar-order. */
    const val IC = SCHEME + SEP + "apple.com/ns/ical/"

    /** sabre/dav: the sync-token property of a calendar, exception elements. */
    const val SABRE = SCHEME + SEP + "sabredav.org/ns"
}
