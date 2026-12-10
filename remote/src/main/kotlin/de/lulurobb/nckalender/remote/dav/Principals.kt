package de.lulurobb.nckalender.remote.dav

/**
 * Compares principal hrefs that a server may write in different forms (architektur 7.3): the full path under the
 * DAV root (`/remote.php/dav/principals/users/alice/`), with a sub path (`/nextcloud/remote.php/dav/principals/...`) or
 * bare (`principals/users/alice`). Use it wherever "is this my own calendar" is decided, never plain string equality.
 */
object Principals {

    /**
     * The comparison key: the canonical path from the `principals` segment on, without a trailing slash. If there is no
     * such segment the whole canonical path is used. Null for null, blank or an href with a dot segment.
     */
    fun key(href: String?): String? {
        if (href.isNullOrBlank()) return null
        val normalized = HrefNormalizer.normalizeOrNull(href) ?: return null
        val segments = HrefNormalizer.withoutTrailingSlash(normalized).split('/').filter { it.isNotEmpty() }
        val at = segments.indexOf("principals")
        return "/" + (if (at >= 0) segments.drop(at) else segments).joinToString("/")
    }

    /** True if both hrefs name the same principal. Unknown (null or unreadable) is never the same. */
    fun sameAs(first: String?, second: String?): Boolean {
        val a = key(first) ?: return false
        return a == key(second)
    }
}
