package de.lulurobb.nckalender.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import de.lulurobb.nckalender.ui.theme.BarMaterial
import de.lulurobb.nckalender.ui.theme.NcColors
import de.lulurobb.nckalender.ui.theme.NcDimens
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The Haze state of the window (9.4): the content of the main view and the sub screens is the blur source, the
 * bars, drawer and sheets blur it. Null (no provider, for example in a unit test or a component preview) makes
 * [BarSurface] draw the opaque fallback.
 */
val LocalHazeState = staticCompositionLocalOf<HazeState?> { null }

/** Marks this content as the source the bars blur (the scrolling main content, 9.4). */
@Composable
fun Modifier.barSource(): Modifier {
    val state = LocalHazeState.current
    return if (state != null) hazeSource(state) else this
}

/**
 * The surface of a docked bar (DA-01, DESIGN 3.4): the content behind it blurred by 20 dp and tinted with `bar`
 * (90 % light, 88 % dark), or the opaque `bar-solid` when [NcTheme.barMaterial] is [BarMaterial.Opaque] or no Haze
 * state is provided. This is the only place that knows Haze (9.4), so the fallback is a switch and a later library
 * change touches one file.
 *
 * Deviations from DESIGN 3.4 (decisions of the reviews of 09.12.2026, owner rule against decorative effects): the
 * blur has no saturation boost (the design says 160 %), because it turned the events behind a surface into pastel
 * clouds. With [overlay] (drawer and sheets) the surface is opaque `glass-solid` without blur, like dialogs: even
 * a denser tint still let the event colours bleed through these large surfaces. With [dense] (the navigation bar,
 * where tall coloured blocks sit right behind it) the tint is the denser `overlay-bar` (94 % light, 92 % dark). The
 * blur is clamped to the bounds of the surface, so content just outside a bar does not smear into its edge.
 *
 * [blur] false draws the opaque `bar-solid` although the material is translucent: a view screen whose content has not been
 * scrolled has nothing under its bar, and the blur would only smear the large title just below the bar into its lower edge
 * (a faint ghost strip, design review of 09.12.2026).
 *
 * The opaque `bar-solid` is also painted below the blur: Haze draws nothing where it has no source to blur (a
 * screen that marks no [barSource]), and a bar must never be transparent then.
 */
@Composable
fun BarSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    overlay: Boolean = false,
    dense: Boolean = false,
    blur: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = NcTheme.colors
    val hazeState = LocalHazeState.current
    val surface = if (overlay) {
        Modifier.clip(shape).background(colors.glassSolid)
    } else if (blur && NcTheme.barMaterial == BarMaterial.Translucent && hazeState != null) {
        val style = rememberBarBlurStyle(colors, dense)
        val input = remember(hazeState) { HazeInput.Backdrop(hazeState) }
        Modifier.clip(shape).background(colors.barSolid).hazeBlur(input = input, style = style)
    } else {
        Modifier.clip(shape).background(colors.barSolid)
    }
    Box(modifier.then(surface), content = content)
}

/**
 * The blur style of DESIGN 3.4: blur 20, no saturation boost (see [BarSurface]), tint `bar` or `overlay-bar`, no
 * noise, edges clamped to the bar bounds.
 */
@Composable
private fun rememberBarBlurStyle(colors: NcColors, dense: Boolean): HazeBlurStyle {
    val tint = if (dense) colors.overlayBar else colors.bar
    return remember(tint, colors.barSolid) {
        HazeBlurStyle {
            backgroundColor(colors.barSolid)
            blurRadius(NcDimens.barBlur)
            noiseFactor(0f)
            blurredEdgeTreatment(BlurredEdgeTreatment.Rectangle)
            colorEffects(listOf(HazeColorEffect.tint(tint)))
            fallbackColorEffect(HazeColorEffect.tint(colors.barSolid))
        }
    }
}

/**
 * The bar material to use: [BarMaterial.Opaque] in battery saver mode (assumption 14.1 Nr. 15) or when
 * [reduceTransparency] is set (the gallery switch "Transparenz reduzieren"), else [BarMaterial.Translucent].
 */
@Composable
fun rememberBarMaterial(reduceTransparency: Boolean = false): BarMaterial {
    val context = LocalContext.current
    val powerManager = remember(context) { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    var powerSave by remember(powerManager) { mutableStateOf(powerManager.isPowerSaveMode) }
    DisposableEffect(context, powerManager) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                powerSave = powerManager.isPowerSaveMode
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        powerSave = powerManager.isPowerSaveMode
        onDispose { context.unregisterReceiver(receiver) }
    }
    return if (reduceTransparency || powerSave) BarMaterial.Opaque else BarMaterial.Translucent
}
