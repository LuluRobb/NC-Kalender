package de.lulurobb.nckalender.ui.components

import androidx.compose.material3.ripple
import androidx.compose.foundation.indication
import androidx.compose.ui.draw.clip
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * The docked top bar (DESIGN 5, 6.2, 6.7): full width, 56 high plus the status bar area, [BarSurface] material,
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
    val start = titleAlign == TopBarTitleAlign.Start
    val text = remember(title, titleSecondary, colors.label2) {
        buildAnnotatedString {
            append(title.orEmpty())
            if (title != null && titleSecondary != null) {
                append(" ")
                withStyle(SpanStyle(color = colors.label2, fontWeight = FontWeight.SemiBold)) {
                    append("\u00B7 ")
                    append(titleSecondary)
                }
            }
        }
    }
    // The natural width of the centred title at the full title size (font scale and layout direction included): the row needs
    // it to decide whether the title fits at the bar centre. Measured here, not through the intrinsics of the auto size text.
    val measurer = rememberTextMeasurer()
    val titleStyle = NcTheme.type.titleSmall
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val naturalTitleWidth = remember(text, titleStyle, density, layoutDirection, start) {
        if (start || title == null) 0 else measurer.measure(text, titleStyle, softWrap = false, maxLines = 1).size.width
    }
    BarSurface(modifier.fillMaxWidth(), blur = blur) {
        Column(if (withStatusBar) Modifier.statusBarsPadding() else Modifier) {
            TopBarRow(
                centered = titleAlign == TopBarTitleAlign.Center,
                titleNaturalWidth = naturalTitleWidth,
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
                        Text(
                            text,
                            style = if (start) NcTheme.type.title else NcTheme.type.titleSmall,
                            color = colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            // The centred title shrinks down to 13 sp before it is cut off with an ellipsis, so "Dezember 2026 - KW 50"
                            // stays readable next to "Heute" and "+" on a 360 dp wide screen (AN-17).
                            autoSize = if (start) null else TextAutoSize.StepBased(
                                minFontSize = TITLE_MIN_SIZE,
                                maxFontSize = NcTheme.type.titleSmall.fontSize,
                                stepSize = 0.5.sp,
                            ),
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

/** The smallest size the centred title of a bar shrinks to before it is ellipsized. */
private val TITLE_MIN_SIZE = 13.sp

/**
 * The row of a top bar. With [centered] the title is centred in the bar: it gets the same space on both sides, the width
 * of the wider one of navigation and actions, so a "Heute" button on the right does not push it off centre (AN-17).
 * When the title does not fit in that centred space at its natural size (the actions are wider than the navigation, e.g.
 * "Heute" and "+"), it gets its natural width (at most the whole space between navigation and actions) as close to the bar
 * centre as the symbols allow: slightly off centre, but wider, so it shrinks less or not at all. Without [centered] the
 * title starts after the navigation and ends before the actions.
 */
@Composable
private fun TopBarRow(
    centered: Boolean,
    titleNaturalWidth: Int,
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
        val spanWidth = (constraints.maxWidth - nav.width - act.width).coerceAtLeast(0)
        val centeredWidth = (constraints.maxWidth - 2 * side).coerceAtLeast(0)
        val titleMeasurable = measurables.first { it.layoutId == TopBarSlot.Title }
        // Natural width of the title at full size (measured by the caller), at most the space between navigation and actions.
        val natural = if (centered) titleNaturalWidth.coerceAtMost(spanWidth) else 0
        val keepCentre = !centered || natural <= centeredWidth
        // Not centred: as wide as the title wants (at most the whole span) and as close to the bar centre as the symbols allow.
        val titleWidth = if (!centered) spanWidth else if (keepCentre) centeredWidth else natural
        val titleX = when {
            !centered -> nav.width
            keepCentre -> side
            else -> ((constraints.maxWidth - natural) / 2).coerceIn(nav.width, constraints.maxWidth - act.width - natural)
        }
        val titlePlaceable = titleMeasurable.measure(loose.copy(minWidth = titleWidth, maxWidth = titleWidth))
        val height = constraints.maxHeight
        layout(constraints.maxWidth, height) {
            nav.placeRelative(0, (height - nav.height) / 2)
            act.placeRelative(constraints.maxWidth - act.width, (height - act.height) / 2)
            titlePlaceable.placeRelative(titleX, (height - titlePlaceable.height) / 2)
        }
    }
}

private enum class TopBarSlot { Navigation, Title, Actions }

/**
 * The filled action of an edit screen's bar ("Speichern", "Fertig", "Importieren", DESIGN 6.7): a filled button whose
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
 * The docked navigation bar (DESIGN 5, AN-16): [BarSurface] material, 72 high with a 1 px `sep` on top, followed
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
 * gesture area under it. Use it to place things above the bar (the bottom padding of the pages is this plus
 * a small gap). With a large font scale the bar can grow beyond this value.
 */
@Composable
fun navigationBarHeight(): Dp = NcTheme.dimens.navBar + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/**
 * How much taller than [navigationBarHeight] the docked navigation bar really is (a large font scale makes it grow), reported
 * by the main view and read by the root to lift the snackbar above the bar. Null outside of an `AppRoot`.
 */
val LocalNavigationBarExtra = staticCompositionLocalOf<MutableState<Dp>?> { null }

@Composable
private fun NavBarItem(item: NavItem, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = NcTheme.colors
    val interaction = remember { MutableInteractionSource() }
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
                // The ripple lives on the indicator pill (the item itself takes the touch, indication = null above).
                .clip(NcShapes.fab)
                .indication(interaction, ripple())
                .background(if (selected) colors.accentSoft else Color.Transparent),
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
 * The sync hint block of the main view (SY-09, DESIGN 6.2): full width, 32 high, text centred 12/600 with a 16 dp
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
 * The footer bar (DESIGN 6.7): docked at the bottom, [BarSurface] material, 1 px `sep` on top, 12 above and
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
