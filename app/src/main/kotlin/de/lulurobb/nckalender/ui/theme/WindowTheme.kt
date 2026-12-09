package de.lulurobb.nckalender.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Applies the current theme to the window (DA-02, 9.5): the window background (so nothing flashes in the wrong colour
 * behind the content, for example while the keyboard opens) and the system bar symbol colours. Call it where the theme is
 * chosen, with the same [dark] as `NcTheme`; it runs again whenever [dark] changes, so a change of the theme setting
 * or of the system mode takes effect at once, not only after the activity restarts. The activity sets both once
 * before `setContent` for the very first frame.
 */
@Composable
fun ApplyWindowTheme(dark: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = view.context.findActivity()?.window ?: return@SideEffect
        window.setBackgroundDrawable(ColorDrawable(if (dark) AccentPalette.BG_DARK else AccentPalette.BG_LIGHT))
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}
