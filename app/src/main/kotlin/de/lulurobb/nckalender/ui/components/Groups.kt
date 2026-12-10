package de.lulurobb.nckalender.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * A group (DESIGN 5): `group` surface, radius 20, 16 dp margin at the sides. Rows inside are [NcListRow]s,
 * separated by [NcRowDivider]. A group is never nested in a card (DESIGN 1).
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
 * A row of a group (DESIGN 5): at least 56 high (72 with a [subtitle]), 16 at the sides, an optional 24 dp
 * [icon] in `label-2` ([iconTint] `danger` for a destructive row) with 16 to the text, [trailing] at the end. [onClick] makes the row tappable with the press
 * ripple.
 */
@Composable
fun NcListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    @DrawableRes icon: Int? = null,
    titleColor: Color = NcTheme.colors.label,
    onClick: (() -> Unit)? = null,
    iconTint: Color = NcTheme.colors.label2,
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
        if (icon != null) NcIcon(icon, contentDescription = null, tint = iconTint)
        Column(Modifier.weight(1f)) {
            Text(title, style = NcTheme.type.body, color = titleColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) trailing()
    }
}

/**
 * A row with a person or group (DESIGN 6.16, 6.9, 6.8): at least [minHeight] high (72; 64 in the detail), 16 at the sides,
 * the [leading] avatar or icon in a 40 wide column, 16 to the name (16, [titleMaxLines] lines) and the [subtitle] (14
 * `label-2`, one line), an optional [trailing] part. The same row serves the hits of "Teilen mit" and "Teilnehmer
 * hinzufügen" and the attendees of the detail. [onClick] makes it one button; [enabled] false keeps it from reacting.
 */
@Composable
fun NcPersonRow(
    title: String,
    subtitle: String?,
    leading: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    minHeight: Dp = 72.dp,
    titleMaxLines: Int = 1,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = NcTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.ncFocusRing(NcShapes.field).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .defaultMinSize(minHeight = minHeight)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.defaultMinSize(minWidth = 40.dp), contentAlignment = Alignment.Center) { leading() }
        Column(Modifier.weight(1f)) {
            Text(title, style = NcTheme.type.body, color = colors.label, maxLines = titleMaxLines, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
 * A notice area (read-only hint, invitation, conflict): radius 12, text 14/20 (DESIGN 6.8) with a leading icon 20, so a
 * notice never reads as a group. Neutral notices have the info icon in `label-2` on `fill-2` (the `fill-3` of the design
 * was too close to the group surface); [warning] notices the warning icon on `warning` at 14 %.
 */
@Composable
fun NcNotice(text: String, modifier: Modifier = Modifier, warning: Boolean = false, action: (@Composable () -> Unit)? = null) {
    val colors = NcTheme.colors
    Row(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(NcShapes.field)
            .background(if (warning) colors.warningSoft else colors.fill2)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcIcon(
            if (warning) NcIcons.Warning else NcIcons.Info,
            contentDescription = null,
            tint = if (warning) colors.warning else colors.label2,
            size = 20.dp,
        )
        Text(text, style = NcTheme.type.bodySmall, color = colors.label, modifier = Modifier.weight(1f))
        if (action != null) action()
    }
}

/**
 * A key and value row for value groups (settings sub pages, DESIGN 6.13): key `label-2` left, value right. A value that
 * does not fit on the line next to the key goes below the key, start aligned, instead of wrapping right aligned.
 */
@Composable
fun NcKeyValueRow(key: String, value: String, modifier: Modifier = Modifier) {
    val style = NcTheme.type.body
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
        val available = constraints.maxWidth
        val gap = with(LocalDensity.current) { KEY_VALUE_GAP.roundToPx() }
        val fits = remember(key, value, style, available, gap) {
            val keyWidth = measurer.measure(key, style, maxLines = 1).size.width
            val valueWidth = measurer.measure(value, style, maxLines = 1).size.width
            keyWidth + gap + valueWidth <= available
        }
        if (fits) {
            Row(horizontalArrangement = Arrangement.spacedBy(KEY_VALUE_GAP)) {
                Text(key, style = style, color = NcTheme.colors.label2)
                Text(value, style = style, color = NcTheme.colors.label, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(key, style = style, color = NcTheme.colors.label2)
                Text(value, style = style, color = NcTheme.colors.label)
            }
        }
    }
}

private val KEY_VALUE_GAP = 12.dp

/**
 * A coloured dot, for example the calendar colour in a row. [size] 16 in the drawer, 12 in the detail. [outlineLight] draws a
 * thin outline when the colour is too light against the page to stand out (the drawer dot).
 */
@Composable
fun NcColorDot(color: Color, modifier: Modifier = Modifier, size: Dp = 16.dp, outlineLight: Boolean = false) {
    Box(
        modifier.size(size).background(color, NcShapes.circle).then(if (outlineLight) Modifier.outlineIfLight(color.toArgb()) else Modifier),
    )
}

/**
 * A settings row with a switch (DESIGN 5, 6.13): the whole row is one `toggleable` with `Role.Switch` and merged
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
