package de.lulurobb.nckalender.ui.theme

import androidx.compose.ui.unit.dp

/** Spacing, heights and touch targets of DESIGN.md 3.3 (CSS px = dp). Constants, not themeable. */
object NcDimens {
    val space4 = 4.dp
    val space8 = 8.dp
    val space12 = 12.dp
    val space16 = 16.dp
    val space24 = 24.dp
    val space32 = 32.dp

    /** Side margin of screens. */
    val pageMargin = 16.dp

    /** Smallest touch target. */
    val touchTarget = 48.dp

    val topBar = 56.dp
    val switcherRow = 52.dp
    val segmentHeight = 36.dp
    val navBar = 72.dp
    val gestureBar = 24.dp
    val listRow = 56.dp
    val listRowTwoLine = 72.dp
    val field = 52.dp
    val fieldMultiline = 120.dp
    val button = 40.dp
    val buttonWide = 48.dp
    val buttonSmall = 32.dp
    val chip = 32.dp
    val pill = 36.dp
    val fab = 56.dp
    val snackbar = 48.dp
    val syncHint = 32.dp
    val menuRow = 48.dp
    val navIndicatorWidth = 56.dp
    val navIndicatorHeight = 32.dp
    val iconSize = 24.dp
    val iconButtonState = 40.dp

    /** Dialog width (at most the screen minus 48) and the wide variant (screen minus 24). */
    val dialogWidth = 312.dp
    val dialogMargin = 24.dp
    val dialogWideMargin = 12.dp

    /** Drawer width is the smaller of this and 86 % of the screen. */
    val drawerMaxWidth = 320.dp
    const val DRAWER_WIDTH_FRACTION = 0.86f

    /** Space at the bottom of drawer and sheets, so the last entries scroll above a snackbar. */
    val overlayBottomPadding = 80.dp

    /** Offset of the snackbar above the bottom edge (plus the navigation bar inset). */
    val snackbarGap = 12.dp
    val snackbarEdgeGap = 16.dp

    val switchWidth = 52.dp
    val switchHeight = 32.dp
    val radioRing = 20.dp
    val avatar = 40.dp
    val sheetHandleWidth = 32.dp
    val sheetHandleHeight = 4.dp
    val sheetHandleArea = 22.dp

    /** Bar blur radius (DESIGN 3.4). The saturation boost of the design is dropped on purpose, see `BarSurface`. */
    val barBlur = 20.dp
}
