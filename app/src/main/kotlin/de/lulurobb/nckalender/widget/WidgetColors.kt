package de.lulurobb.nckalender.widget

import de.lulurobb.nckalender.ui.theme.AccentColors
import de.lulurobb.nckalender.ui.theme.AccentPalette
import de.lulurobb.nckalender.ui.theme.SystemAccentTones

/**
 * The colours of the widgets (DESIGN 3 and 6.13): the surface `--bg` at 92 percent, the label colours and the accent fill of
 * today's circle, for the light and the dark theme. Values as ARGB integers, so the Glance views and the preview of the
 * gallery draw the same colours. The theme follows the device mode: a widget is drawn by the launcher, which gives
 * no way to ask for the app's own theme setting cheaply (the day/night pair of a Glance colour is resolved there).
 */
data class WidgetPalette(
    val surface: Int,
    val label: Int,
    val label2: Int,
    val label3: Int,
    val accentFill: Int,
    /** Text on [accentFill]. */
    val onAccent: Int,
) {
    companion object {
        private const val SURFACE_ALPHA = 0xEB000000.toInt()

        fun of(dark: Boolean, tones: SystemAccentTones?): WidgetPalette {
            val accent: AccentColors = AccentPalette.derive(dark, tones)
            return if (dark) {
                WidgetPalette(
                    surface = (AccentPalette.BG_DARK and 0x00FFFFFF) or SURFACE_ALPHA,
                    label = 0xFFE6E6EA.toInt(),
                    label2 = 0xFFA9ACB3.toInt(),
                    label3 = 0xFF72757D.toInt(),
                    accentFill = accent.accentFill,
                    onAccent = 0xFFFFFFFF.toInt(),
                )
            } else {
                WidgetPalette(
                    surface = (AccentPalette.BG_LIGHT and 0x00FFFFFF) or SURFACE_ALPHA,
                    label = 0xFF1B1B1F.toInt(),
                    label2 = 0xFF5F636B.toInt(),
                    label3 = 0xFF8E9099.toInt(),
                    accentFill = accent.accentFill,
                    onAccent = 0xFFFFFFFF.toInt(),
                )
            }
        }
    }
}
