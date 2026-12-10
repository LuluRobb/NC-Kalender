package de.lulurobb.nckalender.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * A row that picks one value out of a few (DESIGN 5, 6.13): the [title], the current value as the second line (14
 * `label-2`, up to two lines; [value] when given, else the text of [selected]) and a chevron that points down. A tap opens
 * an anchored menu below the row with one [NcMenuChoiceItem] per option, the current one marked. Choosing an option closes
 * the menu and calls [onSelect] only when the value changed. The row is one control for screen readers
 * (`Role.DropdownList`) that announces whether its menu is open; the options are a radio group. [enabled] false dims the row to 38 % and keeps it closed.
 *
 * This overload leaves the open state to the caller ([expanded], [onExpandedChange]); the gallery uses it to show the open
 * menu. The row is made to stand in a group (see [NcGroup]).
 */
@Composable
fun <T> NcSelectRow(
    title: String,
    options: List<T>,
    selected: T,
    optionText: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    value: String? = null,
) {
    val change = stringResource(R.string.cd_select_change)
    val state = stringResource(if (expanded && enabled) R.string.cd_select_expanded else R.string.cd_select_collapsed)
    Box(modifier) {
        NcListRow(
            title = title,
            subtitle = value ?: optionText(selected),
            icon = icon,
            modifier = Modifier
                .alpha(if (enabled) 1f else DISABLED_ALPHA)
                .ncFocusRing(NcShapes.field)
                .semantics { stateDescription = state }
                .clickable(enabled = enabled, onClickLabel = change, role = Role.DropdownList) { onExpandedChange(true) },
            trailing = { NcIcon(NcIcons.ChevronDown, contentDescription = null, tint = NcTheme.colors.label3, size = 20.dp) },
        )
        NcDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { onExpandedChange(false) },
            offset = DpOffset(16.dp, 0.dp),
        ) {
            Column(Modifier.selectableGroup()) {
                options.forEach { option ->
                    NcMenuChoiceItem(
                        text = optionText(option),
                        selected = option == selected,
                        onClick = {
                            onExpandedChange(false)
                            if (option != selected) onSelect(option)
                        },
                    )
                }
            }
        }
    }
}

/**
 * Gallery only (debug scenarios): the self-managing select row with exactly this title starts with its menu open, to look
 * at it on a real page. It stays internal and null in the app; production code never provides it.
 */
internal val LocalSelectRowOpenAtStart = compositionLocalOf<String?> { null }

/** [NcSelectRow] that keeps its open state itself (`rememberSaveable`, so a rotation keeps the menu open). */
@Composable
fun <T> NcSelectRow(
    title: String,
    options: List<T>,
    selected: T,
    optionText: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    value: String? = null,
) {
    val openAtStart = LocalSelectRowOpenAtStart.current
    var expanded by rememberSaveable { mutableStateOf(openAtStart != null && openAtStart == title) }
    // A row that gets disabled while its menu is open closes the menu, so it does not reopen when the row is enabled again.
    LaunchedEffect(enabled) { if (!enabled) expanded = false }
    NcSelectRow(title, options, selected, optionText, onSelect, expanded, { expanded = it }, modifier, icon, enabled, value)
}
