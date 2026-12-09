package de.lulurobb.nckalender.ui.components

import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import de.lulurobb.nckalender.ui.theme.NcMotion
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * A button of an [NcDialog]. [destructive] shows it in `danger` (delete, log out). A button that is not [enabled] is drawn
 * at 38 % and does not react to a tap.
 */
data class NcDialogButton(val text: String, val onClick: () -> Unit, val destructive: Boolean = false, val enabled: Boolean = true)

/**
 * True while the dialog host keeps a dialog composed only to play its exit animation (the controller already dropped
 * it). [NcDialog] reads it, so dialog content written by feature packages gets the exit animation without knowing.
 */
val LocalDialogExiting = compositionLocalOf { false }

/**
 * The Android dialog (DESIGN 4, 9.9): opaque `glass-solid`, radius 28, shadow `el3`, padding 24 (to the visible buttons), 312
 * wide (at most the screen minus 48; [wide] uses the screen minus 24 for the conflict dialog). Heading 22/28,
 * text 14/20 `label-2`, [content] below the text, text buttons at the end with 8 between them; from three
 * buttons on they stand one below the other, right aligned. Title, text and content scroll when the dialog is
 * higher than 86 % of the screen; the buttons stay visible below them. It may have its own window because it is
 * opaque (9.4). Appears in 200 ms with fade and scale 0.9 to 1 and leaves with a 100 ms fade (only fades
 * with reduced motion). [choices] are the options of a multi-choice question: full-width tonal buttons below the
 * text; [buttons] then holds only the way out ("Abbrechen"), a text button right aligned below. [onDismissRequest] is the tap outside and the back gesture; the controller's back dispatch
 * closes dialogs first (AN-18) and calls the cancel effect of the dialog. The title is the pane title and a
 * heading for screen readers.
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
    choices: List<NcDialogButton> = emptyList(),
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = NcTheme.colors
    val exiting = LocalDialogExiting.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val dim = colors.scrim.alpha
        SideEffect { window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) }
        val reduced = NcTheme.reducedMotion
        val enter = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            enter.animateTo(1f, tween(if (reduced) NcMotion.DUR_1 else NcMotion.DUR_2, easing = NcMotion.easeOut))
        }
        LaunchedEffect(exiting) {
            if (exiting) enter.animateTo(0f, tween(NcMotion.DUR_1, easing = NcMotion.easeIn))
        }
        // The dim behind the dialog fades with it.
        LaunchedEffect(window, dim) {
            snapshotFlow { enter.value }.collect { window?.setDimAmount(dim * it) }
        }
        // imePadding: with the keyboard open the dialog keeps its bottom padding above it (the content scrolls meanwhile).
        BoxWithConstraints(Modifier.fillMaxWidth().imePadding(), contentAlignment = Alignment.Center) {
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
                    .semantics { if (title != null) paneTitle = title }
                    // 20 below: the text buttons are 48 high for touch with a visible height of 40, so their visible
                    // edge stands 24 above the dialog edge like the padding on the other sides (DESIGN 4).
                    .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 20.dp),
            ) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    if (title != null) {
                        Text(
                            title,
                            style = NcTheme.type.title,
                            color = colors.label,
                            // Without text and content the buttons follow the title directly (24 above them).
                            modifier = Modifier
                                .padding(bottom = if (text != null || content != null) 16.dp else 0.dp)
                                .semantics { heading() },
                        )
                    }
                    if (text != null) Text(text, style = NcTheme.type.bodySmall, color = colors.label2)
                    if (content != null) content()
                    // Choices (for example the series scope) are tonal full-width buttons, so [buttons] (the way out,
                    // "Abbrechen") is clearly not one more option.
                    if (choices.isNotEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            choices.forEach {
                                NcButton(
                                    it.text,
                                    it.onClick,
                                    style = if (it.destructive) NcButtonStyle.OutlinedDestructive else NcButtonStyle.Tonal,
                                    wide = true,
                                    enabled = it.enabled,
                                )
                            }
                        }
                    }
                }
                if (choices.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        buttons.forEach { NcTextButton(it.text, it.onClick, destructive = it.destructive, enabled = it.enabled) }
                    }
                } else if (buttons.size >= STACK_FROM) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                        horizontalAlignment = Alignment.End,
                    ) {
                        buttons.forEach { NcTextButton(it.text, it.onClick, destructive = it.destructive, enabled = it.enabled) }
                    }
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        buttons.forEach { NcTextButton(it.text, it.onClick, destructive = it.destructive, enabled = it.enabled) }
                    }
                }
            }
        }
    }
}

/** Number of buttons from which a dialog stacks them (DESIGN 4: "Ab drei Buttons untereinander"). */
const val STACK_FROM = 3
