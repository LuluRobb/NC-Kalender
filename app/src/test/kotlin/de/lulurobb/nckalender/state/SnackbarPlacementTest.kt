package de.lulurobb.nckalender.state

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class SnackbarPlacementTest {

    private val calendar = AppRoute.Main(MainTab.CALENDAR, null)
    private val settings = AppRoute.Main(MainTab.SETTINGS, null)

    @Test
    fun `on the calendar tab the snackbar stands above the plus button`() {
        assertEquals(SnackbarPlacement.ABOVE_FAB, snackbarPlacement(calendar, drawerOpen = false, sheetOpen = false))
    }

    @Test
    fun `on the other tabs it stands above the navigation bar`() {
        assertEquals(SnackbarPlacement.ABOVE_NAV_BAR, snackbarPlacement(settings, drawerOpen = false, sheetOpen = false))
    }

    @Test
    fun `on screens without a navigation bar it stands at the bottom`() {
        assertEquals(SnackbarPlacement.BOTTOM, snackbarPlacement(AppRoute.Licenses, drawerOpen = false, sheetOpen = false))
        assertEquals(SnackbarPlacement.BOTTOM, snackbarPlacement(AppRoute.Setup(SetupStep.WAITING), drawerOpen = false, sheetOpen = false))
    }

    @Test
    fun `an open drawer or sheet puts it low`() {
        assertEquals(SnackbarPlacement.BOTTOM, snackbarPlacement(calendar, drawerOpen = true, sheetOpen = false))
        assertEquals(SnackbarPlacement.BOTTOM, snackbarPlacement(calendar, drawerOpen = false, sheetOpen = true))
    }

    @Test
    fun `the offsets follow the design`() {
        // 72 navigation bar + 12 gap; 72 + 16 + 56 plus button + 12 gap; 16 from the edge.
        assertEquals(84f, SnackbarPlacement.ABOVE_NAV_BAR.bottomOffset.value)
        assertEquals(156f, SnackbarPlacement.ABOVE_FAB.bottomOffset.value)
        assertEquals(16f, SnackbarPlacement.BOTTOM.bottomOffset.value)
    }
}
