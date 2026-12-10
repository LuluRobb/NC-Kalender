package de.lulurobb.nckalender.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import de.lulurobb.nckalender.viewlogic.color.ColorMath

/**
 * All colour tokens of DESIGN.md 3.1, light and dark (DA-01, DA-02). Screens and components use these through
 * [NcTheme.colors] and never read Material roles directly (9.3). Names follow the CSS variables
 * (`--label-2` is [label2]). Tokens that carry transparency (bars, fills, press) keep it like the design.
 */
@Immutable
data class NcColors(
    val isDark: Boolean,
    /** App background (`--bg`). */
    val bg: Color,
    /** Background of screens with groups (`--bg-grouped`), same value as [bg] in both themes. */
    val bgGrouped: Color,
    /** Groups, fields, account card (`--group`, `--surface`). */
    val group: Color,
    /** Translucent bar material (`--bar`): top bar, navigation bar, footer bar (drawer and sheets are opaque, see `BarSurface`). */
    val bar: Color,
    /** Opaque fallback of [bar] (`--bar-solid`). */
    val barSolid: Color,
    /** Reserve token (`--glass-thick`), currently unused. */
    val glassThick: Color,
    /** Opaque surface of dialogs, menus and suggestion lists (`--glass-solid`). */
    val glassSolid: Color,
    val label: Color,
    val label2: Color,
    val label3: Color,
    /** Outlines of switcher, chips, switch and outline buttons. */
    val outline: Color,
    /** Separator lines. */
    val sep: Color,
    /** Hour lines. */
    val grid: Color,
    /** Half hour lines. */
    val gridHalf: Color,
    /** Grey areas for pills, pressed state and hints (20 / 12 / 7 % light, 36 / 24 / 14 % dark). */
    val fill: Color,
    val fill2: Color,
    val fill3: Color,
    /** Alpha of the ripple while pressing (10 % light, 12 % dark); the ripple colour is the content colour. */
    val press: Color,
    val accent: Color,
    val accentFill: Color,
    val accentSoft: Color,
    val dayCircle: Color,
    val dayInk: Color,
    val onAccent: Color,
    /** Now line and now marker, always red (AN-13). */
    val now: Color,
    val danger: Color,
    val warning: Color,
    /** Notice area of a warning: [warning] at 14 %. */
    val warningSoft: Color,
    val positive: Color,
    /** Snackbar and tooltip surface (`--inverse`). */
    val inverse: Color,
    val onInverse: Color,
    val inverseAccent: Color,
    /** Dimming behind drawer, sheets and dialogs (32 % light, 50 % dark). */
    val scrim: Color,
    /** Share of the surface mixed into past events (AN-15), 35 %. */
    val pastFade: Float,
    /**
     * Accent for text and icons on bg, group, dialog and `accent-soft` surfaces: the accent darkened (light) or lightened
     * (dark) until it reaches 4.5:1 on all of them, see `AccentColors.accentInk`. Use it instead of [accent] for text.
     */
    val accentInk: Color = accent,
    /** Text on [warning] surfaces (the warning sync hint): white or dark, whichever reads better (DA-06 rule). */
    val onWarning: Color = Color.White,
    /**
     * Denser variant of [bar] for the navigation bar, where tall coloured blocks sit right behind it: 94 % light, 92 %
     * dark. A deviation from DESIGN 3.4 (review decision of 09.12.2026): at 90 % the events showed as coloured clouds.
     * Drawer and sheets are opaque `glass-solid` (see `BarSurface`).
     */
    val overlayBar: Color = bar,
) {
    companion object {
        /** The token set for [dark] with the given accent colours (see [AccentPalette]). */
        fun of(dark: Boolean, accent: AccentColors): NcColors = if (dark) dark(accent) else light(accent)

        fun light(accent: AccentColors): NcColors = NcColors(
            isDark = false,
            bg = Color(0xFFFFFFFF),
            bgGrouped = Color(0xFFFFFFFF),
            group = Color(0xFFF3F3F6),
            bar = Color(0xE6FFFFFF),
            barSolid = Color(0xFFFFFFFF),
            glassThick = Color(0xE6FAFAFC),
            glassSolid = Color(0xFFF7F7F9),
            label = Color(0xFF1B1B1F),
            label2 = Color(0xFF5F636B),
            label3 = Color(0xFF8E9099),
            outline = Color(0xFFC4C6CF),
            sep = Color(0xFFE4E4EA),
            grid = Color(0xFFECECF0),
            gridHalf = Color(0xFFF4F4F7),
            fill = Color(0x33787880),
            fill2 = Color(0x1F787880),
            fill3 = Color(0x12787880),
            press = Color(0x1A1B1B1F),
            accent = Color(accent.accent),
            accentFill = Color(accent.accentFill),
            accentSoft = Color(accent.accentSoft),
            dayCircle = Color(accent.dayCircle),
            dayInk = Color(accent.dayInk),
            onAccent = Color(0xFFFFFFFF),
            now = Color(0xFFE5322D),
            danger = Color(0xFFC62828),
            warning = Color(0xFFB25000),
            warningSoft = Color(0x24B25000),
            positive = Color(0xFF1E8A3C),
            inverse = Color(0xFF2F3033),
            onInverse = Color(0xFFF1F0F4),
            inverseAccent = Color(0xFF9CCBFF),
            scrim = Color(0x52000000),
            pastFade = PAST_FADE,
            accentInk = Color(accent.accentInk),
            onWarning = Color(ColorMath.inkFor(0xFFB25000.toInt())),
            overlayBar = Color(0xF0FFFFFF),
        )

        fun dark(accent: AccentColors): NcColors = NcColors(
            isDark = true,
            bg = Color(0xFF121212),
            bgGrouped = Color(0xFF121212),
            group = Color(0xFF1E1E1E),
            bar = Color(0xE0121212),
            barSolid = Color(0xFF121212),
            glassThick = Color(0xE6202022),
            glassSolid = Color(0xFF262628),
            label = Color(0xFFE6E6EA),
            label2 = Color(0xFFA9ACB3),
            label3 = Color(0xFF72757D),
            outline = Color(0xFF44474E),
            sep = Color(0xFF2A2A2D),
            grid = Color(0xFF222224),
            gridHalf = Color(0xFF1A1A1C),
            fill = Color(0x5C787880),
            fill2 = Color(0x3D787880),
            fill3 = Color(0x24787880),
            press = Color(0x1FFFFFFF),
            accent = Color(accent.accent),
            accentFill = Color(accent.accentFill),
            accentSoft = Color(accent.accentSoft),
            dayCircle = Color(accent.dayCircle),
            dayInk = Color(accent.dayInk),
            onAccent = Color(0xFFFFFFFF),
            now = Color(0xFFFF5A52),
            danger = Color(0xFFFF6B63),
            warning = Color(0xFFFF9F0A),
            warningSoft = Color(0x24FF9F0A),
            positive = Color(0xFF30D158),
            inverse = Color(0xFFE4E2E6),
            onInverse = Color(0xFF303033),
            inverseAccent = Color(0xFF0878BA),
            scrim = Color(0x80000000),
            pastFade = PAST_FADE,
            accentInk = Color(accent.accentInk),
            onWarning = Color(ColorMath.inkFor(0xFFFF9F0A.toInt())),
            overlayBar = Color(0xEB121212),
        )

        private const val PAST_FADE = 0.35f
    }
}
