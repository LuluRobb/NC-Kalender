package de.lulurobb.nckalender.ui.theme

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Material of the bars, drawer and sheets (DA-01, 9.4): blurred and translucent, or opaque (fallback). */
enum class BarMaterial { Translucent, Opaque }

internal val LocalNcColors = staticCompositionLocalOf<NcColors> { error("NcTheme is missing") }
internal val LocalNcTypography = staticCompositionLocalOf { NcTypography() }
internal val LocalBarMaterial = staticCompositionLocalOf { BarMaterial.Translucent }
internal val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * The app theme (9.3): the NC tokens through [NcTheme], a derived Material 3 colour scheme so that Material
 * building blocks (cursor, progress) match, and the Material ripple as the press feedback of every `clickable`
 * (the pressed layer has the alpha of the `press` token, no layer for focus: the focus ring shows it).
 *
 * @param dark light or dark, from the setting via [isDarkTheme]
 * @param accentTones the system accent, null = default blue
 * @param barMaterial [BarMaterial.Opaque] switches all bars, the drawer and the sheets to the opaque fallback
 * @param reducedMotion true when the system animation scale is 0: screens and dialogs only fade (DESIGN 4.5); by default
 *   read from the system and kept up to date
 */
@Composable
fun NcTheme(
    dark: Boolean,
    accentTones: SystemAccentTones? = null,
    barMaterial: BarMaterial = BarMaterial.Translucent,
    reducedMotion: Boolean = rememberReducedMotion(),
    content: @Composable () -> Unit,
) {
    val colors = remember(dark, accentTones) { NcColors.of(dark, AccentPalette.derive(dark, accentTones)) }
    val typography = remember { NcTypography() }
    val ripple = remember(colors.press) {
        RippleConfiguration(rippleAlpha = RippleAlpha(draggedAlpha = 0f, focusedAlpha = 0f, hoveredAlpha = 0f, pressedAlpha = colors.press.alpha))
    }
    MaterialTheme(colorScheme = remember(colors) { materialColorScheme(colors) }) {
        CompositionLocalProvider(
            LocalNcColors provides colors,
            LocalNcTypography provides typography,
            LocalBarMaterial provides barMaterial,
            LocalReducedMotion provides reducedMotion,
            LocalRippleConfiguration provides ripple,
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
 * The derived Material 3 scheme of 9.3, with every role set from the tokens (no Material default leaks into
 * Material date and time pickers, menus or fields):
 * - primary = accent fill, container = accent soft, on-container = accent ink; secondary and tertiary use the same
 *   accent roles, so nothing turns purple or green
 * - background and surface = bg, surface variant and all containers = group, bright and dim surfaces = bg
 * - outline, error, inverse roles and scrim from the tokens; the surface tint is transparent (no elevation tint)
 * - the error container is the warning tint with danger text.
 */
internal fun materialColorScheme(colors: NcColors): ColorScheme {
    val base = if (colors.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = colors.accentFill,
        onPrimary = colors.onAccent,
        primaryContainer = colors.accentSoft,
        onPrimaryContainer = colors.accentInk,
        inversePrimary = colors.inverseAccent,
        secondary = colors.accentFill,
        onSecondary = colors.onAccent,
        secondaryContainer = colors.accentSoft,
        onSecondaryContainer = colors.accentInk,
        tertiary = colors.accentFill,
        onTertiary = colors.onAccent,
        tertiaryContainer = colors.accentSoft,
        onTertiaryContainer = colors.accentInk,
        background = colors.bg,
        onBackground = colors.label,
        surface = colors.bg,
        onSurface = colors.label,
        surfaceVariant = colors.group,
        onSurfaceVariant = colors.label2,
        surfaceTint = Color.Transparent,
        inverseSurface = colors.inverse,
        inverseOnSurface = colors.onInverse,
        error = colors.danger,
        onError = if (colors.isDark) colors.bg else colors.onAccent,
        errorContainer = colors.warningSoft,
        onErrorContainer = colors.danger,
        outline = colors.outline,
        outlineVariant = colors.sep,
        scrim = colors.scrim,
        surfaceBright = colors.bg,
        surfaceDim = colors.bg,
        surfaceContainerLowest = colors.bg,
        surfaceContainerLow = colors.group,
        surfaceContainer = colors.group,
        surfaceContainerHigh = colors.group,
        surfaceContainerHighest = colors.group,
    )
}

/**
 * True when the system animation scale is 0 (reduced motion). Reactive: a content observer on
 * `animator_duration_scale` updates the value while the app runs.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    val resolver = context.contentResolver
    var reduced by remember(resolver) { mutableStateOf(readReducedMotion(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = readReducedMotion(resolver)
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        reduced = readReducedMotion(resolver)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduced
}

private fun readReducedMotion(resolver: ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
