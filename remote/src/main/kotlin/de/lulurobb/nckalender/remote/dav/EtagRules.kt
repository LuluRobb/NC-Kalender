package de.lulurobb.nckalender.remote.dav

/**
 * Which ETag header values the client believes (architektur 7.1, prototyp-ergebnisse 2).
 *
 * The ETag in the XML (`getetag`) is the reference. The header of a PUT or GET answer is used only if it is strong
 * (no `W/`), in quotes and not visibly altered by a reverse proxy (compression adds a suffix such as `-gzip`).
 * Anything else gives null and the caller reloads the object.
 */
internal object EtagRules {

    private val proxySuffixes = listOf("-gzip", "-br", "-deflate", "-zstd")

    fun usableHeader(value: String?): String? {
        val etag = value?.trim() ?: return null
        if (etag.length < 3 || !etag.startsWith("\"") || !etag.endsWith("\"")) return null
        val inner = etag.substring(1, etag.length - 1)
        if ('"' in inner) return null
        if (proxySuffixes.any { inner.endsWith(it, ignoreCase = true) }) return null
        return etag
    }

    /** A value that OkHttp may send in a header: printable ASCII only. */
    fun sendable(etag: String): Boolean = etag.isNotEmpty() && etag.all { it.code in 0x20..0x7E }
}
