package de.lulurobb.nckalender.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.DialogActions
import de.lulurobb.nckalender.state.snackbarBottomOffset
import de.lulurobb.nckalender.state.snackbarPlacement
import de.lulurobb.nckalender.ui.common.MessageHost
import de.lulurobb.nckalender.ui.components.AvatarImageCache
import de.lulurobb.nckalender.ui.components.LocalDialogExiting
import de.lulurobb.nckalender.ui.components.LocalHazeState
import de.lulurobb.nckalender.ui.components.LocalNavigationBarExtra
import de.lulurobb.nckalender.ui.components.NcDrawerHost
import de.lulurobb.nckalender.ui.components.NcSheetHost
import de.lulurobb.nckalender.ui.components.hiddenWhileModal
import de.lulurobb.nckalender.ui.conflict.NoticeAnnouncer
import de.lulurobb.nckalender.ui.theme.NcMotion
import de.lulurobb.nckalender.ui.theme.NcTheme
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay

/**
 * The root of the UI (9.1, 9.2): the screen of the current route with the screen change animation, the single
 * back handler, and the overlays above it in this order: drawer, sheet, dialog, snackbar.
 *
 * - [screen] draws one route. The screens mark their scrolling content with `Modifier.barSource()`, so the bars,
 *   the drawer and the sheets blur it (the Haze state is provided here, 9.4).
 * - Screen change: a deeper screen enters 24 dp from the right and fades in (200 ms, `ease-out`), going back the
 *   screen leaves to the right and fades out; with reduced motion (animation scale 0) only a 100 ms fade (DESIGN 4.5).
 *   A change of the tab or of the settings page inside the main view is no screen change.
 * - Back: one handler, active only while `AppUiState.backEnabled` (AN-18). With no own rule left Android takes
 *   over and sends the app to the background (also keeps predictive back).
 * - [drawerContent] is the content of the drawer (the calendar list, KA-07).
 */
@Composable
fun AppRoot(
    controller: AppController,
    modifier: Modifier = Modifier,
    drawerContent: @Composable ColumnScope.() -> Unit = {},
    screen: @Composable (AppRoute) -> Unit,
) {
    val ui by controller.state.collectAsState()
    val slot by controller.messages.slot.collectAsState()
    val hazeState = rememberHazeState()
    val barExtra = remember { mutableStateOf(0.dp) }
    val colors = NcTheme.colors
    val reduced = NcTheme.reducedMotion
    val shiftPx = with(LocalDensity.current) { NcMotion.SCREEN_SHIFT_DP.dp.roundToPx() }

    BackHandler(enabled = ui.backEnabled) { controller.onBack() }
    // One-time notes of the sync appear once as a snackbar (SY-07, 7.10).
    LaunchedEffect(controller) { NoticeAnnouncer(controller.platform, controller.messages).run() }
    // Decoded profile pictures of removed accounts or deleted files leave the cache (KO-12).
    LaunchedEffect(controller) { controller.platform.accountAvatars.collect { AvatarImageCache.retain(it.values) } }

    CompositionLocalProvider(LocalHazeState provides hazeState, LocalNavigationBarExtra provides barExtra) {
        Box(modifier.fillMaxSize().background(colors.bg)) {
            AnimatedContent(
                targetState = ui.route,
                modifier = Modifier.fillMaxSize().zIndex(RootLayer.Screen.z),
                transitionSpec = { screenTransition(initialState, targetState, reduced, shiftPx) },
                contentKey = { screenKey(it) },
                label = "screen",
            ) { route ->
                Box(Modifier.fillMaxSize().background(colors.bg).hiddenWhileModal(ui.drawerOpen || ui.sheet != null)) { screen(route) }
            }
            NcDrawerHost(
                modifier = Modifier.zIndex(RootLayer.Drawer.z),
                open = ui.drawerOpen,
                onClose = controller::closeDrawer,
                paneTitle = stringResource(R.string.drawer_pane_title),
                content = drawerContent,
            )
            NcSheetHost(
                sheet = ui.sheet?.content,
                onDismiss = controller::closeSheet,
                modifier = Modifier.zIndex(RootLayer.Sheet.z),
                paneTitle = ui.sheet?.title,
            )
            // The dialog stays composed for its short exit animation after the controller dropped it.
            val dialog = ui.dialog
            var leaving by remember { mutableStateOf<AppDialog?>(null) }
            LaunchedEffect(dialog) {
                if (dialog != null) {
                    leaving = dialog
                } else if (leaving != null) {
                    delay(NcMotion.DUR_1.toLong() + EXIT_MARGIN_MILLIS)
                    leaving = null
                }
            }
            (dialog ?: leaving)?.let { shown ->
                key(shown) {
                    CompositionLocalProvider(LocalDialogExiting provides (dialog == null)) {
                        shown.content(DialogActions(cancel = controller::cancelDialog, close = controller::closeDialog))
                    }
                }
            }
            val placement = snackbarPlacement(ui.route, ui.drawerOpen, ui.sheet != null)
            MessageHost(
                slot = slot,
                onDismiss = controller.messages::dismiss,
                onAction = controller::onMessageAction,
                modifier = Modifier
                    .zIndex(RootLayer.Snackbar.z)
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .padding(start = 16.dp, end = 16.dp, bottom = snackbarBottomOffset(placement, barExtra.value)),
            )
        }
    }
}

/**
 * The layers of the root from bottom to top (9.2). The screen layer holds everything the screens draw, also their
 * docked navigation bar; drawer and sheet lie above it with their own scrim, so a sheet covers the navigation bar
 * (DESIGN 5, 6.6); the snackbar is above both (it stays readable above an open sheet). The dialog is a window of its
 * own and always on top. The order is set with `zIndex` and not left to the order of the children, so a reordering
 * of the code cannot bring a bar over a sheet.
 */
internal enum class RootLayer(val z: Float) { Screen(0f), Drawer(1f), Sheet(2f), Snackbar(3f) }

/** Time the dialog host adds to the exit animation before it drops the dialog. */
private const val EXIT_MARGIN_MILLIS = 40L

/** Screens with the same key do not animate: all tabs and settings pages of the main view are one screen. */
internal fun screenKey(route: AppRoute): Any = when (route) {
    is AppRoute.Main -> "main"
    else -> route
}

private fun screenTransition(initial: AppRoute, target: AppRoute, reduced: Boolean, shiftPx: Int): ContentTransform {
    val push = target.depth > initial.depth
    val pop = target.depth < initial.depth
    if (reduced || (!push && !pop)) {
        return (fadeIn(tween(NcMotion.DUR_1)) togetherWith fadeOut(tween(NcMotion.DUR_1)))
    }
    return if (push) {
        val enter = slideInHorizontally(tween(NcMotion.DUR_2, easing = NcMotion.easeOut)) { shiftPx } +
            fadeIn(tween(NcMotion.DUR_2, easing = NcMotion.easeOut))
        (enter togetherWith ExitTransition.None).apply { targetContentZIndex = 1f }
    } else {
        val exit = slideOutHorizontally(tween(NcMotion.DUR_2, easing = NcMotion.easeIn)) { shiftPx } +
            fadeOut(tween(NcMotion.DUR_2, easing = NcMotion.easeIn))
        (fadeIn(tween(NcMotion.DUR_1)) togetherWith exit).apply { targetContentZIndex = -1f }
    }
}
