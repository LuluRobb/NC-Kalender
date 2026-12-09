package de.lulurobb.nckalender.ui.theme

import androidx.compose.animation.core.CubicBezierEasing

/** Durations and curves of DESIGN.md 8. */
object NcMotion {
    /** State layer, colour change. */
    const val DUR_1 = 100

    /** Screen change, dialog, menu, snackbar. */
    const val DUR_2 = 200

    /** Paging, sheet, drawer. */
    const val DUR_3 = 300

    /** Appearing: Android "emphasized decelerate", approximated. */
    val easeOut = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Closing. */
    val easeIn = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** Slide distance of a screen change in dp (24 px from the right). */
    const val SCREEN_SHIFT_DP = 24

    /** Start scale of a dialog (0.9 to 1). */
    const val DIALOG_START_SCALE = 0.9f
}
