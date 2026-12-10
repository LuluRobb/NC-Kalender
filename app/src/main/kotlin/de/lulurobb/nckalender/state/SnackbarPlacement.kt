package de.lulurobb.nckalender.state

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.theme.NcDimens

/** Where the snackbar stands (DESIGN 5): above the navigation bar, or at the bottom. */
enum class SnackbarPlacement(
    /** Distance of the snackbar from the bottom edge, plus the navigation bar inset. */
    val bottomOffset: Dp,
) {
    /** All tabs with a navigation bar, the calendar tab included: 12 above it (the plus button is in the top bar). */
    ABOVE_NAV_BAR(NcDimens.navBar + NcDimens.snackbarGap),

    /** Screens without a navigation bar, and while the drawer or a sheet is open: 16 above the bottom edge. */
    BOTTOM(NcDimens.snackbarEdgeGap),
}

/**
 * The distance of the snackbar from the bottom edge (plus the navigation bar inset). [barExtra] is how much taller than its
 * minimum the navigation bar is (large font scale): above the bar the snackbar stands that much higher, so it keeps its gap.
 */
fun snackbarBottomOffset(placement: SnackbarPlacement, barExtra: Dp): Dp =
    if (placement == SnackbarPlacement.ABOVE_NAV_BAR) placement.bottomOffset + barExtra.coerceAtLeast(0.dp) else placement.bottomOffset

/**
 * The placement for the current state: with an open drawer or sheet the snackbar stands low (they have 80 padding
 * at the bottom for it); on all tabs above the navigation bar; everywhere else at the bottom.
 */
fun snackbarPlacement(route: AppRoute, drawerOpen: Boolean, sheetOpen: Boolean): SnackbarPlacement = when {
    drawerOpen || sheetOpen -> SnackbarPlacement.BOTTOM
    route is AppRoute.Main -> SnackbarPlacement.ABOVE_NAV_BAR
    else -> SnackbarPlacement.BOTTOM
}
