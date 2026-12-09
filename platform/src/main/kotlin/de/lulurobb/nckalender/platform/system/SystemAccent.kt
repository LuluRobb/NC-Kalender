package de.lulurobb.nckalender.platform.system

import android.content.Context
import android.content.res.Resources

/**
 * The two tones of the system accent colour the theme is built from (DA-01, 9.5), as opaque ARGB values.
 *
 * @property tone40 `system_accent1_600`, accent in the light theme and the fill colour in both.
 * @property tone80 `system_accent1_200`, accent in the dark theme.
 */
data class SystemAccentColors(val tone40: Int, val tone80: Int)

/**
 * Reads the system accent palette of Android 12 and later (DA-01). Whether One UI delivers the palette is open (device);
 * without a usable colour the caller uses the default blue.
 */
object SystemAccent {

    /** The two tones, or null when the system gives no usable colour. */
    fun read(context: Context): SystemAccentColors? = try {
        fromColors(
            tone40 = context.getColor(android.R.color.system_accent1_600),
            tone80 = context.getColor(android.R.color.system_accent1_200),
        )
    } catch (_: Resources.NotFoundException) {
        null
    }

    /** The colours when both are fully opaque (a system palette colour always is), otherwise null. */
    internal fun fromColors(tone40: Int, tone80: Int): SystemAccentColors? =
        SystemAccentColors(tone40, tone80).takeIf { opaque(tone40) && opaque(tone80) }

    private fun opaque(argb: Int): Boolean = (argb ushr 24) == 0xFF
}
