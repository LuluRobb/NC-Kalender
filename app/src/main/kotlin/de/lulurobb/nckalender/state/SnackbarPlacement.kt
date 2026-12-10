package de.lulurobb.nckalender.state

import androidx.compose.ui.unit.Dp
import de.lulurobb.nckalender.ui.theme.NcDimens

/** Where the snackbar stands (DESIGN 4): above the plus button, above the navigation bar, or at the bottom. */
enum class SnackbarPlacement(
    /** Distance of the snackbar from the bottom edge, plus the navigation bar inset. */
    val bottomOffset: Dp,
) {
    /** Calendar tab: 12 above the plus button (navigation bar 72 + 16 + plus button 56 + 12). */
    ABOVE_FAB(NcDimens.navBar + NcDimens.space16 + NcDimens.fab + NcDimens.snackbarGap),

    /** Other tabs with a navigation bar: 12 above it. */
    ABOVE_NAV_BAR(NcDimens.navBar + NcDimens.snackbarGap),

    /** Screens without a navigation bar, and while the drawer or a sheet is open: 16 above the bottom edge. */
    BOTTOM(NcDimens.snackbarEdgeGap),
}

/**
 * The placement for the current state: with an open drawer or sheet the snackbar stands low (they have 80 padding
 * at the bottom for it); on the calendar tab above the plus button; on the other tabs above the navigation
 * bar; everywhere else at the bottom.
 */
fun snackbarPlacement(route: AppRoute, drawerOpen: Boolean, sheetOpen: Boolean): SnackbarPlacement = when {
    drawerOpen || sheetOpen -> SnackbarPlacement.BOTTOM
    route is AppRoute.Main && route.tab == MainTab.CALENDAR -> SnackbarPlacement.ABOVE_FAB
    route is AppRoute.Main -> SnackbarPlacement.ABOVE_NAV_BAR
    else -> SnackbarPlacement.BOTTOM
}
