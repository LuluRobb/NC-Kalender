package de.lulurobb.nckalender.ui.theme

import android.content.Context
import android.content.res.Resources

/**
 * Reads the system accent palette of Android 12 and later (DA-01): tone 40 (`system_accent1_600`, light and
 * fill) and tone 80 (`system_accent1_200`, dark). Whether One UI delivers the palette is open (device).
 */
object SystemAccent {

    /** The two tones, or null when the system gives no usable colour (then the default blue applies). */
    fun read(context: Context): SystemAccentTones? = try {
        val tone40 = context.getColor(android.R.color.system_accent1_600)
        val tone80 = context.getColor(android.R.color.system_accent1_200)
        SystemAccentTones(tone40, tone80).takeIf { (tone40 ushr 24) == 0xFF && (tone80 ushr 24) == 0xFF }
    } catch (_: Resources.NotFoundException) {
        null
    }
}
