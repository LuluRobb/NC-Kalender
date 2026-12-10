package de.lulurobb.nckalender.ui.theme

import androidx.compose.ui.unit.dp

/**
 * Shadow levels of DESIGN 4 as elevations for `Modifier.shadow`. The shadows of the design have two layers, which
 * Compose cannot draw one to one; these values approximate them: [el1] for drawer and menu, [el3] for the
 * plus button and dialogs, [lift] for a dragged event.
 */
object NcElevation {
    val el1 = 3.dp
    val el3 = 6.dp
    val lift = 12.dp
}
