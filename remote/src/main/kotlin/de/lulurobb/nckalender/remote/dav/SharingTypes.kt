package de.lulurobb.nckalender.remote.dav

/**
 * Types of calendar sharing (FR-01, FR-02) and subscriptions (FR-04, FR-05), prototyp-ergebnisse 7 and 9.7.
 * `toString()` prints flags and counts only, never names, addresses or principals (SE-02).
 */

/** Kind of a principal that a calendar can be shared with. Other principal kinds (rooms, resources, teams) are left out. */
enum class PrincipalType { USER, GROUP }

/**
 * The share principal as the sharing extension writes it: `principal:principals/users/<id>` or
 * `principal:principals/groups/<id>` (the id URL-encoded as in the principal path; the server decodes it).
 */
object SharePrincipal {
    const val PREFIX = "principal:"
    private const val USERS = "principal:principals/users/"
    private const val GROUPS = "principal:principals/groups/"

    /** USER or GROUP from the prefix, null for anything else (mailto, teams, remote users). */
    fun typeOf(principal: String): PrincipalType? = when {
        principal.startsWith(USERS) && principal.length > USERS.length -> PrincipalType.USER
        principal.startsWith(GROUPS) && principal.length > GROUPS.length -> PrincipalType.GROUP
        else -> null
    }

    /**
     * The share principal of a principal collection href (`/remote.php/dav/principals/users/alice/`, also with a sub path),
     * null if it is neither a user nor a group principal or has a dot segment.
     */
    fun ofHref(href: String): String? {
        val key = Principals.key(href) ?: return null
        val principal = PREFIX + key.removePrefix("/")
        return principal.takeIf { typeOf(it) != null && principal.count { c -> c == '/' } == 2 }
    }

    /** The id part (still URL-encoded), used as a fallback name. */
    fun idOf(principal: String): String = principal.trimEnd('/').substringAfterLast('/')
}

/**
 * One share of an own calendar as `oc:invite` lists it (owner view; a sharee sees an empty list).
 *
 * @property principal the `d:href` exactly as sent, for example `principal:principals/users/bob`; send it unchanged to
 *   change or remove the share.
 * @property commonName `oc:common-name`, null if missing.
 * @property readWrite `oc:access` holds `oc:read-write`; otherwise read only.
 */
data class RemoteShare(val principal: String, val commonName: String?, val readWrite: Boolean) {
    /** USER or GROUP from the principal, null for other kinds. */
    val type: PrincipalType? get() = SharePrincipal.typeOf(principal)

    override fun toString(): String = "RemoteShare(type=$type, readWrite=$readWrite)"
}

/** One `oc:set` of a sharing request: share with [principal], read and write when [readWrite], else read only. */
data class ShareSet(val principal: String, val readWrite: Boolean) {
    override fun toString(): String = "ShareSet(readWrite=$readWrite)"
}

/**
 * A hit of the principal search (`principal-property-search`, FR-01).
 *
 * @property principal the share principal ([SharePrincipal]), ready for [ShareSet].
 * @property displayName `d:displayname`, null if missing.
 * @property email `s:email-address` of a user, null if missing.
 */
data class PrincipalMatch(val principal: String, val displayName: String?, val type: PrincipalType, val email: String?) {
    override fun toString(): String = "PrincipalMatch(type=$type)"
}

/**
 * A subscription in the calendar home (FR-04): a child with `resourcetype` `cs:subscribed` in a listing without the
 * webcal caching header.
 *
 * @property href canonical collection href, with trailing slash.
 * @property source `cs:source` (the subscribed ICS address), null if missing.
 * @property colorRgb `0xRRGGBB` or null.
 * @property refreshRate `ic:refreshrate` as sent (an ISO 8601 duration such as `PT6H`), null if missing.
 */
data class RemoteSubscription(
    val href: String,
    val displayName: String?,
    val source: String?,
    val colorRgb: Int?,
    val order: Int?,
    val refreshRate: String?,
) {
    override fun toString(): String = "RemoteSubscription(source=${source != null})"
}
