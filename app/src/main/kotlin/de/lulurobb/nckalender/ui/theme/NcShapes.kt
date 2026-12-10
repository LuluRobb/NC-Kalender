package de.lulurobb.nckalender.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** Corner radii of DESIGN.md 3.3. */
object NcShapes {
    /** Month bars and snackbar. */
    val bar = RoundedCornerShape(4.dp)

    /** Events in the grid. */
    val event = RoundedCornerShape(6.dp)

    /** Chips and date pills. */
    val chip = RoundedCornerShape(8.dp)

    /** Fields, menus, notices. */
    val field = RoundedCornerShape(12.dp)

    /** Plus button and navigation indicator. */
    val fab = RoundedCornerShape(16.dp)

    /** Groups. */
    val group = RoundedCornerShape(20.dp)

    /** Dialogs. */
    val dialog = RoundedCornerShape(28.dp)

    /** Sheets: rounded on top only. */
    val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomEnd = 0.dp, bottomStart = 0.dp)

    /** Drawer: rounded on the right. */
    val drawer = RoundedCornerShape(topStart = 0.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 0.dp)

    /** Buttons, segmented switcher, switch (capsule). */
    val capsule = RoundedCornerShape(percent = 50)

    val circle = CircleShape
}
