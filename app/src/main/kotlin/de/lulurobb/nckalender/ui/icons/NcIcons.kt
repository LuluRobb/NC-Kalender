package de.lulurobb.nckalender.ui.icons

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.theme.NcTheme

/*
 * The stroke icons of the app, drawn on a 24 x 24 grid as vector drawables (own work, no icon library, DESIGN 1).
 * Stroke width 1.75, round caps and joins; "more" 3, "cal" 1.9 and "check_bold" 2.4. IconResourcesTest checks the
 * drawables and that every property here has a drawable and the other way round. The drawables are tinted by the
 * component that shows them.
 */

/** The icon set. The property names follow the names of the drawables `nc_ic_*`. */
object NcIcons {
    @DrawableRes val Back = R.drawable.nc_ic_back
    @DrawableRes val Close = R.drawable.nc_ic_close
    @DrawableRes val Add = R.drawable.nc_ic_add
    /** Minus of the steppers, the counterpart of [Add]. */
    @DrawableRes val Remove = R.drawable.nc_ic_remove
    @DrawableRes val More = R.drawable.nc_ic_more
    @DrawableRes val Edit = R.drawable.nc_ic_edit
    @DrawableRes val Delete = R.drawable.nc_ic_del
    @DrawableRes val Place = R.drawable.nc_ic_place
    @DrawableRes val Event = R.drawable.nc_ic_event
    @DrawableRes val Bell = R.drawable.nc_ic_bell
    @DrawableRes val Repeat = R.drawable.nc_ic_repeat
    @DrawableRes val CloudOff = R.drawable.nc_ic_cloudoff
    @DrawableRes val Sync = R.drawable.nc_ic_sync
    @DrawableRes val Check = R.drawable.nc_ic_check

    /** Check mark of selected chips (stroke 2.4). */
    @DrawableRes val CheckBold = R.drawable.nc_ic_check_bold
    @DrawableRes val Settings = R.drawable.nc_ic_settings
    @DrawableRes val ChevronRight = R.drawable.nc_ic_right
    @DrawableRes val ChevronLeft = R.drawable.nc_ic_left
    @DrawableRes val ChevronDown = R.drawable.nc_ic_chev
    @DrawableRes val Clock = R.drawable.nc_ic_clock
    @DrawableRes val Text = R.drawable.nc_ic_text
    @DrawableRes val Warning = R.drawable.nc_ic_warn
    @DrawableRes val Menu = R.drawable.nc_ic_menu
    @DrawableRes val Search = R.drawable.nc_ic_search
    @DrawableRes val File = R.drawable.nc_ic_file
    @DrawableRes val External = R.drawable.nc_ic_ext
    @DrawableRes val Login = R.drawable.nc_ic_login
    @DrawableRes val Appearance = R.drawable.nc_ic_look
    @DrawableRes val Download = R.drawable.nc_ic_down
    @DrawableRes val Info = R.drawable.nc_ic_info

    /** Shield with a check mark: the permissions row of the settings. */
    @DrawableRes val Shield = R.drawable.nc_ic_shield
    @DrawableRes val Person = R.drawable.nc_ic_person
    @DrawableRes val Group = R.drawable.nc_ic_group
    @DrawableRes val PersonAdd = R.drawable.nc_ic_personadd
    @DrawableRes val Share = R.drawable.nc_ic_share
    @DrawableRes val Copy = R.drawable.nc_ic_copy
    @DrawableRes val Mail = R.drawable.nc_ic_mail
    @DrawableRes val Link = R.drawable.nc_ic_link
    @DrawableRes val Help = R.drawable.nc_ic_help
    @DrawableRes val Eye = R.drawable.nc_ic_eye
    @DrawableRes val Photo = R.drawable.nc_ic_photo

    /** Crosshair of "Mein Standort" on the map (TE-03). */
    @DrawableRes val Locate = R.drawable.nc_ic_locate

    /** Calendar: tab icon of the navigation bar. */
    @DrawableRes val Calendar = R.drawable.nc_ic_cal

    /** All icons with a name, in the order of the gallery. */
    val all: List<Pair<String, Int>> = listOf(
        "Back" to Back, "Close" to Close, "Add" to Add, "Remove" to Remove, "More" to More, "Edit" to Edit, "Delete" to Delete,
        "Place" to Place, "Event" to Event, "Bell" to Bell, "Repeat" to Repeat,
        "CloudOff" to CloudOff, "Sync" to Sync, "Check" to Check, "CheckBold" to CheckBold,
        "Settings" to Settings, "ChevronRight" to ChevronRight, "ChevronLeft" to ChevronLeft,
        "ChevronDown" to ChevronDown, "Clock" to Clock, "Text" to Text, "Warning" to Warning, "Menu" to Menu,
        "Search" to Search, "File" to File, "External" to External, "Login" to Login, "Appearance" to Appearance,
        "Download" to Download, "Info" to Info, "Shield" to Shield, "Person" to Person, "Group" to Group, "PersonAdd" to PersonAdd,
        "Share" to Share, "Copy" to Copy, "Mail" to Mail, "Link" to Link, "Help" to Help, "Eye" to Eye,
        "Photo" to Photo, "Locate" to Locate, "Calendar" to Calendar,
    )
}

/**
 * Shows an icon of [NcIcons] in [tint] (default: the label colour of the second level). [contentDescription]
 * null marks a purely decorative icon next to a text.
 */
@Composable
fun NcIcon(
    @DrawableRes icon: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = NcTheme.colors.label2,
    size: Dp = 24.dp,
) {
    Icon(
        painter = painterResource(icon),
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        tint = tint,
    )
}
