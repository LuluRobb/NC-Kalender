package de.lulurobb.nckalender.ui.theme

import de.lulurobb.nckalender.model.settings.ThemeMode
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The light/dark choice (DA-02, 9.5). */
class ThemeSelectionTest {

    @Test
    fun `system follows the system`() {
        assertTrue(isDarkTheme(ThemeMode.SYSTEM, systemDark = true))
        assertFalse(isDarkTheme(ThemeMode.SYSTEM, systemDark = false))
    }

    @Test
    fun `light and dark override the system`() {
        for (systemDark in listOf(false, true)) {
            assertFalse(isDarkTheme(ThemeMode.LIGHT, systemDark))
            assertTrue(isDarkTheme(ThemeMode.DARK, systemDark))
        }
    }

    @Test
    fun `the stored value is the enum name, anything else means system`() {
        assertEquals(ThemeMode.LIGHT, ThemeBootstrap.parse("LIGHT"))
        assertEquals(ThemeMode.DARK, ThemeBootstrap.parse("DARK"))
        assertEquals(ThemeMode.SYSTEM, ThemeBootstrap.parse("SYSTEM"))
        assertEquals(ThemeMode.SYSTEM, ThemeBootstrap.parse(null))
        assertEquals(ThemeMode.SYSTEM, ThemeBootstrap.parse(""))
        assertEquals(ThemeMode.SYSTEM, ThemeBootstrap.parse("light"))
        assertEquals(ThemeMode.SYSTEM, ThemeBootstrap.parse("AMOLED"))
    }

    @Test
    fun `the preference file and key are the ones the platform writes`() {
        assertEquals("nck_settings", ThemeBootstrap.PREFS_NAME)
        assertEquals("theme_mode", ThemeBootstrap.KEY_THEME_MODE)
    }
}
