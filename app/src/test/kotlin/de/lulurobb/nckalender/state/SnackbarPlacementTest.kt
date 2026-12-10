package de.lulurobb.nckalender.state

import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class SnackbarPlacementTest {

    private val calendar = AppRoute.Main(MainTab.CALENDAR, null)
    private val settings = AppRoute.Main(MainTab.SETTINGS, null)

    @Test
    fun `on the calendar tab the snackbar stands above the navigation bar like on the other tabs`() {
        // The plus button is in the top bar (decision of the project owner of 10.12.2026), nothing floats above the bar any more.
        assertEquals(SnackbarPlacement.ABOVE_NAV_BAR, snackbarPlacement(calendar, drawerOpen = false, sheetOpen = false))
    }

    @Test
    fun `on the other tabs it stands above the navigation bar`() {
        assertEquals(SnackbarPlacement.ABOVE_NAV_BAR, snackbarPlacement(settings, drawerOpen = false, sheetOpen = false))
        assertEquals(SnackbarPlacement.ABOVE_NAV_BAR, snackbarPlacement(AppRoute.Main(MainTab.SEARCH, null), drawerOpen = false, sheetOpen = false))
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
    fun `a taller navigation bar lifts the snackbar above it but not at the bottom`() {
        assertEquals(84f, snackbarBottomOffset(SnackbarPlacement.ABOVE_NAV_BAR, 0.dp).value)
        assertEquals(94f, snackbarBottomOffset(SnackbarPlacement.ABOVE_NAV_BAR, 10.dp).value)
        assertEquals(84f, snackbarBottomOffset(SnackbarPlacement.ABOVE_NAV_BAR, (-5).dp).value)
        assertEquals(16f, snackbarBottomOffset(SnackbarPlacement.BOTTOM, 10.dp).value)
    }

    @Test
    fun `the offsets follow the design`() {
        // 72 navigation bar + 12 gap; 16 from the edge.
        assertEquals(84f, SnackbarPlacement.ABOVE_NAV_BAR.bottomOffset.value)
        assertEquals(16f, SnackbarPlacement.BOTTOM.bottomOffset.value)
    }
}
