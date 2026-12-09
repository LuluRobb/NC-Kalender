package de.lulurobb.nckalender.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.theme.FilledRipple
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/** The button variants of DESIGN 4: all capsules, 40 high (wide 48), text 14/600. */
enum class NcButtonStyle {
    /** `accent-fill` with white text. */
    Filled,

    /** `accent-soft` with accent text. */
    Tonal,

    /** 1 px outline, accent text. */
    Outlined,

    /** 1 px danger outline and danger text: delete, log out. */
    OutlinedDestructive,
}

/**
 * A capsule button (DESIGN 4); disabled it turns grey (fill and text) like Android buttons. [wide] makes it full width and 48 high (footer bars, login), [small] 32 high. These
 * are minimum heights: with a large font scale the button grows with its text. The hit area is at least 48 x 48
 * (`minimumInteractiveComponentSize`), also for the 40 and 32 dp variants. [icon] is an optional leading icon of
 * 20 dp (for example the bin of "Termin löschen"). Keyboard focus shows a ring ([ncFocusRing]).
 */
@Composable
fun NcButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: NcButtonStyle = NcButtonStyle.Filled,
    wide: Boolean = false,
    small: Boolean = false,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
    horizontalPadding: Dp = if (small) 16.dp else 24.dp,
) {
    val colors = NcTheme.colors
    val container: Color
    val content: Color
    val borderColor: Color?
    when (style) {
        NcButtonStyle.Filled -> { container = colors.accentFill; content = colors.onAccent; borderColor = null }
        NcButtonStyle.Tonal -> { container = colors.accentSoft; content = colors.accentInk; borderColor = null }
        NcButtonStyle.Outlined -> { container = Color.Transparent; content = colors.accentInk; borderColor = colors.outline }
        NcButtonStyle.OutlinedDestructive -> { container = Color.Transparent; content = colors.danger; borderColor = colors.danger }
    }
    // Disabled like Android: a grey fill (filled and tonal) or a grey outline, grey text; not a faded accent colour.
    val disabledContainer = if (style == NcButtonStyle.Filled || style == NcButtonStyle.Tonal) colors.fill2 else Color.Transparent
    val shownContainer = if (enabled) container else disabledContainer
    val shownContent = if (enabled) content else colors.label3
    val shownBorder = if (enabled || borderColor == null) borderColor else colors.sep
    val height = when {
        wide -> NcTheme.dimens.buttonWide
        small -> NcTheme.dimens.buttonSmall
        else -> NcTheme.dimens.button
    }
    val shape = NcShapes.capsule
    FilledRipple(strong = style == NcButtonStyle.Filled) {
        Box(
            modifier = modifier
                .minimumInteractiveComponentSize()
                .then(if (wide) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = height)
                .clip(shape)
                .background(shownContainer)
                .then(if (shownBorder != null) Modifier.border(1.dp, shownBorder, shape) else Modifier)
                .ncFocusRing(shape, if (style == NcButtonStyle.Filled) colors.label else colors.accent)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    // The ripple takes the text colour: the default (label) is nearly invisible on the accent fill.
                    indication = ripple(color = shownContent),
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(horizontal = horizontalPadding, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) NcIcon(icon, contentDescription = null, tint = shownContent, size = 20.dp)
                Text(text, style = NcTheme.type.button, color = shownContent, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * A text button (accent text, [destructive] danger text): dialog buttons and "Heute". [height] 40 by default (a
 * minimum, it grows with the font scale), 48 in the top bar; the hit area is at least 48 x 48. [onClickLabel] says what a
 * tap does for screen readers (the name stays the visible text).
 */
@Composable
fun NcTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = NcTheme.colors.accentInk,
    destructive: Boolean = false,
    enabled: Boolean = true,
    height: Dp = NcTheme.dimens.button,
    horizontalPadding: Dp = 12.dp,
    onClickLabel: String? = null,
) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = height)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(NcShapes.capsule)
            .ncFocusRing(NcShapes.capsule)
            .clickable(enabled = enabled, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = NcTheme.type.button,
            color = if (destructive) NcTheme.colors.danger else color,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * An icon button: 48 touch target, 24 icon, a round ripple of 40 while pressed (DESIGN 4). [tint] is the
 * label colour of the second level; in bars the caller passes the label colour. Keyboard focus shows a ring.
 */
@Composable
fun NcIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = NcTheme.colors.label2,
    enabled: Boolean = true,
    filled: Boolean = false,
) {
    val colors = NcTheme.colors
    Box(
        modifier = modifier
            .size(NcTheme.dimens.touchTarget)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(NcShapes.circle)
            .ncFocusRing(NcShapes.circle)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = NcTheme.dimens.iconButtonState / 2),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(NcTheme.dimens.iconButtonState)
                .then(if (filled) Modifier.background(colors.fill2, NcShapes.circle) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            NcIcon(icon, contentDescription, tint = tint)
        }
    }
}

/** The plus button: 56 x 56, radius 16, `accent-fill`, white plus, opaque with shadow `el3` (DESIGN 4). */
@Composable
fun NcFab(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    FilledRipple(strong = true) {
        Box(
            modifier = modifier
                .size(NcTheme.dimens.fab)
                .shadow(NcTheme.elevation.el3, NcShapes.fab)
                .clip(NcShapes.fab)
                .background(colors.accentFill)
                .ncFocusRing(NcShapes.fab, colors.label)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = colors.onAccent),
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            NcIcon(icon, contentDescription, tint = colors.onAccent)
        }
    }
}

/** Opacity of a disabled element. */
internal const val DISABLED_ALPHA = 0.38f
