package de.lulurobb.nckalender.remote.http

/**
 * Builds the User-Agent header that is sent with every request (architektur 7.1).
 *
 * Nextcloud stores the raw header as the name of the app password and shows it as "device" in the security
 * settings (prototyp-ergebnisse 1), so it must help the user to recognise the phone and must carry no server data.
 */
object UserAgent {

    /** Nextcloud truncates device names to 128 characters. */
    const val MAX_LENGTH = 128

    private const val PRODUCT = "NC Kalender"

    private const val OSM_CONTACT = " (+https://github.com/LuluRobb/NC-Kalender)"

    /**
     * Form: `NC Kalender/<versionName> (Android <release>; <model>)`.
     *
     * Every part is cleaned: only printable ASCII (0x20 to 0x7E) is kept, everything else becomes `_`, because
     * OkHttp rejects other characters in header values. A blank part becomes `unknown`. The result is cut to
     * [MAX_LENGTH] characters in total.
     */
    fun build(versionName: String, androidRelease: String, deviceModel: String): String {
        val text = "$PRODUCT/${clean(versionName)} (Android ${clean(androidRelease)}; ${clean(deviceModel)})"
        return text.take(MAX_LENGTH)
    }

    /**
     * User-Agent for the OpenStreetMap services (TE-03): the reduced form `NC Kalender/<versionName>` plus the address of the
     * project, which the Nominatim usage policy asks for (an identifying application name). No device data and no e-mail address.
     */
    fun openStreetMap(appUserAgent: String): String = OkHttpFactory.reduced(appUserAgent) + OSM_CONTACT

    /** True for a non-empty value of printable ASCII only (0x20 to 0x7E), which OkHttp accepts as a header value. */
    fun isValid(userAgent: String): Boolean = userAgent.isNotEmpty() && userAgent.all { it.code in 0x20..0x7E }

    /** Replaces every character outside 0x20..0x7E by `_` and trims blanks at both ends. */
    internal fun clean(part: String): String {
        val cleaned = buildString {
            for (ch in part) append(if (ch.code in 0x20..0x7E) ch else '_')
        }.trim()
        return cleaned.ifEmpty { "unknown" }
    }
}
