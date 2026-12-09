package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.xml.DavNs

/** Request bodies of the CalDAV calls (architektur 7.3, 7.5, prototyp-ergebnisse 2 and 3). */
internal object DavRequests {

    private const val DECL = """<?xml version="1.0" encoding="utf-8"?>"""
    private val allNamespaces =
        """xmlns:d="${DavNs.DAV}" xmlns:c="${DavNs.CALDAV}" xmlns:cs="${DavNs.CS}" xmlns:oc="${DavNs.OC}" xmlns:nc="${DavNs.NC}" xmlns:ic="${DavNs.IC}" xmlns:sb="${DavNs.SABRE}""""

    val currentUserPrincipal: String = """$DECL
<d:propfind $allNamespaces><d:prop><d:current-user-principal/></d:prop></d:propfind>"""

    val principal: String = """$DECL
<d:propfind $allNamespaces><d:prop>
<c:calendar-home-set/><d:displayname/><c:schedule-default-calendar-URL/><c:calendar-user-address-set/>
</d:prop></d:propfind>"""

    /** The properties of 7.3 step 3 that the client uses. */
    val calendarList: String = """$DECL
<d:propfind $allNamespaces><d:prop>
<d:resourcetype/><d:displayname/><cs:getctag/><sb:sync-token/><c:supported-calendar-component-set/>
<ic:calendar-color/><ic:calendar-order/><d:current-user-privilege-set/><oc:owner-principal/>
<nc:owner-displayname/><oc:read-only/><nc:deleted-at/>
</d:prop></d:propfind>"""

    val rights: String = """$DECL
<d:propfind $allNamespaces><d:prop><d:current-user-privilege-set/><oc:read-only/></d:prop></d:propfind>"""

    /** No `d:limit`: Nextcloud answers 507 for a limit on the first sync, and a cut answer would lose changes. */
    fun syncCollection(token: String?): String {
        val tokenElement = if (token.isNullOrEmpty()) "<d:sync-token/>" else "<d:sync-token>${escape(token)}</d:sync-token>"
        return """$DECL
<d:sync-collection $allNamespaces>$tokenElement<d:sync-level>1</d:sync-level><d:prop><d:getetag/></d:prop></d:sync-collection>"""
    }

    /** All objects of the calendar, whatever the component. */
    val calendarQueryEtags: String = """$DECL
<c:calendar-query $allNamespaces><d:prop><d:getetag/></d:prop><c:filter><c:comp-filter name="VCALENDAR"/></c:filter></c:calendar-query>"""

    fun multiget(hrefs: List<String>): String {
        val items = hrefs.joinToString("") { "<d:href>${escape(it)}</d:href>" }
        return """$DECL
<c:calendar-multiget $allNamespaces><d:prop><d:getetag/><c:calendar-data/></d:prop>$items</c:calendar-multiget>"""
    }

    private fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
