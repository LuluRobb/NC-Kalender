package de.lulurobb.nckalender.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * The type scale of DESIGN.md 3.2 (system font, no web fonts). Digits are tabular everywhere
 * (`fontFeatureSettings = "tnum"`). Sizes are in sp, so the system font scale applies.
 */
@Immutable
class NcTypography(
    /** 32/40 bold: login title, settings root. */
    val display: TextStyle = style(32.sp, 40.sp, FontWeight.Bold),
    /** 28/36 bold: large title on sub screens, event title. */
    val titleLarge: TextStyle = style(28.sp, 36.sp, FontWeight.Bold),
    /** 22/28 medium: titles in form bars, dialog and sheet headings. */
    val title: TextStyle = style(22.sp, 28.sp, FontWeight.Medium),
    /** 18/24 semibold: title of the main view, day numbers in the week head. */
    val titleSmall: TextStyle = style(18.sp, 24.sp, FontWeight.SemiBold),
    /** 16/24 regular: lists, fields, menus. */
    val body: TextStyle = style(16.sp, 24.sp, FontWeight.Normal),
    /** 16/24 medium: emphasised body text. */
    val bodyStrong: TextStyle = style(16.sp, 24.sp, FontWeight.Medium),
    /** 14/20 regular: secondary text, snackbar. */
    val bodySmall: TextStyle = style(14.sp, 20.sp, FontWeight.Normal),
    /** 14/20 medium: field labels, chips, switcher. */
    val bodySmallMedium: TextStyle = style(14.sp, 20.sp, FontWeight.Medium),
    /** 14/20 semibold: buttons. */
    val button: TextStyle = style(14.sp, 20.sp, FontWeight.SemiBold),
    /** 12/16 medium: event titles in the grid, tab labels, weekdays. */
    val label: TextStyle = style(12.sp, 16.sp, FontWeight.Medium),
    /** 12/16 semibold. */
    val labelStrong: TextStyle = style(12.sp, 16.sp, FontWeight.SemiBold),
    /** 12/16 regular: the one style of helper texts below fields, groups and in the drawer (`label-2`). */
    val note: TextStyle = style(12.sp, 16.sp, FontWeight.Normal),
    /** 11/14 regular: month bars, week numbers, extra line of an event. */
    val caption: TextStyle = style(11.sp, 14.sp, FontWeight.Normal),
    /** 11/14 semibold. */
    val captionStrong: TextStyle = style(11.sp, 14.sp, FontWeight.SemiBold),
) {
    private companion object {
        fun style(size: TextUnit, lineHeight: TextUnit, weight: FontWeight): TextStyle = TextStyle(
            fontSize = size,
            lineHeight = lineHeight,
            fontWeight = weight,
            fontFeatureSettings = "tnum",
        )
    }
}
