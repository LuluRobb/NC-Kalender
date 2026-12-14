package de.lulurobb.nckalender.ui.theme

import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.viewlogic.color.ServerAccent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** The choice of the accent source (DA-01, DA-07): exactly one source per setting, no ranking between them. */
@OptIn(ExperimentalCoroutinesApi::class)
class AccentSourceResolverTest {

    private val nextcloudBlue = 0xFF00679E.toInt()
    private val wallpaper = SystemAccentTones(0xFF006A60.toInt(), 0xFF53DBC9.toInt())

    @Test
    fun `nextcloud gives the tones of the server colour`() {
        val expected = ServerAccent.tones(nextcloudBlue)!!
        val tones = AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, nextcloudBlue, wallpaper)
        assertEquals(SystemAccentTones(tone40 = expected.light, tone80 = expected.dark), tones)
    }

    @Test
    fun `nextcloud keeps a colour that is in range unchanged in the light tone`() {
        val tones = AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, nextcloudBlue, null)!!
        assertEquals(nextcloudBlue, tones.tone40)
    }

    @Test
    fun `nextcloud without a colour falls back to the standard blue, not to the wallpaper`() {
        assertNull(AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, null, wallpaper))
    }

    @Test
    fun `nextcloud with a neutral colour falls back to the standard blue`() {
        for (neutral in listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF808080.toInt(), 0xFF777777.toInt())) {
            assertNull(AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, neutral, wallpaper), "colour ${Integer.toHexString(neutral)}")
        }
    }

    @Test
    fun `wallpaper gives the system tones and ignores the server colour`() {
        assertEquals(wallpaper, AccentSourceResolver.resolve(AccentSource.WALLPAPER, nextcloudBlue, wallpaper))
        assertEquals(wallpaper, AccentSourceResolver.resolve(AccentSource.WALLPAPER, null, wallpaper))
    }

    @Test
    fun `wallpaper without a system colour falls back to the standard blue, not to nextcloud`() {
        assertNull(AccentSourceResolver.resolve(AccentSource.WALLPAPER, nextcloudBlue, null))
    }

    @Test
    fun `default is always the standard blue`() {
        assertNull(AccentSourceResolver.resolve(AccentSource.DEFAULT, nextcloudBlue, wallpaper))
        assertNull(AccentSourceResolver.resolve(AccentSource.DEFAULT, null, null))
    }

    @Test
    fun `no tones derive to the standard blue`() {
        for (dark in listOf(false, true)) {
            val fromNull = AccentPalette.derive(dark, null)
            assertEquals(fromNull, AccentPalette.derive(dark, AccentPalette.DEFAULT_TONES))
            assertEquals(fromNull, AccentPalette.derive(dark, AccentSourceResolver.resolve(AccentSource.DEFAULT, nextcloudBlue, wallpaper)))
        }
        assertEquals(0xFF0878BA.toInt(), AccentPalette.derive(false, null).accent)
        assertEquals(0xFF29AEF7.toInt(), AccentPalette.derive(true, null).accent)
    }

    @Test
    fun `the server colour changes the accent and a neutral surface stays neutral`() {
        val server = AccentPalette.derive(dark = false, tones = AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, 0xFFB5121B.toInt(), null))
        assertNotEquals(AccentPalette.derive(false, null).accent, server.accent)
        assertEquals(0xFFFFFFFF.toInt(), AccentPalette.BG_LIGHT)
    }

    @Test
    fun `the flow follows the source and the server colour and emits only real changes`() = runTest(UnconfinedTestDispatcher()) {
        val source = MutableStateFlow(AccentSource.NEXTCLOUD)
        val color = MutableStateFlow<Int?>(null)
        val seen = mutableListOf<SystemAccentTones?>()
        backgroundScope.launch { AccentSourceResolver.flow(source, color, wallpaper).collect { seen += it } }

        assertEquals(listOf<SystemAccentTones?>(null), seen)
        color.value = nextcloudBlue
        assertEquals(2, seen.size)
        assertEquals(AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, nextcloudBlue, wallpaper), seen.last())
        // Another source: the server colour is no longer used.
        source.value = AccentSource.WALLPAPER
        assertEquals(wallpaper, seen.last())
        color.value = 0xFFD0021B.toInt()
        assertEquals(3, seen.size)
        source.value = AccentSource.DEFAULT
        assertNull(seen.last())
        color.value = null
        assertEquals(4, seen.size)
    }
}
