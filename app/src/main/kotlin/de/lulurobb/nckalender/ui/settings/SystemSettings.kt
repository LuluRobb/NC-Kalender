package de.lulurobb.nckalender.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * The places of the Android system settings the settings pages lead to (ER-07, UP-03, 8.6, 10.3). An interface, so the
 * gallery and tests do not start activities.
 */
interface SystemSettings {
    /** The notification settings of this app (`ACTION_APP_NOTIFICATION_SETTINGS`). */
    fun openNotificationSettings()

    /** The per-app language screen of Android 13 and later (`ACTION_APP_LOCALE_SETTINGS`); the app info page on older versions (DA-04). */
    fun openLanguageSettings()

    /** The app info page (`ACTION_APPLICATION_DETAILS_SETTINGS`), the place for a missing exact alarm permission (8.6). */
    fun openAppDetails()

    /** "Unbekannte Apps installieren" for this app (`ACTION_MANAGE_UNKNOWN_APP_SOURCES`, UP-03). False when the device has no such screen. */
    fun openInstallSources(): Boolean

    /** Does nothing; for the gallery and previews. */
    object None : SystemSettings {
        override fun openNotificationSettings() = Unit
        override fun openLanguageSettings() = Unit
        override fun openAppDetails() = Unit
        override fun openInstallSources() = false
    }
}

/** [SystemSettings] that starts the system screens from [context]; a device without such a screen does nothing. */
class ContextSystemSettings(private val context: Context) : SystemSettings {

    override fun openNotificationSettings() {
        start(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }

    override fun openLanguageSettings() {
        val appLanguage = Intent(Settings.ACTION_APP_LOCALE_SETTINGS, packageUri())
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !start(appLanguage)) {
            start(Intent(Settings.ACTION_LOCALE_SETTINGS))
        }
    }

    override fun openAppDetails() {
        start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri()))
    }

    override fun openInstallSources(): Boolean =
        start(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri()))

    private fun packageUri(): Uri = Uri.fromParts("package", context.packageName, null)

    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        // No such system screen on this device: nothing to open.
        false
    }
}

/** The [SystemSettings] of the current activity. */
@Composable
fun rememberSystemSettings(): SystemSettings {
    val context = LocalContext.current
    return remember(context) { ContextSystemSettings(context) }
}

/** Runs [action] every time the screen comes to the foreground (`ON_RESUME`), also once when it enters the composition. */
@Composable
internal fun OnResume(action: () -> Unit) {
    val current by rememberUpdatedState(action)
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) current() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}
