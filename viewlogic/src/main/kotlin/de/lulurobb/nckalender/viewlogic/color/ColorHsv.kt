package de.lulurobb.nckalender.viewlogic.color

import java.util.Locale
import kotlin.math.roundToInt

/**
 * HSV and hex conversions for the custom colour picker. Pure Kotlin on opaque ARGB integers, no Android classes, so the
 * picker logic can be tested on the JVM.
 */
object ColorHsv {

    /** Hue, saturation and value of [argb] (alpha ignored) as `[h, s, v]` with h in 0..360 (360 excluded), s and v in 0..1. */
    fun toHsv(argb: Int): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val hue = when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }
        val h = if (hue < 0f) hue + 360f else hue
        val s = if (max == 0f) 0f else delta / max
        return floatArrayOf(if (h >= 360f) 0f else h, s, max)
    }

    /** The opaque ARGB colour for hue [h] (degrees, wraps), saturation [s] and value [v] (both clamped to 0..1). */
    fun fromHsv(h: Float, s: Float, v: Float): Int {
        val sat = s.coerceIn(0f, 1f)
        val value = v.coerceIn(0f, 1f)
        val hue = ((h % 360f) + 360f) % 360f
        val sector = hue / 60f
        val chroma = value * sat
        val x = chroma * (1f - kotlin.math.abs(sector % 2f - 1f))
        val m = value - chroma
        val (r, g, b) = when (sector.toInt()) {
            0 -> Triple(chroma, x, 0f)
            1 -> Triple(x, chroma, 0f)
            2 -> Triple(0f, chroma, x)
            3 -> Triple(0f, x, chroma)
            4 -> Triple(x, 0f, chroma)
            else -> Triple(chroma, 0f, x)
        }
        fun channel(f: Float) = ((f + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }

    /**
     * Reads `#RRGGBB` or `RRGGBB` (surrounding blanks ignored, any case) as an opaque ARGB colour. Anything else, also three
     * or eight digits, gives null.
     */
    fun parseHex(text: String): Int? {
        val trimmed = text.trim()
        val digits = if (trimmed.startsWith("#")) trimmed.substring(1) else trimmed
        if (digits.length != 6 || !digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val rgb = digits.toIntOrNull(16) ?: return null
        return (0xFF shl 24) or rgb
    }

    /** `#RRGGBB` in upper case (alpha dropped). */
    fun formatHex(argb: Int): String = String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF)
}
