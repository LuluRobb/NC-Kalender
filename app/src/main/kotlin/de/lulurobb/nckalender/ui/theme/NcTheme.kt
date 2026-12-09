package de.lulurobb.nckalender.ui.theme

import android.provider.Settings
import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/** Material of the bars, drawer and sheets (DA-01, 9.4): blurred and translucent, or opaque (fallback). */
enum class BarMaterial { Translucent, Opaque }

internal val LocalNcColors = staticCompositionLocalOf<NcColors> { error("NcTheme is missing") }
internal val LocalNcTypography = staticCompositionLocalOf { NcTypography() }
internal val LocalBarMaterial = staticCompositionLocalOf { BarMaterial.Translucent }
internal val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * The app theme (9.3): the NC tokens through [NcTheme], a derived Material 3 colour scheme so that Material
 * building blocks (cursor, progress) match, and the press state layer as the indication of every `clickable`.
 *
 * @param dark light or dark, from the setting via [isDarkTheme]
 * @param accentTones the system accent, null = default blue
 * @param barMaterial [BarMaterial.Opaque] switches all bars, the drawer and the sheets to the opaque fallback
 * @param reducedMotion true when the system animation scale is 0: screens and dialogs only fade (DESIGN 8)
 */
@Composable
fun NcTheme(
    dark: Boolean,
    accentTones: SystemAccentTones? = null,
    barMaterial: BarMaterial = BarMaterial.Translucent,
    reducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = remember(dark, accentTones) { NcColors.of(dark, AccentPalette.derive(dark, accentTones)) }
    val typography = remember { NcTypography() }
    val indication = remember(colors.press) { PressIndication(colors.press) }
    MaterialTheme(colorScheme = remember(colors) { materialColorScheme(colors) }) {
        CompositionLocalProvider(
            LocalNcColors provides colors,
            LocalNcTypography provides typography,
            LocalBarMaterial provides barMaterial,
            LocalReducedMotion provides reducedMotion,
            LocalIndication provides indication,
            LocalContentColor provides colors.label,
        ) {
            ProvideTextStyle(typography.body, content)
        }
    }
}

/** Access to the tokens inside [NcTheme], like `MaterialTheme.colorScheme`. */
object NcTheme {
    val colors: NcColors
        @Composable @ReadOnlyComposable get() = LocalNcColors.current

    val type: NcTypography
        @Composable @ReadOnlyComposable get() = LocalNcTypography.current

    val barMaterial: BarMaterial
        @Composable @ReadOnlyComposable get() = LocalBarMaterial.current

    val reducedMotion: Boolean
        @Composable @ReadOnlyComposable get() = LocalReducedMotion.current

    val dimens: NcDimens get() = NcDimens
    val shapes: NcShapes get() = NcShapes
    val elevation: NcElevation get() = NcElevation
    val motion: NcMotion get() = NcMotion
}

/**
 * The derived Material 3 scheme of 9.3: primary = accent fill, container = accent soft, background and surface
 * = bg, containers = group, outline and error from the tokens, inverse roles from the snackbar tokens.
 */
internal fun materialColorScheme(colors: NcColors): ColorScheme {
    val base = if (colors.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = colors.accentFill,
        onPrimary = colors.onAccent,
        primaryContainer = colors.accentSoft,
        onPrimaryContainer = colors.accent,
        background = colors.bg,
        onBackground = colors.label,
        surface = colors.bg,
        onSurface = colors.label,
        surfaceVariant = colors.group,
        onSurfaceVariant = colors.label2,
        surfaceContainerLowest = colors.bg,
        surfaceContainerLow = colors.group,
        surfaceContainer = colors.group,
        surfaceContainerHigh = colors.group,
        surfaceContainerHighest = colors.group,
        outline = colors.outline,
        outlineVariant = colors.sep,
        error = colors.danger,
        inverseSurface = colors.inverse,
        inverseOnSurface = colors.onInverse,
        inversePrimary = colors.inverseAccent,
        scrim = colors.scrim,
    )
}

/** True when the system animation scale is 0 (reduced motion). Read once per composition of the caller. */
@Composable
fun rememberReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}
