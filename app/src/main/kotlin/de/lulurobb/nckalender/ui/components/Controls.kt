package de.lulurobb.nckalender.ui.components

import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.ripple
import androidx.compose.foundation.indication
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcMotion
import de.lulurobb.nckalender.ui.theme.FilledRipple
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.avatarInkFor
import de.lulurobb.nckalender.viewlogic.color.avatarPaletteColor
import de.lulurobb.nckalender.viewlogic.color.ColorMath

/**
 * The Android switch of DESIGN 5: 52 x 32. Off: track `fill-2` with a 2 px `outline` ring and a 16 dp `outline`
 * knob. On: track `accent-fill`, white 24 dp knob. The knob moves in 200 ms (`ease-out`) with `graphicsLayer`
 * (translation and scale), never through layout (DESIGN 1: no animating of width, height or position). While pressed a
 * round ripple of 40 dp shows around the knob. [onCheckedChange] null makes it a pure display: put it in a row
 * that is `toggleable` (see [NcSwitchRow]), which then owns the semantics.
 */
@Composable
fun NcSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = NcTheme.colors
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(NcMotion.DUR_2, easing = NcMotion.easeOut),
        label = "switch",
    )
    val interaction = remember { MutableInteractionSource() }
    val track = if (checked) colors.accentFill else colors.fill2
    Box(
        modifier = modifier
            .size(width = NcTheme.dimens.switchWidth, height = NcTheme.dimens.touchTarget)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .then(
                if (onCheckedChange != null) {
                    Modifier.ncFocusRing(NcShapes.capsule).toggleable(
                        value = checked,
                        enabled = enabled,
                        role = Role.Switch,
                        interactionSource = interaction,
                        indication = null,
                        onValueChange = onCheckedChange,
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(NcTheme.dimens.switchWidth, NcTheme.dimens.switchHeight)
                .clip(NcShapes.capsule)
                .background(track)
                .then(if (checked) Modifier else Modifier.border(2.dp, colors.outline, NcShapes.capsule)),
        ) {
            Box(
                Modifier
                    .size(24.dp)
                    .graphicsLayer {
                        // Knob 16 dp off, 24 dp on; left 8 dp off, 24 dp on; top 8 dp off, 4 dp on.
                        val scale = (16f + 8f * progress) / 24f
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = scale
                        scaleY = scale
                        translationX = (8f + 16f * progress).dp.toPx()
                        translationY = (8f - 4f * progress).dp.toPx()
                    }
                    .background(if (checked) Color.White else colors.outline, NcShapes.circle),
            )
        }
        if (onCheckedChange != null) {
            // The ripple follows the knob: an unbounded 20 dp circle in a box outside the clip of the track (knob centre:
            // 16 + 16 * progress from the left). The toggle above takes the touch (indication = null), this box only shows it.
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset(x = (16f + 16f * progress).dp.roundToPx() - 20.dp.roundToPx(), y = 0) }
                    .size(NcTheme.dimens.iconButtonState)
                    .indication(interaction, ripple(bounded = false, radius = 20.dp)),
            )
        }
    }
}

/** The radio button: ring 20 with 2 px `label-2`; selected ring `accent` with a dot of 10 (DESIGN 5). */
@Composable
fun NcRadio(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = NcTheme.colors
    Box(
        modifier = modifier
            .size(NcTheme.dimens.radioRing)
            .border(2.dp, if (selected) colors.accentInk else colors.label2, NcShapes.circle),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.size(10.dp).background(colors.accentInk, NcShapes.circle))
    }
}

/**
 * The segmented switcher (Arbeitswoche | Woche | Monat, AN-01): at least 36 high capsule with a 1 px `outline`, 1 px
 * dividers, selected segment `accent-soft` with accent ink text 600, no check mark. [selectedIndex] null selects
 * none (the day view). It fills the width it gets; the bar adds the 16 dp margins (see [NcSwitcherRow]). The
 * segments are one `selectableGroup` of radio buttons for screen readers. The segments are 36 high, their touch
 * target is the 48 dp that Compose gives every pointer target (the switcher row is 52 high).
 */
@Composable
fun NcSegmentedSwitch(
    options: List<String>,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = NcTheme.dimens.segmentHeight)
            .clip(NcShapes.capsule)
            .border(1.dp, colors.outline, NcShapes.capsule)
            .selectableGroup(),
    ) {
        options.forEachIndexed { index, label ->
            if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(colors.outline))
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(if (selected) colors.accentSoft else Color.Transparent)
                    .ncFocusRing(NcShapes.capsule)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(index) })
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = if (selected) NcTheme.type.button else NcTheme.type.bodySmallMedium,
                    color = if (selected) colors.accentInk else colors.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** The switcher row of the top bar: 52 high, 16 at the sides, 4 above and 12 below the 36 dp switcher. */
@Composable
fun NcSwitcherRow(
    options: List<String>,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = NcTheme.dimens.switcherRow)
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
    ) {
        NcSegmentedSwitch(options, selectedIndex, onSelect)
    }
}

/**
 * A selection chip: at least 32 high, radius 8, 14/500, hit area at least 48 x 48. Off: 1 px `outline`. On:
 * `accent-soft` with accent ink text and a check mark of 18 dp in front (DESIGN 5). With [multiSelect] the chip is a
 * checkbox for screen readers (several chips can be on), else a radio button (one of a group).
 */
@Composable
fun NcChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    multiSelect: Boolean = false,
) {
    val colors = NcTheme.colors
    ChipFrame(
        selected = selected,
        selectedContainer = colors.accentSoft,
        selectedContent = colors.accentInk,
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        multiSelect = multiSelect,
    )
}

/**
 * A calendar chip of the form (TE-01): off with a 12 dp dot in the calendar colour, on filled with the calendar
 * colour and the readable text colour for it ([ColorMath.inkFor], DA-06).
 */
@Composable
fun NcCalendarChip(
    text: String,
    calendarColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    multiSelect: Boolean = false,
) {
    ChipFrame(
        selected = selected,
        selectedContainer = calendarColor,
        selectedContent = Color(ColorMath.inkFor(calendarColor.toArgb())),
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        multiSelect = multiSelect,
        dot = calendarColor,
    )
}

@Composable
private fun ChipFrame(
    selected: Boolean,
    selectedContainer: Color,
    selectedContent: Color,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    multiSelect: Boolean,
    dot: Color? = null,
) {
    val colors = NcTheme.colors
    // The ripple takes the content colour of a selected chip: the default (label) is weak on the accent container.
    val interaction = remember { MutableInteractionSource() }
    val rippleIndication = ripple(color = if (selected) selectedContent else Color.Unspecified)
    val action = if (multiSelect) {
        Modifier.toggleable(
            value = selected,
            interactionSource = interaction,
            indication = rippleIndication,
            enabled = enabled,
            role = Role.Checkbox,
            onValueChange = { onClick() },
        )
    } else {
        Modifier.selectable(
            selected = selected,
            interactionSource = interaction,
            indication = rippleIndication,
            enabled = enabled,
            role = Role.RadioButton,
            onClick = onClick,
        )
    }
    FilledRipple(strong = selected) {
        Row(
            modifier = modifier
                .minimumInteractiveComponentSize()
                .heightIn(min = NcTheme.dimens.chip)
                .alpha(if (enabled) 1f else DISABLED_ALPHA)
                .clip(NcShapes.chip)
                .then(
                    if (selected) {
                        Modifier.background(selectedContainer)
                    } else {
                        Modifier.border(1.dp, colors.outline, NcShapes.chip)
                    },
                )
                .ncFocusRing(NcShapes.chip)
                .then(action)
                .padding(start = if (selected) 8.dp else 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected) {
                NcIcon(NcIcons.CheckBold, contentDescription = null, tint = selectedContent, size = 18.dp)
            } else if (dot != null) {
                Box(Modifier.size(12.dp).background(dot, NcShapes.circle))
            }
            Text(
                text,
                style = NcTheme.type.bodySmallMedium,
                color = if (selected) selectedContent else colors.label,
                maxLines = 2,
            )
        }
    }
}

/**
 * An input chip with a remove cross (reminder, attendee): 1 px `outline`, at least 32 high, text 14/500. [leading] is the
 * 24 dp avatar of an attendee chip (DESIGN 6.9 point 7), 4 from the chip's left edge and 8 before the text. The cross has a
 * hit area of 48 x 48 (the layout is 48 high; the visible chip stays 32), it overlaps the chip's right end.
 */
@Composable
fun NcInputChip(
    text: String,
    onRemove: () -> Unit,
    removeDescription: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = NcTheme.colors
    Box(modifier.heightIn(min = NcTheme.dimens.touchTarget)) {
        // The visible chip ends 7 dp before the box; the 48 dp cross is centred 17 dp from the chip's right edge.
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(end = 7.dp)
                .heightIn(min = NcTheme.dimens.chip)
                .clip(NcShapes.chip)
                .border(1.dp, colors.outline, NcShapes.chip)
                .padding(start = if (leading != null) 4.dp else 16.dp, end = 30.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) leading()
            Text(text, style = NcTheme.type.bodySmallMedium, color = colors.label, maxLines = 2)
        }
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .size(NcTheme.dimens.touchTarget)
                .clip(NcShapes.circle)
                .ncFocusRing(NcShapes.circle)
                .clickable(role = Role.Button, onClickLabel = removeDescription, onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            NcIcon(NcIcons.Close, contentDescription = removeDescription, tint = colors.label2, size = 18.dp)
        }
    }
}

/** The "+ Erinnerung" chip: accent ink text on a 1 px `outline` (DESIGN 5, 6.9), hit area at least 48 x 48. */
@Composable
fun NcAddChip(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = NcTheme.colors
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = NcTheme.dimens.chip)
            .clip(NcShapes.chip)
            .border(1.dp, colors.outline, NcShapes.chip)
            .ncFocusRing(NcShapes.chip)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 8.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcIcon(NcIcons.Add, contentDescription = null, tint = colors.accentInk, size = 18.dp)
        Text(text, style = NcTheme.type.bodySmallMedium, color = colors.accentInk, maxLines = 2)
    }
}

/**
 * A horizontally scrollable chip row with 8 dp between the chips (`chiprow`). The 16 dp at both ends are content
 * padding inside the scroll area, so the first chip starts 16 dp from the screen edge and the chips scroll out at the
 * screen edge, not 16 dp before it. Therefore place the row full width, without any side padding around it.
 */
@Composable
fun NcChipRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = NcTheme.dimens.pageMargin),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

/**
 * A date or time pill of the form: at least 36 high, radius 8, `fill-2`, 16/500 with tabular digits (DESIGN 6.9), hit
 * area at least 48 x 48. [enabled] false (a locked date) keeps the pill readable: the fill stays, the text turns
 * `label-2` instead of fading the whole pill.
 */
@Composable
fun NcPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = NcTheme.dimens.pill)
            .clip(NcShapes.chip)
            .background(NcTheme.colors.fill2)
            .ncFocusRing(NcShapes.chip)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = NcTheme.type.bodyStrong,
            color = if (enabled) NcTheme.colors.label else NcTheme.colors.label2,
            maxLines = 2,
        )
    }
}

/**
 * A round avatar (DESIGN 5), 40 dp by default. With an [image] (the profile picture of the account, KO-12) the picture fills the circle.
 * Without one the initials stand on a colour: the colour of the Nextcloud palette for [seed] (the display name, else the user id; white
 * or black text by contrast), or, when no seed is given, `accent-soft` with `accent` ink (attendee and sharee chips, people rows). Below
 * 32 dp (the 24 dp avatar of an attendee chip) the initials are 10/600, so two letters fit the circle.
 *
 * [badge] puts a check mark badge at the bottom right (18 dp circle in `accent`, white check 12 dp, 2 dp ring in [badgeRing], which is the
 * colour of the surface under the avatar): it marks the active account. The avatar is decoration only: it has no description and its
 * initials are hidden from screen readers, the text next to it carries the meaning. The nodes carry the test tags [AVATAR_IMAGE_TAG] and
 * [AVATAR_INITIALS_TAG].
 */
@Composable
fun NcAvatar(
    initials: String,
    modifier: Modifier = Modifier,
    image: ImageBitmap? = null,
    seed: String? = null,
    size: Dp = NcTheme.dimens.avatar,
    badge: Boolean = false,
    badgeRing: Color = NcTheme.colors.group,
) {
    val small = size < 32.dp
    Box(modifier.size(size)) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(NcShapes.circle).testTag(AVATAR_IMAGE_TAG),
            )
        } else {
            val background = if (seed != null) Color(avatarPaletteColor(seed)) else NcTheme.colors.accentSoft
            val ink = if (seed != null) Color(avatarInkFor(background.toArgb())) else NcTheme.colors.accentInk
            Box(
                modifier = Modifier.fillMaxSize().background(background, NcShapes.circle).testTag(AVATAR_INITIALS_TAG),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    initials,
                    style = NcTheme.type.body.copy(
                        fontSize = when {
                            small -> 10.sp
                            // The account avatars follow DESIGN 5 (0,4 x diameter, fixed in dp so a large system font never overflows the circle).
                            seed != null -> with(LocalDensity.current) { (size * 0.4f).toSp() }
                            else -> 15.sp
                        },
                        lineHeight = if (small) 12.sp else NcTheme.type.body.lineHeight,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = ink,
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
        if (badge) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 3.dp, y = 3.dp)
                    .size(22.dp)
                    .background(badgeRing, NcShapes.circle)
                    .padding(2.dp)
                    .background(NcTheme.colors.accent, NcShapes.circle),
                contentAlignment = Alignment.Center,
            ) {
                NcIcon(NcIcons.CheckBold, contentDescription = null, tint = Color.White, size = 12.dp)
            }
        }
    }
}

/** Test tag of an [NcAvatar] that shows a picture. */
const val AVATAR_IMAGE_TAG = "nc-avatar-image"

/** Test tag of an [NcAvatar] that shows initials. */
const val AVATAR_INITIALS_TAG = "nc-avatar-initials"
