package de.lulurobb.nckalender.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/** The navigation icon of a top bar: menu (main view) or back arrow or close cross (sub screens). */
data class NavAction(@DrawableRes val icon: Int, val description: String, val onClick: () -> Unit)

/** Where the title of a top bar stands. */
enum class TopBarTitleAlign {
    /** Centred, 18/600: the main view. */
    Center,

    /** Left, 22/500: edit screens (full screen dialogs). */
    Start,
}

/**
 * The docked top bar (DESIGN 4, 5.2, 5.7): full width, 56 high plus the status bar area, [BarSurface] material,
 * no line (the content of sub screens runs under it; [separator] adds the 1 px `sep` of the main view). The
 * [navigation] icon button sits 16 dp from the left edge, [actions] on the right. [title] null leaves the bar
 * without a title (view screens show a large title in the content). [titleSecondary] is the quiet part after
 * the title ("KW 50", AN-17), shown in `label-2`. [below] holds the switcher row and the sync hint of the main
 * view. [withStatusBar] false leaves out the status bar inset (only for stacked bars in the gallery). [blur] false keeps the
 * bar opaque while nothing has scrolled under it (see [BarSurface]).
 */
@Composable
fun NcTopBar(
    title: String?,
    modifier: Modifier = Modifier,
    navigation: NavAction? = null,
    titleSecondary: String? = null,
    titleAlign: TopBarTitleAlign = TopBarTitleAlign.Center,
    separator: Boolean = false,
    withStatusBar: Boolean = true,
    blur: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    below: @Composable ColumnScope.() -> Unit = {},
) {
    val colors = NcTheme.colors
    BarSurface(modifier.fillMaxWidth(), blur = blur) {
        Column(if (withStatusBar) Modifier.statusBarsPadding() else Modifier) {
            TopBarRow(
                centered = titleAlign == TopBarTitleAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(NcTheme.dimens.topBar)
                    .padding(start = 4.dp, end = 8.dp),
                navigation = {
                    if (navigation != null) {
                        NcIconButton(navigation.icon, navigation.description, navigation.onClick, tint = colors.label)
                    }
                },
                title = {
                    if (title != null) {
                        val start = titleAlign == TopBarTitleAlign.Start
                        val text = remember(title, titleSecondary, colors.label2) {
                            buildAnnotatedString {
                                append(title)
                                if (titleSecondary != null) {
                                    append(" ")
                                    withStyle(SpanStyle(color = colors.label2, fontWeight = FontWeight.SemiBold)) {
                                        append("\u00B7 ")
                                        append(titleSecondary)
                                    }
                                }
                            }
                        }
                        Text(
                            text,
                            style = if (start) NcTheme.type.title else NcTheme.type.titleSmall,
                            color = colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = if (start) TextAlign.Start else TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = if (start) (if (navigation == null) 12.dp else 4.dp) else 0.dp)
                                .semantics { heading() },
                        )
                    }
                },
                actions = { Row(verticalAlignment = Alignment.CenterVertically, content = actions) },
            )
            below()
            if (separator) NcSeparator()
        }
    }
}

/**
 * The row of a top bar. With [centered] the title is centred in the bar: it gets the same space on both sides, the width
 * of the wider one of navigation and actions, so a "Heute" button on the right does not push it off centre (AN-17).
 * Without it the title starts after the navigation and ends before the actions.
 */
@Composable
private fun TopBarRow(
    centered: Boolean,
    modifier: Modifier,
    navigation: @Composable () -> Unit,
    title: @Composable () -> Unit,
    actions: @Composable () -> Unit,
) {
    Layout(
        content = {
            Box(Modifier.layoutId(TopBarSlot.Navigation)) { navigation() }
            Box(Modifier.layoutId(TopBarSlot.Title)) { title() }
            Box(Modifier.layoutId(TopBarSlot.Actions)) { actions() }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val nav = measurables.first { it.layoutId == TopBarSlot.Navigation }.measure(loose)
        val act = measurables.first { it.layoutId == TopBarSlot.Actions }.measure(loose)
        val side = if (centered) maxOf(nav.width, act.width) else 0
        val titleWidth = (constraints.maxWidth - if (centered) 2 * side else nav.width + act.width).coerceAtLeast(0)
        val titlePlaceable = measurables.first { it.layoutId == TopBarSlot.Title }
            .measure(loose.copy(minWidth = titleWidth, maxWidth = titleWidth))
        val height = constraints.maxHeight
        layout(constraints.maxWidth, height) {
            nav.placeRelative(0, (height - nav.height) / 2)
            act.placeRelative(constraints.maxWidth - act.width, (height - act.height) / 2)
            titlePlaceable.placeRelative(if (centered) side else nav.width, (height - titlePlaceable.height) / 2)
        }
    }
}

private enum class TopBarSlot { Navigation, Title, Actions }

/**
 * The filled action of an edit screen's bar ("Speichern", "Fertig", "Importieren", DESIGN 5.7): a filled button whose
 * right edge stands 16 from the screen edge (the bar row has 8 end padding, the button 8 more).
 */
@Composable
fun NcBarButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    NcButton(text = text, onClick = onClick, modifier = modifier.padding(end = 8.dp), enabled = enabled, horizontalPadding = 20.dp)
}

/** A text button in a bar: 48 high, 16 at the sides (the "Heute" button of the main view, AN-17). */
@Composable
fun NcBarTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = NcTheme.colors.accentInk) {
    NcTextButton(text, onClick, modifier, color = color, height = NcTheme.dimens.touchTarget, horizontalPadding = 16.dp)
}

/** One destination of the navigation bar. */
data class NavItem(@DrawableRes val icon: Int, val label: String)

/**
 * The docked navigation bar (DESIGN 4, AN-16): [BarSurface] material, 72 high with a 1 px `sep` on top, followed
 * by the system gesture area (the bar extends under it). Three equal destinations: an indicator of 56 x 32
 * (radius 16) with the 24 dp icon, the label (12/500) below. Active: indicator `accent-soft`, icon in accent ink,
 * label `label` 600. Inactive: icon and label `label-2`. The press layer shows on the indicator only. The 72 dp are a
 * minimum: with a large font scale the bar grows.
 */
@Composable
fun NcNavigationBar(
    items: List<NavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    BarSurface(modifier.fillMaxWidth(), dense = true) {
        Column {
            Box(Modifier.fillMaxWidth().heightIn(min = NcTheme.dimens.navBar)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    items.forEachIndexed { index, item ->
                        NavBarItem(item, selected = index == selectedIndex, onClick = { onSelect(index) }, modifier = Modifier.weight(1f))
                    }
                }
                NcSeparator()
            }
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}

/**
 * The height of the docked [NcNavigationBar] as the content above it sees it: the 72 dp of the bar plus the system
 * gesture area under it. Use it to place things above the bar (the plus button stands this plus 16 dp above the
 * bottom edge). With a large font scale the bar can grow beyond this value.
 */
@Composable
fun navigationBarHeight(): Dp = NcTheme.dimens.navBar + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

@Composable
private fun NavBarItem(item: NavItem, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = NcTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Column(
        modifier = modifier
            .fillMaxHeight()
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(top = 12.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .size(NcTheme.dimens.navIndicatorWidth, NcTheme.dimens.navIndicatorHeight)
                .background(
                    when {
                        selected -> colors.accentSoft
                        pressed -> colors.press
                        else -> Color.Transparent
                    },
                    NcShapes.fab,
                ),
            contentAlignment = Alignment.Center,
        ) {
            NcIcon(item.icon, contentDescription = null, tint = if (selected) colors.accentInk else colors.label2)
        }
        Text(
            item.label,
            style = if (selected) NcTheme.type.labelStrong else NcTheme.type.label,
            color = if (selected) colors.label else colors.label2,
            maxLines = 2,
            textAlign = TextAlign.Center,
        )
    }
}

/** How a sync hint is coloured: neutral (offline, waiting) or warning (conflict, login rejected, SY-09). */
enum class SyncHintTone { Neutral, Warning }

/**
 * The sync hint block of the main view (SY-09, DESIGN 5.2): full width, 32 high, text centred 12/600 with a 16 dp
 * icon (at least 32 high, it grows with the font scale). Neutral: `fill-3` and `label-2`. Warning: `warning` with
 * the readable ink (`onWarning`: white in the light theme, dark in the dark theme, 4.5:1 on both). Sits below the
 * switcher row, inside the top bar material. The bar is full width, its pointer target is the 48 dp Compose gives
 * every target.
 */
@Composable
fun NcSyncHint(
    text: String,
    @DrawableRes icon: Int,
    tone: SyncHintTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    val container = if (tone == SyncHintTone.Warning) colors.warning else colors.fill3
    val content = if (tone == SyncHintTone.Warning) colors.onWarning else colors.label2
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NcTheme.dimens.syncHint)
            .background(container)
            .ncFocusRing(RectangleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcIcon(icon, contentDescription = null, tint = content, size = 16.dp)
        Text(text, style = NcTheme.type.labelStrong, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The footer bar (DESIGN 5.7): docked at the bottom, [BarSurface] material, 1 px `sep` on top, 12 above and
 * below, 16 at the sides, plus the system gesture area. Holds one wide button ("Termin löschen").
 */
@Composable
fun NcFooterBar(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    BarSurface(modifier.fillMaxWidth()) {
        Column {
            NcSeparator()
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), content = content)
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}
