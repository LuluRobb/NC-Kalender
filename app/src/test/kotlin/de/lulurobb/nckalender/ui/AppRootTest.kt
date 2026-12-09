package de.lulurobb.nckalender.ui

import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.state.SetupStep
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class AppRootTest {

    @Test
    fun `all tabs and settings pages of the main view are one screen for the transition`() {
        val keys = listOf(
            AppRoute.Main(MainTab.CALENDAR, null),
            AppRoute.Main(MainTab.SETTINGS, null),
            AppRoute.Main(MainTab.SETTINGS, SettingsPage.SYNC),
        ).map { screenKey(it) }
        assertEquals(1, keys.toSet().size)
    }

    @Test
    fun `other routes are their own screen`() {
        assertNotEquals(screenKey(AppRoute.Licenses), screenKey(AppRoute.Main(MainTab.CALENDAR, null)))
        assertNotEquals(screenKey(AppRoute.Setup(SetupStep.WAITING)), screenKey(AppRoute.Setup(SetupStep.PERMISSIONS)))
    }
}
