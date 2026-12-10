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
<nc:owner-displayname/><oc:read-only/><nc:deleted-at/><cs:source/><ic:refreshrate/>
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

    /**
     * The value of `ic:calendar-color` that the app writes: `#RRGGBBFF` in upper case (the eight-digit form the Nextcloud
     * calendar app writes; [CalendarParsing.colorRgb] reads both forms). [rgb] is 0xRRGGBB, higher bits are ignored.
     */
    fun colorValue(rgb: Int): String = "#%06X".format(rgb and 0xFFFFFF) + "FF"

    /** KA-04: body of `MKCALENDAR` with name, colour and the component VEVENT (prototyp-ergebnisse 3). */
    fun mkcalendar(displayName: String, colorRgb: Int): String = """$DECL
<c:mkcalendar $allNamespaces><d:set><d:prop>
<d:displayname>${escape(displayName)}</d:displayname><ic:calendar-color>${colorValue(colorRgb)}</ic:calendar-color>
<c:supported-calendar-component-set><c:comp name="VEVENT"/></c:supported-calendar-component-set>
</d:prop></d:set></c:mkcalendar>"""

    /** KA-04, KA-08: body of `PROPPATCH` that sets the given properties only (at least one is not null). */
    fun proppatchCalendar(displayName: String?, colorRgb: Int?): String {
        val name = displayName?.let { "<d:displayname>${escape(it)}</d:displayname>" }.orEmpty()
        val color = colorRgb?.let { "<ic:calendar-color>${colorValue(it)}</ic:calendar-color>" }.orEmpty()
        return """$DECL
<d:propertyupdate $allNamespaces><d:set><d:prop>$name$color</d:prop></d:set></d:propertyupdate>"""
    }

    /** FR-02: the shares of a calendar (owner view). */
    val invite: String = """$DECL
<d:propfind $allNamespaces><d:prop><oc:invite/></d:prop></d:propfind>"""

    /**
     * FR-01, FR-02: body of the sharing `POST` (prototyp-ergebnisse 7). `oc:read-write` only for read and write; without it
     * the share is read only. No `oc:summary` (optional, the web calendar does not send one either).
     */
    fun share(set: List<ShareSet>, remove: List<String>): String {
        val sets = set.joinToString("") { s ->
            "<oc:set><d:href>${escape(s.principal)}</d:href>" + (if (s.readWrite) "<oc:read-write/>" else "") + "</oc:set>"
        }
        val removes = remove.joinToString("") { "<oc:remove><d:href>${escape(it)}</d:href></oc:remove>" }
        return """$DECL
<oc:share $allNamespaces>$sets$removes</oc:share>"""
    }

    /** FR-01: user and group search by display name or e-mail address, as the Nextcloud web calendar does it. */
    fun principalSearch(term: String): String {
        val match = escape(term)
        return """$DECL
<d:principal-property-search $allNamespaces test="anyof">
<d:property-search><d:prop><d:displayname/></d:prop><d:match>$match</d:match></d:property-search>
<d:property-search><d:prop><sb:email-address/></d:prop><d:match>$match</d:match></d:property-search>
<d:prop><d:displayname/><c:calendar-user-type/><sb:email-address/></d:prop>
<d:apply-to-principal-collection-set/>
</d:principal-property-search>"""
    }

    /**
     * FR-05: body of the `MKCOL` of a subscription (cdav-library `createSubscribedCollection`, prototyp-ergebnisse 9.7), with
     * `cs:subscribed-strip-alarms` 1 (a bool of Nextcloud's subscription property map): the server removes the alarms when it
     * refreshes, so subscription events never remind (ER-12).
     */
    fun mkcolSubscription(displayName: String, colorRgb: Int, source: String): String = """$DECL
<d:mkcol $allNamespaces><d:set><d:prop>
<d:resourcetype><d:collection/><cs:subscribed/></d:resourcetype>
<d:displayname>${escape(displayName)}</d:displayname><ic:calendar-color>${colorValue(colorRgb)}</ic:calendar-color>
<oc:calendar-enabled>1</oc:calendar-enabled><cs:source><d:href>${escape(source)}</d:href></cs:source>
<cs:subscribed-strip-alarms>1</cs:subscribed-strip-alarms>
</d:prop></d:set></d:mkcol>"""

    private fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
