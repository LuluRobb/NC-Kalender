package de.lulurobb.nckalender.widget

import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.ui.theme.AccentPalette
import de.lulurobb.nckalender.ui.theme.AccentSourceResolver
import de.lulurobb.nckalender.ui.theme.SystemAccentTones
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** The widgets redraw when the resolved accent changes (DA-07, WI-03) and draw the server accent colour. */
@OptIn(ExperimentalCoroutinesApi::class)
class WidgetAccentTest {

    private val red = 0xFFD0021B.toInt()
    private val green = 0xFF2E7D32.toInt()
    private val wallpaper = SystemAccentTones(0xFF006A60.toInt(), 0xFF53DBC9.toInt())

    /** Starts the production trigger on the two state flows (the setting is mapped like in the refresher); counts its emissions. */
    private fun kotlinx.coroutines.test.TestScope.collectTriggers(
        settings: MutableStateFlow<AppSettings>,
        server: MutableStateFlow<Int?>,
        wallpaper: SystemAccentTones?,
    ): () -> Int {
        var count = 0
        backgroundScope.launch {
            accentRedraws(settings.map { it.accentSource }, server, wallpaper).collect { count++ }
        }
        return { count }
    }

    @Test
    fun `the current accent at the start is dropped`() = runTest(UnconfinedTestDispatcher()) {
        val count = collectTriggers(MutableStateFlow(AppSettings(accentSource = AccentSource.NEXTCLOUD)), MutableStateFlow(red), null)
        assertEquals(0, count())
    }

    @Test
    fun `a change of the server colour emits once per change`() = runTest(UnconfinedTestDispatcher()) {
        val server = MutableStateFlow<Int?>(null)
        val count = collectTriggers(MutableStateFlow(AppSettings(accentSource = AccentSource.NEXTCLOUD)), server, null)
        server.value = red
        assertEquals(1, count())
        server.value = green
        assertEquals(2, count())
        // The colour is gone again: back to the standard blue is a change too.
        server.value = null
        assertEquals(3, count())
    }

    @Test
    fun `a change of the accent source emits`() = runTest(UnconfinedTestDispatcher()) {
        val settings = MutableStateFlow(AppSettings(accentSource = AccentSource.NEXTCLOUD))
        val count = collectTriggers(settings, MutableStateFlow(red), wallpaper)
        settings.value = settings.value.copy(accentSource = AccentSource.DEFAULT)
        assertEquals(1, count())
        settings.value = settings.value.copy(accentSource = AccentSource.WALLPAPER)
        assertEquals(2, count())
        settings.value = settings.value.copy(accentSource = AccentSource.NEXTCLOUD)
        assertEquals(3, count())
    }

    @Test
    fun `unchanged resolved tones do not emit`() = runTest(UnconfinedTestDispatcher()) {
        val settings = MutableStateFlow(AppSettings(accentSource = AccentSource.DEFAULT))
        val server = MutableStateFlow<Int?>(null)
        // No wallpaper colour: DEFAULT and WALLPAPER both resolve to the standard blue.
        val count = collectTriggers(settings, server, null)

        // Another setting than the accent source.
        settings.value = settings.value.copy(weekStart = WeekStart.SUNDAY)
        // The server colour is not used by DEFAULT.
        server.value = red
        server.value = green
        // Same resolved tones (standard blue) from another source.
        settings.value = settings.value.copy(accentSource = AccentSource.WALLPAPER)
        assertEquals(0, count())

        // NEXTCLOUD with a colour: a real change, and a neutral colour afterwards resolves to the blue again.
        settings.value = settings.value.copy(accentSource = AccentSource.NEXTCLOUD)
        assertEquals(1, count())
        server.value = 0xFF808080.toInt()
        assertEquals(2, count())
        // Neutral to no colour: both resolve to the standard blue.
        server.value = null
        assertEquals(2, count())
    }

    @Test
    fun `the widget palette uses the server colour and falls back to the standard blue`() {
        val tones = AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, red, null)
        for (dark in listOf(false, true)) {
            val server = WidgetPalette.of(dark, tones)
            val blue = WidgetPalette.of(dark, AccentSourceResolver.resolve(AccentSource.DEFAULT, red, null))
            assertEquals(AccentPalette.derive(dark, tones).accentFill, server.accentFill)
            assertNotEquals(blue.accentFill, server.accentFill)
            assertEquals(WidgetPalette.of(dark, null), blue)
            // A neutral server colour resolves to the blue like the app does.
            assertEquals(blue, WidgetPalette.of(dark, AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, 0xFF808080.toInt(), null)))
        }
    }
}
