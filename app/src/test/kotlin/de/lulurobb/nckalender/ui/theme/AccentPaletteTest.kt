package de.lulurobb.nckalender.ui.theme

import androidx.compose.ui.graphics.toArgb
import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.viewlogic.color.ColorMath
import de.lulurobb.nckalender.viewlogic.color.ServerAccent
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Contrast of the derived accent colours (DA-01, 9.3, 9.5): at least 4.5:1 for blue and further accents. */
class AccentPaletteTest {

    private val blue = AccentPalette.DEFAULT_TONES
    private val teal = SystemAccentTones(0xFF006A60.toInt(), 0xFF53DBC9.toInt())
    private val violet = SystemAccentTones(0xFF6750A4.toInt(), 0xFFD0BCFF.toInt())
    private val gold = SystemAccentTones(0xFF765B00.toInt(), 0xFFE9C349.toInt())

    /** A pale, hard case: the guard has to darken it. */
    private val pale = SystemAccentTones(0xFFFFE066.toInt(), 0xFFFFF3B0.toInt())

    private val accents = listOf("blue" to blue, "teal" to teal, "violet" to violet, "gold" to gold, "pale" to pale)

    private fun bg(dark: Boolean) = if (dark) AccentPalette.BG_DARK else AccentPalette.BG_LIGHT

    private fun ratio(a: Int, b: Int) = ColorMath.contrastRatio(a, b)

    @Test
    fun `accent text reads on the background in both themes`() {
        for ((name, tones) in accents) for (dark in listOf(false, true)) {
            val colors = AccentPalette.derive(dark, tones)
            val contrast = ratio(colors.accent, bg(dark))
            assertTrue(contrast >= AccentPalette.MIN_CONTRAST, "$name dark=$dark accent on bg $contrast")
        }
    }

    @Test
    fun `white text reads on the accent fill in both themes`() {
        for ((name, tones) in accents) for (dark in listOf(false, true)) {
            val colors = AccentPalette.derive(dark, tones)
            val contrast = ratio(0xFFFFFFFF.toInt(), colors.accentFill)
            assertTrue(contrast >= AccentPalette.MIN_CONTRAST, "$name dark=$dark white on fill $contrast")
        }
    }

    @Test
    fun `the day ink reads on the day circle over the background`() {
        for ((name, tones) in accents) for (dark in listOf(false, true)) {
            val colors = AccentPalette.derive(dark, tones)
            val circle = AccentPalette.over(colors.dayCircle, bg(dark))
            val contrast = ratio(colors.dayInk, circle)
            assertTrue(contrast >= AccentPalette.MIN_CONTRAST, "$name dark=$dark day ink on circle $contrast")
        }
    }

    @Test
    fun `blue gives the values of the design`() {
        val light = AccentPalette.derive(dark = false, tones = null)
        assertEquals(0xFF0878BA.toInt(), light.accent)
        assertEquals(0xFF0878BA.toInt(), light.accentFill)
        val dark = AccentPalette.derive(dark = true, tones = null)
        assertEquals(0xFF29AEF7.toInt(), dark.accent)
        assertEquals(0xFF0878BA.toInt(), dark.accentFill)
    }

    @Test
    fun `blue day ink and circle follow the design contrast of about 5_3`() {
        val light = AccentPalette.derive(dark = false, tones = null)
        val lightCircle = AccentPalette.over(light.dayCircle, AccentPalette.BG_LIGHT)
        assertTrue(ratio(light.dayInk, lightCircle) in 5.2..5.4, "light ${ratio(light.dayInk, lightCircle)}")
        val dark = AccentPalette.derive(dark = true, tones = null)
        val darkCircle = AccentPalette.over(dark.dayCircle, AccentPalette.BG_DARK)
        assertTrue(ratio(dark.dayInk, darkCircle) in 5.2..5.4, "dark ${ratio(dark.dayInk, darkCircle)}")
    }

    @Test
    fun `the soft tints are 14 percent light and 22 percent dark`() {
        val light = AccentPalette.derive(dark = false, tones = null)
        assertEquals(36, light.accentSoft ushr 24) // 14 % of 255
        assertEquals(46, light.dayCircle ushr 24) // 18 % of 255
        val dark = AccentPalette.derive(dark = true, tones = null)
        assertEquals(56, dark.accentSoft ushr 24) // 22 % of 255
        assertEquals(dark.accentSoft, dark.dayCircle)
    }

    @Test
    fun `the dark accent is tone 80 and the fill stays tone 40`() {
        val colors = AccentPalette.derive(dark = true, tones = teal)
        assertEquals(teal.tone80, colors.accent)
        assertEquals(teal.tone40, colors.accentFill)
    }

    @Test
    fun `a system colour that is not opaque falls back to blue`() {
        val unusable = SystemAccentTones(0x00006A60, 0x8053DBC9.toInt())
        assertEquals(AccentPalette.derive(false, null), AccentPalette.derive(false, unusable))
        assertEquals(AccentPalette.derive(true, null), AccentPalette.derive(true, unusable))
    }

    @Test
    fun `a pale accent is darkened in the light theme`() {
        val colors = AccentPalette.derive(dark = false, tones = pale)
        assertTrue(ColorMath.relativeLuminance(colors.accent) < ColorMath.relativeLuminance(pale.tone40))
    }

    private fun softOver(accent: Int, alpha: Double, surface: Int): Int = ColorMath.mix(surface, accent or (0xFF shl 24), alpha)

    @Test
    fun `the accent ink reads on every surface of the design, also under the accent tint`() {
        for ((name, tones) in accents) for (dark in listOf(false, true)) {
            val colors = AccentPalette.derive(dark, tones)
            val bg = bg(dark)
            val group = if (dark) AccentPalette.GROUP_DARK else AccentPalette.GROUP_LIGHT
            val glass = if (dark) AccentPalette.GLASS_DARK else AccentPalette.GLASS_LIGHT
            val alpha = if (dark) 0.22 else 0.14
            val surfaces = mapOf(
                "bg" to bg,
                "group" to group,
                "glass" to glass,
                "soft over bg" to softOver(colors.accent, alpha, bg),
                "soft over group" to softOver(colors.accent, alpha, group),
            )
            for ((surface, color) in surfaces) {
                val contrast = ratio(colors.accentInk, color)
                assertTrue(contrast >= AccentPalette.MIN_CONTRAST, "$name dark=$dark ink on $surface $contrast")
            }
        }
    }

    @Test
    fun `the default blue ink stays close to the accent`() {
        val light = AccentPalette.derive(dark = false, tones = null)
        // Darkened a little, still blue: the red and green parts are not larger than the blue part.
        assertTrue(ColorMath.relativeLuminance(light.accentInk) <= ColorMath.relativeLuminance(light.accent))
        assertTrue((light.accentInk and 0xFF) > ((light.accentInk shr 16) and 0xFF))
        val dark = AccentPalette.derive(dark = true, tones = null)
        assertTrue(ColorMath.relativeLuminance(dark.accentInk) >= ColorMath.relativeLuminance(dark.accent))
    }

    @Test
    fun `the surface constants are the token values of the design`() {
        val light = NcColors.light(AccentPalette.derive(false, null))
        val dark = NcColors.dark(AccentPalette.derive(true, null))
        assertEquals(AccentPalette.BG_LIGHT, light.bg.toArgb())
        assertEquals(AccentPalette.GROUP_LIGHT, light.group.toArgb())
        assertEquals(AccentPalette.GLASS_LIGHT, light.glassSolid.toArgb())
        assertEquals(AccentPalette.BG_DARK, dark.bg.toArgb())
        assertEquals(AccentPalette.GROUP_DARK, dark.group.toArgb())
        assertEquals(AccentPalette.GLASS_DARK, dark.glassSolid.toArgb())
    }

    /**
     * Server colours through [ServerAccent.tones] into [AccentPalette.derive] (cross-check of the lightness clamp and the derivation,
     * DA-01): 4.5:1 on every relevant surface in both themes, also for colours the clamp has to move far.
     */
    private val serverColors = listOf(
        "nextcloud blue" to 0xFF00679E.toInt(),
        "yellow" to 0xFFF5C400.toInt(),
        "pale yellow" to 0xFFFFF59D.toInt(),
        "navy" to 0xFF0A1F5C.toInt(),
        "dark blue" to 0xFF000080.toInt(),
        "red" to 0xFFD0021B.toInt(),
        "bright red" to 0xFFFF0000.toInt(),
        "green" to 0xFF2E7D32.toInt(),
        "lime" to 0xFFCCFF00.toInt(),
        "cyan" to 0xFF00FFFF.toInt(),
        "orange" to 0xFFFF8C00.toInt(),
        "purple" to 0xFF6A1B9A.toInt(),
        "magenta" to 0xFFFF00FF.toInt(),
        "pink" to 0xFFFFC0CB.toInt(),
        "weak tint" to 0xFF6F7FA0.toInt(),
    )

    @Test
    fun `server colours reach 4_5 to 1 on all relevant surfaces through tones and derive`() {
        for ((name, argb) in serverColors) {
            val tones = AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, argb, null)
            assertTrue(tones != null, "$name must give tones")
            for (dark in listOf(false, true)) {
                val colors = AccentPalette.derive(dark, tones)
                val bg = bg(dark)
                val group = if (dark) AccentPalette.GROUP_DARK else AccentPalette.GROUP_LIGHT
                val glass = if (dark) AccentPalette.GLASS_DARK else AccentPalette.GLASS_LIGHT
                val alpha = if (dark) 0.22 else 0.14
                assertTrue(ratio(colors.accent, bg) >= AccentPalette.MIN_CONTRAST, "$name dark=$dark accent on bg")
                assertTrue(ratio(0xFFFFFFFF.toInt(), colors.accentFill) >= AccentPalette.MIN_CONTRAST, "$name dark=$dark white on fill")
                val circle = AccentPalette.over(colors.dayCircle, bg)
                assertTrue(ratio(colors.dayInk, circle) >= AccentPalette.MIN_CONTRAST, "$name dark=$dark day ink on circle")
                val surfaces = mapOf(
                    "bg" to bg,
                    "group" to group,
                    "glass" to glass,
                    "soft over bg" to softOver(colors.accent, alpha, bg),
                    "soft over group" to softOver(colors.accent, alpha, group),
                )
                for ((surface, color) in surfaces) {
                    val contrast = ratio(colors.accentInk, color)
                    assertTrue(contrast >= AccentPalette.MIN_CONTRAST, "$name dark=$dark ink on $surface $contrast")
                }
            }
        }
    }

    @Test
    fun `a server colour in range keeps its light tone as accent fill when it already has contrast`() {
        val tones = AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, 0xFF00679E.toInt(), null)!!
        val light = AccentPalette.derive(dark = false, tones = tones)
        assertEquals(tones.tone40, light.accentFill)
        assertTrue(ratio(light.accent, AccentPalette.BG_LIGHT) >= AccentPalette.MIN_CONTRAST)
    }

    @Test
    fun `the surfaces and the tokens that must not follow the accent stay neutral`() {
        val tones = AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, 0xFFD0021B.toInt(), null)
        val withServer = NcColors.light(AccentPalette.derive(false, tones))
        val blue = NcColors.light(AccentPalette.derive(false, null))
        assertEquals(blue.bg, withServer.bg)
        assertEquals(blue.group, withServer.group)
        assertEquals(blue.label, withServer.label)
        assertEquals(blue.now, withServer.now)
        assertEquals(blue.danger, withServer.danger)
        val darkServer = NcColors.dark(AccentPalette.derive(true, tones))
        val darkBlue = NcColors.dark(AccentPalette.derive(true, null))
        assertEquals(darkBlue.bg, darkServer.bg)
        assertEquals(darkBlue.now, darkServer.now)
        assertEquals(darkBlue.danger, darkServer.danger)
    }
}
