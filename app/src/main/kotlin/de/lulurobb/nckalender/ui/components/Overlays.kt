package de.lulurobb.nckalender.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.theme.NcDimens
import de.lulurobb.nckalender.ui.theme.NcMotion
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/** Content of a sheet, drawn below the handle. */
typealias SheetContent = @Composable ColumnScope.() -> Unit

/** Drag distance (as a share of the size) and fling speed (px/s) from which a released sheet or drawer closes. */
private const val CLOSE_FRACTION = 1f / 3f
private const val CLOSE_VELOCITY = 1500f

/**
 * The close rule of sheet and drawer when the finger is released (DA-05): [distancePx] and [velocity] are positive
 * towards the closing direction (down for the sheet, left for the drawer). It closes after a third of
 * [sizePx] or with a fling of more than 1500 px/s, else it springs back.
 */
internal fun shouldCloseByDrag(distancePx: Float, velocity: Float, sizePx: Int): Boolean =
    distancePx > sizePx * CLOSE_FRACTION || velocity > CLOSE_VELOCITY

/**
 * Modal for screen readers and keyboards: hides the content behind an open sheet or drawer from accessibility and
 * takes it out of the focus order, so TalkBack and the D-pad stay in the overlay. Apply it to the screen layer while
 * [modalOpen]; the overlay itself is a sibling and stays reachable.
 */
fun Modifier.hiddenWhileModal(modalOpen: Boolean): Modifier =
    if (modalOpen) this.clearAndSetSemantics { }.focusProperties { canFocus = false } else this

/**
 * The scrim: dims everything behind, [alpha] follows the opening progress and the drag. For screen readers it is the
 * "Schließen" button that dismisses the overlay (the tap on it does the same for sighted users).
 */
@Composable
private fun Scrim(alpha: () -> Float, onDismiss: () -> Unit) {
    val label = stringResource(R.string.cd_close)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha() }
            .background(NcTheme.colors.scrim)
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .clearAndSetSemantics {
                contentDescription = label
                onClick(label = label) {
                    onDismiss()
                    true
                }
            },
    )
}

/**
 * The sheet host (DA-05, DESIGN 5, 9.4): a bottom sheet in the same window as the content, so that Haze can blur
 * what lies behind it (no `ModalBottomSheet` window). [sheet] null = closed. The sheet slides in from below in
 * 300 ms (`ease-out`), the scrim fades in; closing takes 200 ms (`ease-in`). Dragging the handle down closes
 * it when released after a third of its height or with a fling; at that moment [onDismiss] is called, the sheet
 * slides out while the scrim fades with the drag. The tap on the scrim and back dispatch call [onDismiss] too.
 * Width: full, top corners 28, opaque `glass-solid` ([BarSurface] with `overlay`, review decision), handle 32 x 4 in `outline`, 16 at the sides, 80 padding at
 * the bottom so that the last rows scroll above a snackbar. The sheet rises above the keyboard. [paneTitle] is the
 * title screen readers announce. A sheet that is already open when the host is composed (after rotation) shows at
 * once without the slide-in.
 *
 * Place it as the last child of a full screen `Box`, above the content that carries [barSource], and hide that
 * content with [hiddenWhileModal].
 */
@Composable
fun NcSheetHost(sheet: SheetContent?, onDismiss: () -> Unit, modifier: Modifier = Modifier, paneTitle: String? = null) {
    var last by remember { mutableStateOf(sheet) }
    val progress = remember { Animatable(if (sheet != null) 1f else 0f) }
    var dragPx by remember { mutableFloatStateOf(0f) }
    var heightPx by remember { mutableIntStateOf(0) }
    val reduced = NcTheme.reducedMotion
    val open = sheet != null
    LaunchedEffect(open) {
        if (sheet != null) {
            last = sheet
            if (progress.value < 1f) {
                dragPx = 0f
                progress.animateTo(1f, tween(if (reduced) NcMotion.DUR_1 else NcMotion.DUR_3, easing = NcMotion.easeOut))
            }
        } else if (last != null) {
            progress.animateTo(0f, tween(if (reduced) NcMotion.DUR_1 else NcMotion.DUR_2, easing = NcMotion.easeIn))
            last = null
            dragPx = 0f
        }
    }
    LaunchedEffect(sheet) { if (sheet != null) last = sheet }
    val shown = sheet ?: last ?: return
    BoxWithConstraints(modifier.fillMaxSize()) {
        val maxSheetHeight = maxHeight - 48.dp
        Scrim(
            alpha = { progress.value * (1f - (dragPx / heightPx.coerceAtLeast(1)).coerceIn(0f, 1f)) },
            onDismiss = onDismiss,
        )
        BarSurface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.ime)
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .onSizeChanged { heightPx = it.height }
                .graphicsLayer {
                    translationY = if (heightPx == 0) 0f else (1f - progress.value) * heightPx + dragPx.coerceAtLeast(0f)
                    alpha = if (heightPx == 0) 0f else 1f
                }
                .shadow(NcTheme.elevation.el1, NcShapes.sheet)
                .semantics { if (paneTitle != null) this.paneTitle = paneTitle },
            shape = NcShapes.sheet,
            overlay = true,
        ) {
            Column(Modifier.fillMaxWidth()) {
                SheetHandle(
                    onDrag = { delta -> dragPx = (dragPx + delta).coerceAtLeast(0f) },
                    onRelease = { velocity ->
                        if (shouldCloseByDrag(dragPx, velocity, heightPx)) {
                            // The close starts now: the state is updated at once, the sheet slides out with the drag.
                            onDismiss()
                            animate(dragPx, heightPx.toFloat(), animationSpec = tween(NcMotion.DUR_2, easing = NcMotion.easeIn)) { v, _ -> dragPx = v }
                        } else {
                            animate(dragPx, 0f, animationSpec = tween(NcMotion.DUR_2, easing = NcMotion.easeOut)) { v, _ -> dragPx = v }
                        }
                    },
                )
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp),
                ) {
                    shown()
                    Spacer(Modifier.height(NcTheme.dimens.overlayBottomPadding))
                }
                // The sheet reaches under the navigation bar, so its last line stays above the gesture area.
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}

/** The handle area of a sheet (22 dp high, handle 32 x 4 in `outline`): the place to drag the sheet down. */
@Composable
private fun SheetHandle(onDrag: (Float) -> Unit, onRelease: suspend (Float) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(NcTheme.dimens.sheetHandleArea)
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState(onDrag),
                onDragStopped = { velocity -> onRelease(velocity) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(NcTheme.dimens.sheetHandleWidth)
                .height(NcTheme.dimens.sheetHandleHeight)
                .background(NcTheme.colors.outline, NcShapes.bar),
        )
    }
}

/**
 * The title of a sheet: 22/28 `label`, 8 above and below, 16 at the sides inside the sheet content, so it starts at
 * the same edge as the text of the sheet rows ([NcListRow]); a heading for screen readers.
 */
@Composable
fun NcSheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = NcTheme.type.title,
        color = NcTheme.colors.label,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
    )
}

/**
 * The drawer frame (KA-07, DESIGN 6.6): from the left, the smaller of 320 dp and 86 % of the width, full height,
 * right corners 16, opaque `glass-solid` ([BarSurface] with `overlay`, review decision), shadow `el1`, 80 padding at the bottom. The scrim covers everything,
 * also the navigation bar (the host is the last child of the root `Box`). It opens in 300 ms (`ease-out`); it
 * closes by tapping the scrim, by back dispatch or by swiping the drawer to the left, at that moment [onClose] is
 * called and the scrim fades with the drag. There is no swipe from the screen edge to open it (KA-07). [open]
 * false = closed. [paneTitle] is announced by screen readers. A drawer that is open when the host is composed
 * (after rotation) shows at once without sliding in again.
 */
@Composable
fun NcDrawerHost(
    open: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    paneTitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var visible by remember { mutableStateOf(open) }
    val progress = remember { Animatable(if (open) 1f else 0f) }
    var dragPx by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableIntStateOf(0) }
    val reduced = NcTheme.reducedMotion
    LaunchedEffect(open) {
        if (open) {
            visible = true
            if (progress.value < 1f) {
                dragPx = 0f
                progress.animateTo(1f, tween(if (reduced) NcMotion.DUR_1 else NcMotion.DUR_3, easing = NcMotion.easeOut))
            }
        } else if (visible) {
            progress.animateTo(0f, tween(if (reduced) NcMotion.DUR_1 else NcMotion.DUR_2, easing = NcMotion.easeIn))
            visible = false
            dragPx = 0f
        }
    }
    if (!visible && !open) return
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val panelWidth = minOf(NcTheme.dimens.drawerMaxWidth, maxWidth * NcDimens.DRAWER_WIDTH_FRACTION)
        Scrim(
            alpha = { progress.value * (1f - (-dragPx / widthPx.coerceAtLeast(1)).coerceIn(0f, 1f)) },
            onDismiss = onClose,
        )
        BarSurface(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(panelWidth)
                .fillMaxHeight()
                .onSizeChanged { widthPx = it.width }
                .graphicsLayer {
                    translationX = if (widthPx == 0) -with(density) { panelWidth.toPx() } else -(1f - progress.value) * widthPx + dragPx.coerceAtMost(0f)
                }
                .shadow(NcTheme.elevation.el1, NcShapes.drawer)
                .semantics { if (paneTitle != null) this.paneTitle = paneTitle }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta -> dragPx = (dragPx + delta).coerceAtMost(0f) },
                    onDragStopped = { velocity ->
                        if (shouldCloseByDrag(-dragPx, -velocity, widthPx)) {
                            onClose()
                            animate(dragPx, -widthPx.toFloat(), animationSpec = tween(NcMotion.DUR_2, easing = NcMotion.easeIn)) { v, _ -> dragPx = v }
                        } else {
                            animate(dragPx, 0f, animationSpec = tween(NcMotion.DUR_2, easing = NcMotion.easeOut)) { v, _ -> dragPx = v }
                        }
                    },
                ),
            shape = NcShapes.drawer,
            overlay = true,
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState()),
            ) {
                content()
                Spacer(Modifier.height(NcTheme.dimens.overlayBottomPadding))
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}
