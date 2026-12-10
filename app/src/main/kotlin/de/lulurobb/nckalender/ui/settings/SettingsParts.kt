package de.lulurobb.nckalender.ui.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcAvatar
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcChoiceChip
import de.lulurobb.nckalender.ui.components.NcFieldLabel
import de.lulurobb.nckalender.ui.components.ncContentWidth
import de.lulurobb.nckalender.ui.components.BarSurface
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcKeyValueRow
import de.lulurobb.nckalender.ui.components.NcLargeTitle
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.barSource
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/*
 * Building blocks of the settings pages (DESIGN 5.11). The settings row with the icon in an accent circle and the
 * account card exist only here; everything else comes from `ui/components`.
 */

/**
 * The frame of every settings screen (DESIGN 5.7, 5.11): grouped background, the translucent top bar with a back arrow
 * ([onBack] null on the root, which has none and no bar row, only the status bar area), and the [body] scrolling under the bar. The body is the blur source of
 * the bars and gets the padding that keeps its first and last content clear of the bars: [PaddingValues] with the top
 * bar and, below, [bottomBarHeight] (the navigation bar of the main view, 0 on screens without one) or the system
 * navigation inset.
 */
@Composable
internal fun SettingsFrame(
    onBack: (() -> Unit)?,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
    body: @Composable (PaddingValues) -> Unit,
) {
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // The root has no back arrow and so no bar row: its title stands right under the status bar (like the dummy).
    val top = if (onBack != null) statusBar + NcTheme.dimens.topBar else statusBar
    val systemBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottom = if (bottomBarHeight > 0.dp) bottomBarHeight else systemBottom
    // How far the body has been scrolled by the user, from the nested scroll of whatever scrolls inside (a scrolling column or
    // a lazy list). Until something has scrolled under the bar it stays opaque: its blur would smear the large title right
    // below it into its lower edge (design review of 09.12.2026, "ghost strip").
    val scroll = remember { ScrolledAmount() }
    Box(modifier.fillMaxSize().background(NcTheme.colors.bgGrouped)) {
        Box(Modifier.fillMaxSize().nestedScroll(scroll).barSource()) { body(PaddingValues(top = top, bottom = bottom + 16.dp)) }
        if (onBack != null) {
            NcTopBar(
                title = null,
                navigation = NavAction(NcIcons.Back, stringResource(R.string.cd_back), onBack),
                modifier = Modifier.align(Alignment.TopCenter),
                blur = scroll.scrolled,
            )
        } else {
            // Only the status bar area keeps the bar material, so the content scrolls under it legibly.
            BarSurface(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(statusBar), blur = scroll.scrolled) {}
        }
    }
}

/**
 * Sums up the scrolling that the content below reports through nested scroll: [scrolled] is true while the content stands
 * more than half a pixel away from its start. Programmatic scrolling does not pass nested scroll; it leaves the value as it
 * is, which at worst keeps a bar opaque (the readable fallback).
 */
private class ScrolledAmount : NestedScrollConnection {
    private var offset by mutableFloatStateOf(0f)

    val scrolled: Boolean get() = offset > 0.5f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        offset = (offset - consumed.y).coerceAtLeast(0f)
        return Offset.Zero
    }
}

/** A settings page that scrolls as a whole: the large title, then [content]. [big] is the 32/40 title of the root. */
@Composable
internal fun SettingsScrollPage(
    title: String,
    onBack: (() -> Unit)?,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    SettingsFrame(onBack, bottomBarHeight, modifier) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).ncContentWidth().padding(padding)) {
            NcLargeTitle(title, big = big)
            content()
        }
    }
}

/**
 * A settings row (DESIGN 5.11): at least 72 high, the [icon] in a circle of 40 dp (`accent-soft`, icon in the accent),
 * the title (16), the current [value] (14, `label-2`) and a chevron. The whole row is one button for screen readers.
 */
@Composable
internal fun NcSettingsRow(
    @DrawableRes icon: Int,
    title: String,
    value: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .ncFocusRing(NcShapes.field)
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = NcTheme.dimens.listRowTwoLine)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).background(colors.accentSoft, NcShapes.circle), contentAlignment = Alignment.Center) {
            NcIcon(icon, contentDescription = null, tint = colors.accentInk, size = 20.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = NcTheme.type.body, color = colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (value != null) {
                Text(value, style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        NcIcon(NcIcons.ChevronRight, contentDescription = null, tint = colors.label3, size = 20.dp)
    }
}

/** The account card of the root (DESIGN 5.11): avatar 48, name 18/600, server 14, chevron; opens the account page. */
@Composable
internal fun NcAccountCard(
    initials: String,
    name: String,
    server: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .ncFocusRing(NcShapes.field)
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = NcTheme.dimens.listRowTwoLine)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcAvatar(initials, size = 48.dp)
        Column(Modifier.weight(1f)) {
            Text(name, style = NcTheme.type.titleSmall, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(server, style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        NcIcon(NcIcons.ChevronRight, contentDescription = null, tint = colors.label3, size = 20.dp)
    }
}

/**
 * An option field (DESIGN 5.11): the label (14/500, `label-2`) above a wrapping row of choice chips. [text] gives the
 * chip text of an option. The chips are one radio group for screen readers (each chip is a radio button).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChipField(
    label: String,
    options: List<T>,
    selected: T,
    text: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        NcFieldLabel(label)
        FlowRow(Modifier.padding(horizontal = 16.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                NcChoiceChip(text(option), selected = option == selected, onClick = { onSelect(option) })
            }
        }
    }
}

/** A group of key and value rows (DESIGN 5.11); each row is one element for screen readers. */
@Composable
internal fun KeyValueGroup(rows: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    NcGroup(modifier.padding(top = 16.dp)) {
        rows.forEachIndexed { index, (key, value) ->
            if (index > 0) NcRowDivider(startInset = 16.dp)
            NcKeyValueRow(key, value, Modifier.semantics(mergeDescendants = true) {})
        }
    }
}

/** A full width button with the 16 dp margin of the "wide button" rows of DESIGN 5.11. */
@Composable
internal fun WideButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: NcButtonStyle = NcButtonStyle.Tonal,
    enabled: Boolean = true,
) {
    Box(modifier.fillMaxWidth().padding(16.dp)) {
        NcButton(text, onClick, style = style, wide = true, enabled = enabled)
    }
}

/** A progress bar of 4 dp: `fill` track and `accent` bar; [progress] 0..1. [description] is read by screen readers. */
@Composable
internal fun ProgressBar(progress: Float, description: String, modifier: Modifier = Modifier) {
    val colors = NcTheme.colors
    val value = progress.coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(NcShapes.capsule)
            .background(colors.fill)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
            },
    ) {
        Box(Modifier.fillMaxWidth(value).fillMaxSize().background(colors.accent))
    }
}
