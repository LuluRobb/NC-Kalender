package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.xml.DavNs
import de.lulurobb.nckalender.remote.xml.DavResponse
import de.lulurobb.nckalender.remote.xml.XmlElement
import java.util.Locale

/** Mapping of PROPFIND answers to calendar data (architektur 7.3 steps 4 and 5, prototyp-ergebnisse 3). */
internal object CalendarParsing {

    /** Names of the privileges inside `current-user-privilege-set`, null if the property is missing. */
    fun privileges(response: DavResponse): Set<String>? {
        val set = response.property(DavNs.DAV, "current-user-privilege-set") ?: return null
        return set.children(DavNs.DAV, "privilege")
            .flatMap { it.children }
            .filter { it.namespace == DavNs.DAV }
            .map { it.name }
            .toSet()
    }

    fun readOnlyFlag(response: DavResponse): Boolean? {
        val element = response.property(DavNs.OC, "read-only") ?: return null
        return when (element.text.trim().lowercase(Locale.ROOT)) {
            "1", "true" -> true
            "", "0", "false" -> false
            else -> null
        }
    }

    fun rights(privileges: Set<String>?, readOnlyFlag: Boolean?): RemoteRights {
        if (privileges != null) {
            val all = "all" in privileges
            val write = "write" in privileges
            return RemoteRights(
                canCreate = all || write || "bind" in privileges,
                canModify = all || write || "write-content" in privileges,
                canDelete = all || write || "unbind" in privileges,
            )
        }
        return if (readOnlyFlag == false) RemoteRights.ALL else RemoteRights.NONE
    }

    /** `#RRGGBB` or `#RRGGBBAA` to 0xRRGGBB, the alpha channel is ignored. */
    fun colorRgb(text: String?): Int? {
        val value = text?.trim() ?: return null
        if (!value.startsWith("#") || (value.length != 7 && value.length != 9)) return null
        return value.substring(1, 7).toIntOrNull(16)?.takeIf { value.substring(1).all { c -> c.isHexDigit() } }
    }

    private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    /** A calendar is a child with `caldav:calendar` that is neither deleted nor a subscription (7.3 step 4). */
    fun isCalendar(response: DavResponse): Boolean {
        val type = response.property(DavNs.DAV, "resourcetype") ?: return false
        if (!type.has(DavNs.CALDAV, "calendar")) return false
        if (type.has(DavNs.NC, "deleted-calendar") || type.has(DavNs.CS, "subscribed")) return false
        return response.property(DavNs.NC, "deleted-at")?.trimmedText == null
    }

    /** FR-04: a subscription is a child with `cs:subscribed` in `resourcetype` (listing without webcal caching). */
    fun isSubscription(response: DavResponse): Boolean {
        val type = response.property(DavNs.DAV, "resourcetype") ?: return false
        return type.has(DavNs.CS, "subscribed") && !type.has(DavNs.NC, "deleted-calendar")
    }

    fun subscription(response: DavResponse, href: String): RemoteSubscription = RemoteSubscription(
        href = HrefNormalizer.asCollection(href),
        displayName = response.property(DavNs.DAV, "displayname")?.trimmedText,
        source = response.property(DavNs.CS, "source")?.hrefOrText(),
        colorRgb = colorRgb(response.property(DavNs.IC, "calendar-color")?.text),
        order = response.property(DavNs.IC, "calendar-order")?.text?.trim()?.toIntOrNull(),
        refreshRate = response.property(DavNs.IC, "refreshrate")?.trimmedText,
    )

    /** FR-02: the entries of `oc:invite`; entries without an href are skipped. */
    fun shares(invite: XmlElement?): List<RemoteShare> =
        invite?.children(DavNs.OC, "user").orEmpty().mapNotNull { user ->
            val principal = user.hrefText ?: return@mapNotNull null
            val access = user.child(DavNs.OC, "access")
            RemoteShare(
                principal = principal,
                commonName = user.child(DavNs.OC, "common-name")?.trimmedText,
                readWrite = access?.has(DavNs.OC, "read-write") == true,
            )
        }

    /** [href] is the canonical collection href of [response] (the caller has checked it). */
    fun calendar(response: DavResponse, href: String): RemoteCalendar {
        val flag = readOnlyFlag(response)
        val components = response.property(DavNs.CALDAV, "supported-calendar-component-set")
            ?.children(DavNs.CALDAV, "comp")
            ?.mapNotNull { it.attributes["name"]?.trim()?.uppercase(Locale.ROOT)?.takeIf { name -> name.isNotEmpty() } }
            ?.toSet()
            .orEmpty()
        return RemoteCalendar(
            href = HrefNormalizer.asCollection(href),
            displayName = response.property(DavNs.DAV, "displayname")?.trimmedText,
            ctag = response.property(DavNs.CS, "getctag")?.trimmedText,
            syncToken = response.property(DavNs.SABRE, "sync-token")?.trimmedText,
            components = components,
            colorRgb = colorRgb(response.property(DavNs.IC, "calendar-color")?.text),
            order = response.property(DavNs.IC, "calendar-order")?.text?.trim()?.toIntOrNull(),
            rights = rights(privileges(response), flag),
            ownerPrincipal = response.property(DavNs.OC, "owner-principal")?.hrefOrText()?.let(HrefNormalizer::normalizeOrNull),
            ownerDisplayName = response.property(DavNs.NC, "owner-displayname")?.trimmedText,
            readOnlyFlag = flag,
        )
    }

    private fun XmlElement.hrefOrText(): String? = hrefText ?: trimmedText
}
