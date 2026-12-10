package de.lulurobb.nckalender.ui.setup

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * The two buttons of the permission rows (ER-07, 8.6). [openNotifications] asks the runtime permission or opens the
 * notification settings (never right after a decline, see [settingsNextAfterRequest]), [openExactAlarms] opens the app info (there is no switch for exact alarms in the system, they
 * are allowed by `USE_EXACT_ALARM`).
 */
interface PermissionActions {
    fun openNotifications()
    fun openExactAlarms()
}

/**
 * The actions for the activity of the current composition. [onChanged] runs after the system dialog returned, so the
 * screen reads the permissions again; the settings screens are covered by the `onResume` read of the page.
 */
@Composable
fun rememberPermissionActions(onChanged: () -> Unit): PermissionActions {
    val context = LocalContext.current
    val changed = rememberUpdatedState(onChanged)
    // The system answered "no" without asking again: the next tap opens the settings, this one only reads the state.
    var settingsNext by rememberSaveable { mutableStateOf(false) }
    val settingsNextState = rememberUpdatedState(settingsNext)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val activity = context.findActivity()
        val rationale = activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) ?: true
        settingsNext = settingsNextAfterRequest(granted, rationale)
        changed.value()
    }
    return remember(context, launcher) {
        object : PermissionActions {
            override fun openNotifications() {
                val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                when (notificationStep(Build.VERSION.SDK_INT, granted, settingsNextState.value)) {
                    NotificationStep.REQUEST_PERMISSION -> launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    NotificationStep.OPEN_SETTINGS -> context.openNotificationSettings()
                }
            }

            override fun openExactAlarms() {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                context.startQuietly(intent)
            }
        }
    }
}

private fun Context.openNotificationSettings() {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    startQuietly(intent)
}

/** Starts a settings screen; a device without it simply does nothing (the page reads the permissions again). */
internal fun Context.startQuietly(intent: Intent) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // No such settings screen on this device.
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
