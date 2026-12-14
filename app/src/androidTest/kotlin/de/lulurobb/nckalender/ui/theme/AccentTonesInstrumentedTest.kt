package de.lulurobb.nckalender.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createComposeRule
import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.model.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test

/**
 * Instrumented test of the accent of the theme (DA-01, DA-07), written for a device or emulator. It composes the same path as
 * `MainActivity` (`rememberAccentTones` into `NcTheme`) on state flows for the setting and the cached server colour, and records the
 * accent fill each time the themed content is composed. So it proves that the very first composition already has the derived server
 * colour (no frame in the standard blue) and that a change of the setting or of the server colour recolours at once.
 */
class AccentTonesInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private val red = 0xFFD0021B.toInt()
    private val green = 0xFF2E7D32.toInt()
    private val wallpaper = SystemAccentTones(0xFF006A60.toInt(), 0xFF53DBC9.toInt())

    private val blue = AccentPalette.derive(false, null).accentFill

    private fun fillOf(source: AccentSource, serverColor: Int?, wallpaper: SystemAccentTones? = null): Int =
        AccentPalette.derive(false, AccentSourceResolver.resolve(source, serverColor, wallpaper)).accentFill

    /** The themed content; [seen] gets the accent fill of every composition of the content, in order. */
    private fun setThemedContent(
        settings: MutableStateFlow<AppSettings>,
        server: MutableStateFlow<Int?>,
        seen: MutableList<Int>,
        wallpaper: SystemAccentTones? = null,
    ) {
        rule.setContent { Themed(settings, server, wallpaper, seen) }
    }

    @Composable
    private fun Themed(
        settings: MutableStateFlow<AppSettings>,
        server: MutableStateFlow<Int?>,
        wallpaper: SystemAccentTones?,
        seen: MutableList<Int>,
    ) {
        val accent by rememberAccentTones(settings, server, wallpaper)
        NcTheme(dark = false, accentTones = accent, barMaterial = BarMaterial.Opaque, reducedMotion = false) {
            val fill = NcTheme.colors.accentFill.toArgb()
            SideEffect { seen += fill }
        }
    }

    private fun settingsOf(source: AccentSource) = MutableStateFlow(AppSettings(accentSource = source))

    @Test
    fun theFirstCompositionAlreadyUsesTheCachedServerColour() {
        val seen = mutableListOf<Int>()
        setThemedContent(settingsOf(AccentSource.NEXTCLOUD), MutableStateFlow(red), seen)
        rule.waitForIdle()

        val expected = fillOf(AccentSource.NEXTCLOUD, red)
        assertNotEquals(blue, expected)
        assertEquals(expected, seen.first())
        // Nothing in the standard blue was ever composed.
        assertEquals(emptyList<Int>(), seen.filter { it == blue })
    }

    @Test
    fun theFirstCompositionUsesTheStandardBlueWithoutACachedServerColour() {
        val seen = mutableListOf<Int>()
        setThemedContent(settingsOf(AccentSource.NEXTCLOUD), MutableStateFlow(null), seen, wallpaper)
        rule.waitForIdle()
        assertEquals(blue, seen.first())
        assertEquals(setOf(blue), seen.toSet())
    }

    @Test
    fun theFirstCompositionUsesTheStandardBlueForAGreyServerColour() {
        val seen = mutableListOf<Int>()
        setThemedContent(settingsOf(AccentSource.NEXTCLOUD), MutableStateFlow(0xFF808080.toInt()), seen)
        rule.waitForIdle()
        assertEquals(blue, seen.first())
        assertEquals(setOf(blue), seen.toSet())
    }

    @Test
    fun theFirstCompositionOfTheDefaultSourceIsBlueEvenWithAServerColour() {
        val seen = mutableListOf<Int>()
        setThemedContent(settingsOf(AccentSource.DEFAULT), MutableStateFlow(red), seen, wallpaper)
        rule.waitForIdle()
        assertEquals(blue, seen.first())
        assertEquals(setOf(blue), seen.toSet())
    }

    @Test
    fun theFirstCompositionOfTheWallpaperSourceUsesTheSystemTones() {
        val seen = mutableListOf<Int>()
        setThemedContent(settingsOf(AccentSource.WALLPAPER), MutableStateFlow(red), seen, wallpaper)
        rule.waitForIdle()
        val expected = fillOf(AccentSource.WALLPAPER, red, wallpaper)
        assertNotEquals(blue, expected)
        assertEquals(expected, seen.first())
        assertEquals(setOf(expected), seen.toSet())
    }

    @Test
    fun aChangeOfTheSettingRecoloursTheTheme() {
        val seen = mutableListOf<Int>()
        val settings = settingsOf(AccentSource.NEXTCLOUD)
        setThemedContent(settings, MutableStateFlow(red), seen, wallpaper)
        rule.waitForIdle()
        assertEquals(fillOf(AccentSource.NEXTCLOUD, red), seen.last())

        rule.runOnIdle { settings.value = settings.value.copy(accentSource = AccentSource.DEFAULT) }
        rule.waitForIdle()
        assertEquals(blue, seen.last())

        rule.runOnIdle { settings.value = settings.value.copy(accentSource = AccentSource.WALLPAPER) }
        rule.waitForIdle()
        assertEquals(fillOf(AccentSource.WALLPAPER, red, wallpaper), seen.last())

        rule.runOnIdle { settings.value = settings.value.copy(accentSource = AccentSource.NEXTCLOUD) }
        rule.waitForIdle()
        assertEquals(fillOf(AccentSource.NEXTCLOUD, red), seen.last())
    }

    @Test
    fun aChangeOfTheServerColourRecoloursTheTheme() {
        val seen = mutableListOf<Int>()
        val server = MutableStateFlow<Int?>(null)
        setThemedContent(settingsOf(AccentSource.NEXTCLOUD), server, seen)
        rule.waitForIdle()
        assertEquals(blue, seen.last())

        // The colour arrives after a sync (nothing was cached before).
        rule.runOnIdle { server.value = red }
        rule.waitForIdle()
        assertEquals(fillOf(AccentSource.NEXTCLOUD, red), seen.last())

        rule.runOnIdle { server.value = green }
        rule.waitForIdle()
        assertEquals(fillOf(AccentSource.NEXTCLOUD, green), seen.last())
        assertNotEquals(fillOf(AccentSource.NEXTCLOUD, red), seen.last())

        rule.runOnIdle { server.value = null }
        rule.waitForIdle()
        assertEquals(blue, seen.last())
    }

    @Test
    fun aServerColourChangeDoesNotRecolourTheDefaultSource() {
        val seen = mutableListOf<Int>()
        val server = MutableStateFlow<Int?>(red)
        setThemedContent(settingsOf(AccentSource.DEFAULT), server, seen)
        rule.waitForIdle()
        rule.runOnIdle { server.value = green }
        rule.waitForIdle()
        assertEquals(blue, seen.last())
        assertEquals(setOf(blue), seen.toSet())
    }
}
