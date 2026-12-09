package de.lulurobb.nckalender.ui.theme

import de.lulurobb.nckalender.viewlogic.color.ColorMath
import kotlin.math.roundToInt

/**
 * The accent colours of one theme (DA-01). All values are ARGB integers. [accentSoft] and [dayCircle] carry
 * their transparency like the CSS tokens of the design (`color-mix` with transparent), so they work on every
 * surface; [dayInk] is chosen against [dayCircle] over the app background.
 */
data class AccentColors(
    /** Accent for text, lines and icons. */
    val accent: Int,
    /** Fill of buttons, the switch and today's circle, text on it is white. */
    val accentFill: Int,
    /** Tint of the selected segment, the navigation indicator and selected chips. */
    val accentSoft: Int,
    /** Tinted circle of the selected day in the month and of the day number in the agenda head. */
    val dayCircle: Int,
    /** Digits on [dayCircle]. */
    val dayInk: Int,
    /**
     * Accent text and icons on every surface the design puts them on: the app background, groups, dialogs and the
     * `accent-soft` tint over them (selected segment, selected chip, tonal button, avatar). At least 4.5:1 on
     * all of them (DESIGN 1 principle 6 wins over the single token value [accent]).
     */
    val accentInk: Int = accent,
)

/** The system accent tones (Material tone 40 and 80 of the system palette), as read from the device. */
data class SystemAccentTones(val tone40: Int, val tone80: Int)

/**
 * Derives the accent colours of DESIGN.md 3.1 from the system accent tones (DA-01, 9.5). Pure functions, so the
 * contrast rules are tested on the JVM.
 *
 * - Light: [AccentColors.accent] = tone 40, [AccentColors.accentFill] = tone 40, soft = accent 14 %, day circle =
 *   accent 18 %, day ink = accent mixed 80:20 with black.
 * - Dark: accent = tone 80, fill = tone 40, soft = accent 22 %, day circle = soft, day ink = accent.
 * - Without a readable system colour: blue (`#0878BA` light, `#29AEF7` dark).
 * - The text colours are darkened (light) or lightened (dark) in steps until they reach 4.5:1 on the app
 *   background, so that a pale system accent cannot make text unreadable.
 */
object AccentPalette {

    /** Contrast ratio the accent text colours must reach (WCAG AA for normal text). */
    const val MIN_CONTRAST: Double = 4.5

    const val DEFAULT_TONE_40: Int = 0xFF0878BA.toInt()
    const val DEFAULT_TONE_80: Int = 0xFF29AEF7.toInt()

    private const val BLACK: Int = 0xFF000000.toInt()
    private const val WHITE: Int = 0xFFFFFFFF.toInt()
    private const val STEP = 0.04

    /** App background (token `bg`) light and dark, the surface the contrast is checked against. */
    const val BG_LIGHT: Int = 0xFFFFFFFF.toInt()
    const val BG_DARK: Int = 0xFF121212.toInt()

    /** Group surface (token `group`) and opaque dialog surface (token `glass-solid`), light and dark. */
    const val GROUP_LIGHT: Int = 0xFFF3F3F6.toInt()
    const val GROUP_DARK: Int = 0xFF1E1E1E.toInt()
    const val GLASS_LIGHT: Int = 0xFFF7F7F9.toInt()
    const val GLASS_DARK: Int = 0xFF262628.toInt()

    private const val SOFT_LIGHT = 0.14
    private const val SOFT_DARK = 0.22

    /** The default blue tones, used without a system accent. */
    val DEFAULT_TONES: SystemAccentTones = SystemAccentTones(DEFAULT_TONE_40, DEFAULT_TONE_80)

    /** Accent colours for the theme. [tones] null = the default blue. */
    fun derive(dark: Boolean, tones: SystemAccentTones?): AccentColors {
        val usable = tones?.takeIf { isUsable(it.tone40) && isUsable(it.tone80) } ?: DEFAULT_TONES
        return if (dark) deriveDark(usable) else deriveLight(usable)
    }

    private fun isUsable(color: Int): Boolean = (color ushr 24) == 0xFF

    private fun opaque(color: Int): Int = color or (0xFF shl 24)

    private fun withAlpha(color: Int, alpha: Double): Int =
        ((alpha * 255).roundToInt().coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)

    /** [fg] with [alpha] over the opaque [bg]. */
    private fun composite(fg: Int, alpha: Double, bg: Int): Int = ColorMath.mix(bg, opaque(fg), alpha)

    private fun deriveLight(tones: SystemAccentTones): AccentColors {
        val bg = BG_LIGHT
        // Fill carries white text: darken until white on it reaches the minimum.
        val fill = towards(tones.tone40, BLACK) { ColorMath.contrastRatio(WHITE, it) >= MIN_CONTRAST }
        // Accent text and day ink must read on the background (and the ink on the tinted circle).
        val accent = towards(tones.tone40, BLACK) { ColorMath.contrastRatio(it, bg) >= MIN_CONTRAST }
        val circle = withAlpha(accent, 0.18)
        val circleOnBg = composite(accent, 0.18, bg)
        val ink = towards(ColorMath.mix(accent, BLACK, 0.2), BLACK) {
            ColorMath.contrastRatio(it, circleOnBg) >= MIN_CONTRAST
        }
        val surfaces = listOf(bg, GROUP_LIGHT, GLASS_LIGHT, composite(accent, SOFT_LIGHT, bg), composite(accent, SOFT_LIGHT, GROUP_LIGHT))
        val accentInk = towards(accent, BLACK) { color -> surfaces.all { ColorMath.contrastRatio(color, it) >= MIN_CONTRAST } }
        return AccentColors(accent, fill, withAlpha(accent, SOFT_LIGHT), circle, ink, accentInk)
    }

    private fun deriveDark(tones: SystemAccentTones): AccentColors {
        val bg = BG_DARK
        val fill = towards(tones.tone40, BLACK) { ColorMath.contrastRatio(WHITE, it) >= MIN_CONTRAST }
        val accent = towards(tones.tone80, WHITE) { ColorMath.contrastRatio(it, bg) >= MIN_CONTRAST }
        val soft = withAlpha(accent, SOFT_DARK)
        val circleOnBg = composite(accent, SOFT_DARK, bg)
        val ink = towards(accent, WHITE) { ColorMath.contrastRatio(it, circleOnBg) >= MIN_CONTRAST }
        val surfaces = listOf(bg, GROUP_DARK, GLASS_DARK, composite(accent, SOFT_DARK, bg), composite(accent, SOFT_DARK, GROUP_DARK))
        val accentInk = towards(accent, WHITE) { color -> surfaces.all { ColorMath.contrastRatio(color, it) >= MIN_CONTRAST } }
        return AccentColors(accent, fill, soft, soft, ink, accentInk)
    }

    /** Moves [start] towards [target] in small steps until [ok] holds (or the target is reached). */
    private fun towards(start: Int, target: Int, ok: (Int) -> Boolean): Int {
        var fraction = 0.0
        var color = opaque(start)
        while (!ok(color) && fraction < 1.0) {
            fraction += STEP
            color = ColorMath.mix(opaque(start), target, fraction)
        }
        return color
    }

    /**
     * The colour a transparent token has when it lies on [background] (for contrast checks): [color] is an
     * ARGB value with alpha, the result is opaque.
     */
    fun over(color: Int, background: Int): Int {
        val alpha = (color ushr 24) / 255.0
        return ColorMath.mix(opaque(background), opaque(color), alpha)
    }
}
