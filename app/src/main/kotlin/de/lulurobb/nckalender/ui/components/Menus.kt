package de.lulurobb.nckalender.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The menu (three dots, suggestion lists; DESIGN 5): opaque `glass-solid`, radius 12, shadow `el1`, at least 200
 * wide, 8 above and below. Opaque on purpose (DA-01): it needs no blur, so it may be a popup window. [offset] moves
 * the menu from its anchor (the select row shifts it 16 dp in from the row edge). In the dark theme the menu has a 1 dp
 * `sep` border, as its surface hardly differs from the group it may open over.
 */
@Composable
fun NcDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        offset = offset,
        modifier = modifier.widthIn(min = 200.dp),
        shape = NcShapes.field,
        containerColor = NcTheme.colors.glassSolid,
        tonalElevation = 0.dp,
        shadowElevation = NcTheme.elevation.el1,
        // In dark the menu surface is hardly lighter than a group below it and the shadow does not show: a hairline marks the edge.
        border = if (NcTheme.colors.isDark) BorderStroke(1.dp, NcTheme.colors.sep) else null,
        content = content,
    )
}

/** A menu row: at least 48 high, 16 at the sides, 24 dp icon in `label-2` and text 16 with 12 between (DESIGN 5). */
@Composable
fun NcMenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    destructive: Boolean = false,
) {
    val colors = NcTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NcTheme.dimens.menuRow)
            .ncFocusRing(NcShapes.field)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) NcIcon(icon, contentDescription = null, tint = if (destructive) colors.danger else colors.label2)
        Text(
            text,
            style = NcTheme.type.body,
            color = if (destructive) colors.danger else colors.label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A choice row of a menu that picks one value (the select row, DESIGN 5): at least 48 high, 16 at the sides, a fixed 24 dp
 * leading slot (the check mark in `accent-ink` when [selected], empty otherwise, so the texts of all rows line up) and the
 * text 16 with 12 between. The selected text is `accent-ink` in medium weight. One `selectable` with `Role.RadioButton`;
 * put the items in a `selectableGroup` for screen readers.
 */
@Composable
fun NcMenuChoiceItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NcTheme.dimens.menuRow)
            .ncFocusRing(NcShapes.field)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp)) {
            if (selected) NcIcon(NcIcons.Check, contentDescription = null, tint = colors.accentInk)
        }
        Text(
            text,
            style = NcTheme.type.body,
            color = if (selected) colors.accentInk else colors.label,
            fontWeight = if (selected) FontWeight.Medium else null,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
