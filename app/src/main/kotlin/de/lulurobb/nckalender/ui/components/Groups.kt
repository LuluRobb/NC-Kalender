package de.lulurobb.nckalender.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * A group (DESIGN 4): `group` surface, radius 20, 16 dp margin at the sides. Rows inside are [NcListRow]s,
 * separated by [NcRowDivider]. A group is never nested in a card (DESIGN 2).
 */
@Composable
fun NcGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .padding(horizontal = NcTheme.dimens.pageMargin)
            .fillMaxWidth()
            .clip(NcShapes.group)
            .background(NcTheme.colors.group),
        content = content,
    )
}

/** A separator line of 1 dp in `sep`. [startInset] 56 starts it at the text column of a group row. */
@Composable
fun NcRowDivider(modifier: Modifier = Modifier, startInset: Dp = 56.dp) {
    Box(modifier.fillMaxWidth().padding(start = startInset).height(1.dp).background(NcTheme.colors.sep))
}

/** A full width separator of 1 dp in `sep` (below the bars, above footer bars). */
@Composable
fun NcSeparator(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(NcTheme.colors.sep))
}

/**
 * A row of a group (DESIGN 4): at least 56 high (72 with a [subtitle]), 16 at the sides, an optional 24 dp
 * [icon] in `label-2` with 16 to the text, [trailing] at the end. [onClick] makes the row tappable with the press
 * state layer.
 */
@Composable
fun NcListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    @DrawableRes icon: Int? = null,
    titleColor: Color = NcTheme.colors.label,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = NcTheme.colors
    val minHeight = if (subtitle != null) NcTheme.dimens.listRowTwoLine else NcTheme.dimens.listRow
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.ncFocusRing(NcShapes.field).clickable(role = Role.Button, onClick = onClick) else Modifier)
            .defaultMinSize(minHeight = minHeight)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) NcIcon(icon, contentDescription = null, tint = colors.label2)
        Column(Modifier.weight(1f)) {
            Text(title, style = NcTheme.type.body, color = titleColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) trailing()
    }
}

/** A section heading (exposed as a heading for screen readers): 14/500 `label-2`, 24 above, 8 below, 32 from the screen edge (no capitals, no colour). */
@Composable
fun NcSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = NcTheme.type.bodySmallMedium,
        color = NcTheme.colors.label2,
        modifier = modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    )
}

/** The large title of a view screen (a heading for screen readers): 28/36 bold (32/40 with [big], the settings root), 8 under the bar. */
@Composable
fun NcLargeTitle(text: String, modifier: Modifier = Modifier, big: Boolean = false) {
    Text(
        text,
        style = if (big) NcTheme.type.display else NcTheme.type.titleLarge,
        color = NcTheme.colors.label,
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp).semantics { heading() },
    )
}

/**
 * A notice area (read-only hint, conflict): `fill-3`, or `warning` at 14 % with [warning], radius 12,
 * text 14/20 (DESIGN 5.8).
 */
@Composable
fun NcNotice(text: String, modifier: Modifier = Modifier, warning: Boolean = false, action: (@Composable () -> Unit)? = null) {
    val colors = NcTheme.colors
    Row(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(NcShapes.field)
            .background(if (warning) colors.warningSoft else colors.fill3)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = NcTheme.type.bodySmall, color = colors.label, modifier = Modifier.weight(1f))
        if (action != null) action()
    }
}

/** A key and value row for value groups (settings sub pages): key `label-2` left, value right (DESIGN 5.11). */
@Composable
fun NcKeyValueRow(key: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(key, style = NcTheme.type.body, color = NcTheme.colors.label2)
        Text(value, style = NcTheme.type.body, color = NcTheme.colors.label, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
    }
}

/** A coloured dot, for example the calendar colour in a row. [size] 16 in the drawer, 12 in the detail. */
@Composable
fun NcColorDot(color: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Box(modifier.size(size).background(color, NcShapes.circle))
}

/**
 * A settings row with a switch (DESIGN 4, 5.11): the whole row is one `toggleable` with `Role.Switch` and merged
 * semantics, so a screen reader reads title, subtitle and state as one control and a tap anywhere toggles. The
 * switch inside is display only. [enabled] false dims the row to 38 %.
 */
@Composable
fun NcSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
) {
    NcListRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        modifier = modifier
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .ncFocusRing(NcShapes.field)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        trailing = { NcSwitch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

/** A row with a radio button (monthly mode, end of a recurrence): one `selectable` row with `Role.RadioButton`. */
@Composable
fun NcRadioRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    NcListRow(
        title = title,
        subtitle = subtitle,
        modifier = modifier
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .ncFocusRing(NcShapes.field)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        trailing = { NcRadio(selected) },
    )
}
