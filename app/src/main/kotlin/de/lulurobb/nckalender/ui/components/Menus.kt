package de.lulurobb.nckalender.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The menu (three dots, suggestion lists; DESIGN 5): opaque `glass-solid`, radius 12, shadow `el1`, at least 200
 * wide, 8 above and below. Opaque on purpose (DA-01): it needs no blur, so it may be a popup window.
 */
@Composable
fun NcDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.widthIn(min = 200.dp),
        shape = NcShapes.field,
        containerColor = NcTheme.colors.glassSolid,
        tonalElevation = 0.dp,
        shadowElevation = NcTheme.elevation.el1,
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
