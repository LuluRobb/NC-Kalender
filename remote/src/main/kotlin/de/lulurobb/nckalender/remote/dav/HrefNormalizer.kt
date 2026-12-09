package de.lulurobb.nckalender.remote.dav

import java.io.ByteArrayOutputStream

/**
 * Brings every href into one canonical form (architektur 7.1, m3).
 *
 * The server writes the same address differently in different answers (sync-collection and multiget may encode
 * `@`, spaces or umlauts differently). Stored, compared and used for requests is only the canonical form, so no
 * duplicates arise under `UNIQUE(calendar_id, href)`.
 *
 * Form: only the path (scheme, host, query and fragment are dropped, which also keeps requests on the account's
 * server); the path is split at `/`; each segment is percent-decoded to bytes and encoded again byte by byte,
 * leaving only the RFC 3986 unreserved characters (letters, digits, `-`, `.`, `_`, `~`) as they are and writing
 * everything else as `%XX` with upper-case hex digits. A trailing slash stays (collections). Invalid percent
 * sequences are kept as data (`%` becomes `%25`). The segments `.` and `..` are refused, see [normalizeOrNull].
 */
object HrefNormalizer {

    private const val HEX = "0123456789ABCDEF"

    /**
     * The canonical form. Throws [IllegalArgumentException] (fixed message) for an href with a `.` or `..` segment, also
     * when it is written as `%2E%2E`: OkHttp would resolve such a segment and the client would request another path with
     * credentials, and two keys could name one address. Use [normalizeOrNull] for hrefs that come from a server.
     */
    fun normalize(href: String): String =
        normalizeOrNull(href) ?: throw IllegalArgumentException("href with a dot segment")

    /** The canonical form, or null for an href with a `.` or `..` segment. */
    fun normalizeOrNull(href: String): String? {
        val path = pathOf(href.trim())
        val segments = path.split('/').map { encodeSegment(it) }
        if (segments.any { it == "." || it == ".." }) return null
        return segments.joinToString("/").let { if (it.startsWith("/")) it else "/$it" }
    }

    /** A collection href: canonical, with a trailing slash. */
    fun asCollection(normalized: String): String = if (normalized.endsWith("/")) normalized else "$normalized/"

    /** The same address without a trailing slash, for comparing a collection href with others. */
    fun withoutTrailingSlash(normalized: String): String = if (normalized.length > 1) normalized.trimEnd('/') else normalized

    /** Drops scheme and authority, query and fragment. */
    private fun pathOf(href: String): String {
        var rest = href.substringBefore('#').substringBefore('?')
        val schemeEnd = rest.indexOf("://")
        if (schemeEnd > 0 && rest.substring(0, schemeEnd).all { it.isLetterOrDigit() || it in "+-." }) {
            val afterAuthority = rest.indexOf('/', schemeEnd + 3)
            rest = if (afterAuthority < 0) "/" else rest.substring(afterAuthority)
        }
        return rest
    }

    private fun encodeSegment(segment: String): String {
        val bytes = decodeToBytes(segment)
        val out = StringBuilder(bytes.size + 8)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            val c = v.toChar()
            if (v < 0x80 && (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '.' || c == '_' || c == '~')) {
                out.append(c)
            } else {
                out.append('%').append(HEX[v shr 4]).append(HEX[v and 0x0F])
            }
        }
        return out.toString()
    }

    /** Percent-decodes to bytes; characters outside ASCII are taken as UTF-8. */
    private fun decodeToBytes(segment: String): ByteArray {
        val out = ByteArrayOutputStream(segment.length)
        var i = 0
        while (i < segment.length) {
            val ch = segment[i]
            if (ch == '%' && i + 2 < segment.length && hexValue(segment[i + 1]) >= 0 && hexValue(segment[i + 2]) >= 0) {
                out.write(hexValue(segment[i + 1]) * 16 + hexValue(segment[i + 2]))
                i += 3
            } else {
                // A surrogate pair must stay together; String.codePointAt handles it.
                val cp = segment.codePointAt(i)
                out.write(String(Character.toChars(cp)).toByteArray(Charsets.UTF_8))
                i += Character.charCount(cp)
            }
        }
        return out.toByteArray()
    }

    private fun hexValue(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}
