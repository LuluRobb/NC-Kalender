package de.lulurobb.nckalender.remote.login

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/** Result of [ServerAddress.normalize]. The core maps the problems to `SetupError` (EMPTY_ADDRESS, HTTPS_REQUIRED, INVALID_ADDRESS). */
sealed interface AddressCheck {
    /** [baseUrl] is https, has no trailing slash and keeps a sub path such as `/nextcloud`. */
    data class Valid(val baseUrl: String) : AddressCheck

    data object Empty : AddressCheck

    /** The input names plain http (SE-01). It is refused, never upgraded. */
    data object HttpsRequired : AddressCheck

    data object Invalid : AddressCheck
}

/** Normalizes what the user types as server address (KO-02, SE-01, architektur 7.2 step 1). */
object ServerAddress {

    private val schemePattern = Regex("^([A-Za-z][A-Za-z0-9+.-]*)://(.*)$")
    private val strippedSegments = setOf("", "login", "index.php")

    /**
     * - Surrounding blanks are removed; blanks inside the address make it invalid.
     * - Without a scheme `https://` is put in front. A plain http scheme is refused ([AddressCheck.HttpsRequired]),
     *   any other scheme is invalid.
     * - User name, password, query and fragment are not allowed: credentials in an address would end up in
     *   stored URLs (SE-02).
     * - Trailing `/`, `/index.php` and `/login` are removed (repeatedly, so `/index.php/login` goes too);
     *   a sub path such as `/nextcloud` stays.
     */
    fun normalize(input: String): AddressCheck {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return AddressCheck.Empty
        if (trimmed.any { it.isWhitespace() }) return AddressCheck.Invalid

        val match = schemePattern.matchEntire(trimmed)
        val withoutScheme = if (match != null) {
            when (match.groupValues[1].lowercase(Locale.ROOT)) {
                "https" -> match.groupValues[2]
                "http" -> return AddressCheck.HttpsRequired
                else -> return AddressCheck.Invalid
            }
        } else {
            if (trimmed.contains("://")) return AddressCheck.Invalid
            trimmed
        }

        if (withoutScheme.startsWith("/")) return AddressCheck.Invalid
        val url = "https://$withoutScheme".toHttpUrlOrNull() ?: return AddressCheck.Invalid
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) {
            return AddressCheck.Invalid
        }
        val segments = url.encodedPathSegments.toMutableList()
        while (segments.isNotEmpty() && segments.last().lowercase(Locale.ROOT) in strippedSegments) {
            segments.removeAt(segments.lastIndex)
        }
        val base = url.newBuilder().encodedPath("/" + segments.joinToString("/")).build()
        return AddressCheck.Valid(base.asBaseString())
    }
}

/** The address without a trailing slash. */
internal fun HttpUrl.asBaseString(): String = toString().trimEnd('/')

/** Parses [text] as an https address without credentials, query or fragment, or returns null. */
internal fun parseHttpsBase(text: String): HttpUrl? {
    val url = text.toHttpUrlOrNull() ?: return null
    return url.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null }
}

/** Appends path segments, e.g. `index.php/login/v2`, to a base address that may carry a sub path. */
internal fun HttpUrl.child(path: String): HttpUrl = newBuilder().addPathSegments(path).build()
