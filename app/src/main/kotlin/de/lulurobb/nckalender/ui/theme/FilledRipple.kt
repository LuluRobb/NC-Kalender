package de.lulurobb.nckalender.ui.theme

import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.RippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/** Pressed alpha of the ripple on filled surfaces (accent fill, inverse surface); the normal surfaces use the `press` token. */
private const val FILLED_PRESSED_ALPHA = 0.24f

private val FilledRippleConfiguration = RippleConfiguration(
    rippleAlpha = RippleAlpha(draggedAlpha = 0f, focusedAlpha = 0f, hoveredAlpha = 0f, pressedAlpha = FILLED_PRESSED_ALPHA),
)

/**
 * Gives the controls inside a stronger ripple (24 %) when [strong] is true. A ripple in the content colour at the 10 %
 * of normal surfaces is hardly visible on a filled button; pass the content colour to `ripple(color = ...)` there too.
 */
@Composable
internal fun FilledRipple(strong: Boolean = true, content: @Composable () -> Unit) {
    if (strong) {
        CompositionLocalProvider(LocalRippleConfiguration provides FilledRippleConfiguration, content = content)
    } else {
        content()
    }
}
