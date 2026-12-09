package de.lulurobb.nckalender.viewlogic.color

import kotlin.math.pow
import kotlin.math.roundToInt

/** Colour calculations on ARGB integers (DA-06, AN-15). Pure functions, WCAG 2.x formulas. */
object ColorMath {

    /** Text colour on dark backgrounds: white. */
    const val INK_LIGHT: Int = 0xFFFFFFFF.toInt()

    /** Text colour on light backgrounds (`#1C1C1E`). */
    const val INK_DARK: Int = 0xFF1C1C1E.toInt()

    /** Pure black: the text colour where neither white nor [INK_DARK] reaches 4.5:1 (mid-tone colours). */
    const val INK_BLACK: Int = 0xFF000000.toInt()

    /** Minimum contrast of the text on an event fill (WCAG AA for normal text). */
    private const val MIN_INK_CONTRAST: Double = 4.5

    /** Share of the surface colour mixed into past events (AN-15, DESIGN 3.1). */
    const val PAST_FADE: Double = 0.35

    /** WCAG relative luminance of the colour, alpha ignored. */
    fun relativeLuminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val v = ((argb shr shift) and 0xFF) / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    /** WCAG contrast ratio 1..21 of two colours. */
    fun contrastRatio(a: Int, b: Int): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /**
     * The text colour for an event filled with [background] (DA-06): white or `#1C1C1E`, whichever has the
     * better contrast, white on a tie. If even the better of the two stays below 4.5:1 (mid-tone colours, the worst
     * case is about 4.1:1) the text is black ([INK_BLACK]). So the contrast is at least 4.5:1 for every colour, and
     * the results on all palette colours ([CalendarPalette]) are the same as with the plain two-way choice.
     */
    fun inkFor(background: Int): Int {
        val light = contrastRatio(INK_LIGHT, background)
        val dark = contrastRatio(INK_DARK, background)
        val best = if (light >= dark) INK_LIGHT else INK_DARK
        if (maxOf(light, dark) >= MIN_INK_CONTRAST) return best
        return INK_BLACK
    }

    /** Linear mix in sRGB of all four channels: [fraction] 0 gives [from], 1 gives [to]. */
    fun mix(from: Int, to: Int, fraction: Double): Int {
        val f = fraction.coerceIn(0.0, 1.0)
        var result = 0
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            val c = (a + (b - a) * f).roundToInt().coerceIn(0, 255)
            result = result or (c shl shift)
        }
        return result
    }

    /**
     * Colour or text colour of a past event (AN-15): [fade] of the [surface] mixed in, like the click-dummy
     * (`--past-fade` 35 %). Apply it to the fill and to the ink alike.
     */
    fun fadePast(color: Int, surface: Int, fade: Double = PAST_FADE): Int = mix(color, surface, fade)
}
