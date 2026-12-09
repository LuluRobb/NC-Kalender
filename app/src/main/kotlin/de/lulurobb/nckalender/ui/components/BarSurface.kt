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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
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
 * The surface of a docked bar, the drawer and sheets (DA-01, DESIGN 3.4): the content behind it blurred by 20 dp
 * and tinted with `bar` (90 % light, 88 % dark), or the opaque `bar-solid` when [NcTheme.barMaterial] is
 * [BarMaterial.Opaque] or no Haze state is provided. This is the only place that knows Haze (9.4), so the
 * fallback is a switch and a later library change touches one file.
 */
@Composable
fun BarSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = NcTheme.colors
    val hazeState = LocalHazeState.current
    val surface = if (NcTheme.barMaterial == BarMaterial.Translucent && hazeState != null) {
        val style = rememberBarBlurStyle(colors)
        val input = remember(hazeState) { HazeInput.Backdrop(hazeState) }
        Modifier.clip(shape).hazeBlur(input = input, style = style)
    } else {
        Modifier.clip(shape).background(colors.barSolid)
    }
    Box(modifier.then(surface), content = content)
}

/** The blur style of DESIGN 3.4: blur 20, saturation 160 %, tint `bar`, no noise, opaque tint as fallback. */
@Composable
private fun rememberBarBlurStyle(colors: NcColors): HazeBlurStyle = remember(colors.bar, colors.barSolid) {
    val saturation = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(NcDimens.BAR_SATURATION) })
    HazeBlurStyle {
        backgroundColor(colors.barSolid)
        blurRadius(NcDimens.barBlur)
        noiseFactor(0f)
        colorEffects(listOf(HazeColorEffect.colorFilter(saturation), HazeColorEffect.tint(colors.bar)))
        fallbackColorEffect(HazeColorEffect.tint(colors.barSolid))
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
