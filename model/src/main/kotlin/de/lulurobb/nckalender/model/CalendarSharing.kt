package de.lulurobb.nckalender.model

/**
 * Whom a calendar is shared with (FR-01): a Nextcloud user or a Nextcloud group. [OTHER] is any other kind of share (a team,
 * an e-mail address, a remote user): listed, but only changeable in the web calendar (S2-5 review m5).
 */
enum class ShareeType { USER, GROUP, OTHER }

/**
 * Share principals as the server compares them (S2-5 review m1): Nextcloud URL-decodes the id like PHP `urldecode`, so `+`,
 * `%20` and a plain space are the same character.
 */
object SharePrincipals {
    /** [text] with percent escapes decoded and `+` read as a space; unchanged if it is not valid escaping. */
    fun decode(text: String): String = try {
        java.net.URLDecoder.decode(text, Charsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        text
    }

    /** True if both name the same principal, whatever escaping was used. */
    fun same(a: String, b: String): Boolean = decode(a.trimEnd('/')) == decode(b.trimEnd('/'))

    /** A readable name from the principal itself: the decoded id (last segment), without a `mailto:` prefix. */
    fun nameOf(principal: String): String =
        decode(principal.trimEnd('/').substringAfterLast('/')).removePrefix("mailto:").ifBlank { principal }
}

/**
 * One share of an own calendar as the server reports it (FR-02).
 *
 * @property principal the server's share principal (`principal:principals/users/<id>` or `.../groups/<id>`); it
 *   identifies the share for changes and removal.
 * @property name the display name, or the id when the server sends none.
 * @property readWrite "Lesen und schreiben"; false is "Nur lesen".
 */
data class CalendarShare(val principal: String, val name: String, val type: ShareeType, val readWrite: Boolean)

/**
 * A hit of the sharee search (FR-01).
 *
 * @property detail the e-mail address of a user if the server sends one, else null.
 */
data class ShareeCandidate(val principal: String, val name: String, val type: ShareeType, val detail: String? = null)

/**
 * Result of reading or changing the shares of a calendar (FR-01, FR-02, KA-06).
 *
 * @property shares the shares as the server reports them after the action (read again after every change); empty when
 *   [result] is not DONE.
 * @property notApplied the server answered "done" but the re-read list does not show the change (the server silently skips
 *   unknown users and groups): the UI says "konnte nicht geteilt werden" and shows [shares] as they really are.
 */
data class SharesResult(
    val result: CalendarActionResult,
    val shares: List<CalendarShare> = emptyList(),
    val notApplied: Boolean = false,
)

/** Result of a sharee search (FR-01): [candidates] is empty unless [result] is DONE. */
data class ShareeSearchResult(val result: CalendarActionResult, val candidates: List<ShareeCandidate> = emptyList()) {
    companion object {
        /** Shortest search text that is sent to the server (FR-01). */
        const val MIN_LENGTH = 2
    }
}

/**
 * The address of a new subscription (FR-05, DESIGN 6.15): what the user typed, made into the form Nextcloud stores.
 * The app itself never loads this address (SE-03); the server does.
 */
object SubscriptionAddress {
    /** Longest address that is accepted. */
    const val MAX_LENGTH = 2000

    private val schemeRegex = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://(.*)$")

    /**
     * `webcal://` and `webcals://` become `https://`, `https://` stays, an address without a scheme gets `https://`. Null for
     * anything else: blank, `http://` (product decision S2-5: only encrypted addresses), other schemes, no host, spaces or control characters, user and password
     * in the address (they would be stored and shown in clear), longer than [MAX_LENGTH].
     */
    fun normalize(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty() || text.length > MAX_LENGTH || text.any { it.isWhitespace() || it.isISOControl() }) return null
        val match = schemeRegex.find(text)
        val (scheme, rest) = if (match == null) "https" to text else match.groupValues[1].lowercase() to match.groupValues[2]
        val target = when (scheme) {
            "webcal", "webcals", "https" -> "https"
            else -> return null
        }
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if ('@' in authority) return null
        val ipv6 = authority.startsWith("[")
        val host = if (ipv6) authority.substringBefore(']', "") + "]" else authority.substringBefore(':')
        val port = if (ipv6) authority.substringAfter(']', "").removePrefix(":") else authority.substringAfter(':', "")
        if (host.length < (if (ipv6) 3 else 1) || host.startsWith(".") || host.endsWith(".")) return null
        if (!ipv6 && host.any { !(it.isLetterOrDigit() || it == '.' || it == '-' || it == '_') }) return null
        if (port.length > 5 || port.any { !it.isDigit() } || (port.isEmpty() && authority.endsWith(":"))) return null
        return "$target://$rest"
    }

    /**
     * A name for the dialog when the user typed none: the last path segment without `.ics` (percent escapes decoded), else
     * the host. Null for an address [normalize] refuses.
     */
    fun suggestedName(address: String): String? {
        val normalized = normalize(address) ?: return null
        val rest = normalized.substringAfter("://").substringBefore('?').substringBefore('#')
        val segment = rest.substringAfter('/', "").trimEnd('/').substringAfterLast('/')
        val decoded = SharePrincipals.decode(segment).removeSuffix(".ics").removeSuffix(".ICS").replace('_', ' ').trim()
        return decoded.takeIf { it.isNotEmpty() && it.none(Char::isISOControl) } ?: rest.substringBefore('/').substringBefore(':')
    }
}
