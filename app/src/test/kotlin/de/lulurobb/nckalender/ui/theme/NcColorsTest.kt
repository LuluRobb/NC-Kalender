package de.lulurobb.nckalender.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import de.lulurobb.nckalender.viewlogic.color.ColorMath
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The token values of DESIGN.md 3.1 and the contrast of the text tokens (DESIGN 1 principle 6). */
class NcColorsTest {

    private val light = NcColors.light(AccentPalette.derive(dark = false, tones = null))
    private val dark = NcColors.dark(AccentPalette.derive(dark = true, tones = null))

    private fun Color.rgb(): Int = toArgb() and 0xFFFFFF

    private fun contrast(a: Color, b: Color) = ColorMath.contrastRatio(a.toArgb(), b.toArgb())

    @Test
    fun `light tokens have the values of the design`() {
        assertEquals(0xFFFFFF, light.bg.rgb())
        assertEquals(0xF3F3F6, light.group.rgb())
        assertEquals(0xFFF7F7F9.toInt(), light.glassSolid.toArgb())
        assertEquals(0x1B1B1F, light.label.rgb())
        assertEquals(0x5F636B, light.label2.rgb())
        assertEquals(0x8E9099, light.label3.rgb())
        assertEquals(0xC4C6CF, light.outline.rgb())
        assertEquals(0xE4E4EA, light.sep.rgb())
        assertEquals(0xECECF0, light.grid.rgb())
        assertEquals(0xF4F4F7, light.gridHalf.rgb())
        assertEquals(0xE5322D, light.now.rgb())
        assertEquals(0xC62828, light.danger.rgb())
        assertEquals(0xB25000, light.warning.rgb())
        assertEquals(0x1E8A3C, light.positive.rgb())
        assertEquals(0x2F3033, light.inverse.rgb())
        assertEquals(0xF1F0F4, light.onInverse.rgb())
        assertEquals(0x9CCBFF, light.inverseAccent.rgb())
    }

    @Test
    fun `dark tokens have the values of the design`() {
        assertEquals(0x121212, dark.bg.rgb())
        assertEquals(0x1E1E1E, dark.group.rgb())
        assertEquals(0x262628, dark.glassSolid.rgb())
        assertEquals(0xE6E6EA, dark.label.rgb())
        assertEquals(0xA9ACB3, dark.label2.rgb())
        assertEquals(0x72757D, dark.label3.rgb())
        assertEquals(0x44474E, dark.outline.rgb())
        assertEquals(0x2A2A2D, dark.sep.rgb())
        assertEquals(0x222224, dark.grid.rgb())
        assertEquals(0x1A1A1C, dark.gridHalf.rgb())
        assertEquals(0xFF5A52, dark.now.rgb())
        assertEquals(0xFF6B63, dark.danger.rgb())
        assertEquals(0xFF9F0A, dark.warning.rgb())
        assertEquals(0x30D158, dark.positive.rgb())
        assertEquals(0xE4E2E6, dark.inverse.rgb())
        assertEquals(0x303033, dark.onInverse.rgb())
        assertEquals(0x0878BA, dark.inverseAccent.rgb())
    }

    private fun alpha(color: Color): Int = color.toArgb() ushr 24

    @Test
    fun `the bars are translucent with 90 percent light and 88 percent dark`() {
        assertEquals(230, alpha(light.bar)) // 0.90 * 255 = 229.5
        assertEquals(224, alpha(dark.bar)) // 0.88 * 255 = 224.4
        assertEquals(0xFF, alpha(light.barSolid))
        assertEquals(0xFF, alpha(dark.barSolid))
        assertEquals(0xFFFFFF, light.bar.rgb())
        assertEquals(0x121212, dark.bar.rgb())
    }

    @Test
    fun `drawer and sheets are denser than the bars with 94 percent light and 92 percent dark`() {
        assertEquals(240, alpha(light.overlayBar)) // 0.94 * 255 = 239.7
        assertEquals(235, alpha(dark.overlayBar)) // 0.92 * 255 = 234.6
        assertEquals(light.bar.rgb(), light.overlayBar.rgb())
        assertEquals(dark.bar.rgb(), dark.overlayBar.rgb())
        assertTrue(alpha(light.overlayBar) > alpha(light.bar))
        assertTrue(alpha(dark.overlayBar) > alpha(dark.bar))
    }

    @Test
    fun `the fills are 20, 12 and 7 percent light and 36, 24 and 14 percent dark`() {
        assertEquals(listOf(51, 31, 18), listOf(alpha(light.fill), alpha(light.fill2), alpha(light.fill3)))
        assertEquals(listOf(92, 61, 36), listOf(alpha(dark.fill), alpha(dark.fill2), alpha(dark.fill3)))
        assertEquals(0x787880, light.fill.rgb())
    }

    @Test
    fun `main text reads on the background and on groups in both themes`() {
        for (colors in listOf(light, dark)) {
            assertTrue(contrast(colors.label, colors.bg) >= 4.5)
            assertTrue(contrast(colors.label, colors.group) >= 4.5)
            assertTrue(contrast(colors.label2, colors.bg) >= 4.5, "label2 on bg")
            assertTrue(contrast(colors.label2, colors.group) >= 4.5, "label2 on group")
            assertTrue(contrast(colors.onInverse, colors.inverse) >= 4.5)
            assertTrue(contrast(colors.danger, colors.bg) >= 4.5, "danger")
            assertTrue(contrast(colors.warning, colors.bg) >= 4.5, "warning")
            assertTrue(contrast(colors.onAccent, colors.accentFill) >= 4.5, "on accent")
        }
    }

    @Test
    fun `the Material scheme maps the tokens as planned`() {
        val scheme = materialColorScheme(light)
        assertEquals(light.accentFill, scheme.primary)
        assertEquals(light.onAccent, scheme.onPrimary)
        assertEquals(light.accentSoft, scheme.primaryContainer)
        assertEquals(light.accentInk, scheme.onPrimaryContainer)
        assertEquals(light.bg, scheme.background)
        assertEquals(light.bg, scheme.surface)
        assertEquals(light.group, scheme.surfaceContainer)
        assertEquals(light.label, scheme.onSurface)
        assertEquals(light.label2, scheme.onSurfaceVariant)
        assertEquals(light.outline, scheme.outline)
        assertEquals(light.sep, scheme.outlineVariant)
        assertEquals(light.danger, scheme.error)
        assertEquals(light.inverse, scheme.inverseSurface)
        assertEquals(light.onInverse, scheme.inverseOnSurface)
        assertEquals(light.inverseAccent, scheme.inversePrimary)
    }

    @Test
    fun `no Material role keeps a default colour`() {
        val defaults = androidx.compose.material3.lightColorScheme()
        val dark = androidx.compose.material3.darkColorScheme()
        for ((colors, base) in listOf(light to defaults, this.dark to dark)) {
            val scheme = materialColorScheme(colors)
            assertEquals(colors.accentFill, scheme.secondary)
            assertEquals(colors.accentFill, scheme.tertiary)
            assertEquals(colors.accentSoft, scheme.secondaryContainer)
            assertEquals(colors.accentSoft, scheme.tertiaryContainer)
            assertEquals(Color.Transparent, scheme.surfaceTint)
            assertEquals(colors.bg, scheme.surfaceDim)
            assertEquals(colors.bg, scheme.surfaceBright)
            assertEquals(colors.group, scheme.surfaceVariant)
            assertEquals(colors.warningSoft, scheme.errorContainer)
            assertTrue(scheme.primary != base.primary)
            assertTrue(scheme.surfaceTint != base.surfaceTint)
        }
    }

    @Test
    fun `the warning hint text reads on the warning fill in both themes`() {
        for (colors in listOf(light, dark)) {
            assertTrue(contrast(colors.onWarning, colors.warning) >= 4.5, "isDark=${colors.isDark}")
        }
        // Dark text on the bright dark-theme orange, white on the dark light-theme orange.
        assertEquals(0xFF1C1C1E.toInt(), dark.onWarning.toArgb())
        assertEquals(0xFFFFFFFF.toInt(), light.onWarning.toArgb())
    }
}
