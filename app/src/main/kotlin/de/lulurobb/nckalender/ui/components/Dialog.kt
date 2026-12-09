package de.lulurobb.nckalender.ui.components

import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import de.lulurobb.nckalender.ui.theme.NcMotion
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/** A button of an [NcDialog]. [destructive] shows it in `danger` (delete, log out). */
data class NcDialogButton(val text: String, val onClick: () -> Unit, val destructive: Boolean = false)

/**
 * The Android dialog (DESIGN 4, 9.9): opaque `glass-solid`, radius 28, shadow `el3`, padding 24 (16 below), 312
 * wide (at most the screen minus 48; [wide] uses the screen minus 24 for the conflict dialog). Heading 22/28,
 * text 14/20 `label-2`, [content] below the text, text buttons at the end with 8 between them; from three
 * buttons on they stand one below the other, right aligned. It may have its own window because it is opaque
 * (9.4). Appears in 200 ms with fade and scale 0.9 to 1 (only a 100 ms fade with reduced motion).
 * [onDismissRequest] is the tap outside and the back gesture; the controller's back dispatch closes dialogs
 * first (AN-18) and calls the cancel effect of the dialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NcDialog(
    title: String?,
    onDismissRequest: () -> Unit,
    buttons: List<NcDialogButton>,
    modifier: Modifier = Modifier,
    text: String? = null,
    wide: Boolean = false,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = NcTheme.colors
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val dim = colors.scrim.alpha
        SideEffect {
            window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setDimAmount(dim)
        }
        val reduced = NcTheme.reducedMotion
        val enter = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            enter.animateTo(1f, tween(if (reduced) NcMotion.DUR_1 else NcMotion.DUR_2, easing = NcMotion.easeOut))
        }
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val margin = if (wide) NcTheme.dimens.dialogWideMargin else NcTheme.dimens.dialogMargin
            val maxHeight: Dp = this.maxHeight * 0.86f
            Column(
                modifier = modifier
                    .padding(horizontal = margin)
                    .then(if (wide) Modifier else Modifier.widthIn(max = NcTheme.dimens.dialogWidth))
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .graphicsLayer {
                        alpha = enter.value
                        val scale = if (reduced) 1f else lerp(NcMotion.DIALOG_START_SCALE, 1f, enter.value)
                        scaleX = scale
                        scaleY = scale
                    }
                    .shadow(NcTheme.elevation.el3, NcShapes.dialog)
                    .background(colors.glassSolid, NcShapes.dialog)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp),
            ) {
                if (title != null) {
                    Text(
                        title,
                        style = NcTheme.type.title,
                        color = colors.label,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )
                }
                if (text != null) Text(text, style = NcTheme.type.bodySmall, color = colors.label2)
                if (content != null) content()
                val stacked = buttons.size >= STACK_FROM
                if (stacked) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                        horizontalAlignment = Alignment.End,
                    ) {
                        buttons.forEach { NcTextButton(it.text, it.onClick, destructive = it.destructive) }
                    }
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        buttons.forEach { NcTextButton(it.text, it.onClick, destructive = it.destructive) }
                    }
                }
            }
        }
    }
}

/** Number of buttons from which a dialog stacks them (DESIGN 4: "Ab drei Buttons untereinander"). */
const val STACK_FROM = 3
