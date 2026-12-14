package de.lulurobb.nckalender.viewlogic.color

import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** The two accent tones derived from a server colour: [light] for the light theme, [dark] for the dark theme (ARGB, opaque). */
data class AccentTonePair(val light: Int, val dark: Int)

/** A colour in CIELAB (D65): lightness [l] 0..100 and the axes [a] and [b]. */
data class Lab(val l: Double, val a: Double, val b: Double) {
    /** Chroma of the colour. */
    val chroma: Double get() = hypot(a, b)

    /** Hue angle in degrees 0..360. */
    val hue: Double get() = Math.toDegrees(atan2(b, a)).let { if (it < 0) it + 360.0 else it }
}

/**
 * Accent colour from the server colour (DA-01, DA-07): the colour is brought into the lightness ranges of the
 * accent tones, keeping its hue. Pure functions on ARGB integers, no Android.
 *
 * - Light tone: same hue, L* clamped to [LIGHT_L] (30..50).
 * - Dark tone: same hue, L* clamped to [DARK_L] (65..80).
 * - A tone outside sRGB gets less chroma (bisection) until it fits.
 * - Colours with a chroma below [MIN_CHROMA] (grey, black, white) give null: the caller falls back to the standard
 *   blue.
 * - The tones are meant as `tone40` and `tone80` of the accent derivation, which darkens or lightens them further
 *   to reach 4.5:1 on the surfaces.
 */
object ServerAccent {

    /** Allowed L* range of the light-theme tone. */
    val LIGHT_L: ClosedFloatingPointRange<Double> = 30.0..50.0

    /** Allowed L* range of the dark-theme tone. */
    val DARK_L: ClosedFloatingPointRange<Double> = 65.0..80.0

    /** Colours with less chroma than this count as neutral and give no tones. */
    const val MIN_CHROMA: Double = 10.0

    private const val OPAQUE: Int = 0xFF shl 24

    // D65 reference white.
    private const val XN = 0.95047
    private const val YN = 1.0
    private const val ZN = 1.08883
    private const val EPS = 216.0 / 24389.0
    private const val KAPPA = 24389.0 / 27.0
    private const val GAMUT_TOLERANCE = 0.0005
    private const val BISECTION_STEPS = 24

    /**
     * Parses a CSS colour `#rgb` or `#rrggbb` (case-insensitive) to an opaque ARGB integer. Anything else (no `#`,
     * other lengths such as 8 digits, non-hex characters) gives null.
     */
    fun parseCssHex(text: String): Int? {
        if (text.length != 4 && text.length != 7) return null
        if (text[0] != '#') return null
        val digits = text.substring(1)
        if (!digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val expanded = if (digits.length == 3) digits.map { "$it$it" }.joinToString("") else digits
        return OPAQUE or expanded.toInt(16)
    }

    /** The accent tones for the server colour [argb] (alpha ignored), or null for a neutral colour (chroma below [MIN_CHROMA]). */
    fun tones(argb: Int): AccentTonePair? {
        val lab = toLab(argb)
        val chroma = lab.chroma
        if (chroma < MIN_CHROMA) return null
        val hue = Math.toRadians(lab.hue)
        return AccentTonePair(
            light = fit(argb, lab.l, chroma, hue, LIGHT_L),
            dark = fit(argb, lab.l, chroma, hue, DARK_L),
        )
    }

    private fun fit(original: Int, l: Double, chroma: Double, hue: Double, range: ClosedFloatingPointRange<Double>): Int {
        if (l in range) return OPAQUE or (original and 0x00FFFFFF)
        val target = l.coerceIn(range.start, range.endInclusive)
        fun at(c: Double) = Lab(target, c * cos(hue), c * sin(hue))
        if (inGamut(at(chroma))) return fromLab(at(chroma))
        var low = 0.0
        var high = chroma
        repeat(BISECTION_STEPS) {
            val mid = (low + high) / 2
            if (inGamut(at(mid))) low = mid else high = mid
        }
        return fromLab(at(low))
    }

    /** sRGB (ARGB integer, alpha ignored) to CIELAB D65. */
    fun toLab(argb: Int): Lab {
        val r = linear((argb shr 16) and 0xFF)
        val g = linear((argb shr 8) and 0xFF)
        val b = linear(argb and 0xFF)
        val x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / XN
        val y = (0.2126729 * r + 0.7151522 * g + 0.0721750 * b) / YN
        val z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / ZN
        val fx = labF(x)
        val fy = labF(y)
        val fz = labF(z)
        return Lab(116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz))
    }

    /** CIELAB D65 to an opaque sRGB ARGB integer, channels clamped and rounded. */
    fun fromLab(lab: Lab): Int {
        val (r, g, b) = linearRgb(lab)
        return OPAQUE or (encode(r) shl 16) or (encode(g) shl 8) or encode(b)
    }

    /** CIELAB to LCh (lightness, chroma, hue in degrees). */
    fun toLch(argb: Int): Triple<Double, Double, Double> = toLab(argb).let { Triple(it.l, it.chroma, it.hue) }

    /** LCh (hue in degrees) to an opaque sRGB ARGB integer. */
    fun fromLch(l: Double, c: Double, hueDegrees: Double): Int {
        val h = Math.toRadians(hueDegrees)
        return fromLab(Lab(l, c * cos(h), c * sin(h)))
    }

    private fun inGamut(lab: Lab): Boolean {
        val (r, g, b) = linearRgb(lab)
        return listOf(r, g, b).all { it >= -GAMUT_TOLERANCE && it <= 1.0 + GAMUT_TOLERANCE }
    }

    private fun linearRgb(lab: Lab): Triple<Double, Double, Double> {
        val fy = (lab.l + 16) / 116
        val fx = fy + lab.a / 500
        val fz = fy - lab.b / 200
        val x = labFInverse(fx) * XN
        val y = (if (lab.l > KAPPA * EPS) fy.pow(3) else lab.l / KAPPA) * YN
        val z = labFInverse(fz) * ZN
        return Triple(
            3.2404542 * x - 1.5371385 * y - 0.4985314 * z,
            -0.9692660 * x + 1.8760108 * y + 0.0415560 * z,
            0.0556434 * x - 0.2040259 * y + 1.0572252 * z,
        )
    }

    private fun linear(channel: Int): Double {
        val v = channel / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun encode(linear: Double): Int {
        val c = linear.coerceIn(0.0, 1.0)
        val v = if (c <= 0.0031308) c * 12.92 else 1.055 * c.pow(1 / 2.4) - 0.055
        return (v * 255).roundToInt().coerceIn(0, 255)
    }

    private fun labF(t: Double): Double = if (t > EPS) cbrt(t) else (KAPPA * t + 16) / 116

    private fun labFInverse(f: Double): Double {
        val cubed = f * f * f
        return if (cubed > EPS) cubed else (116 * f - 16) / KAPPA
    }
}
