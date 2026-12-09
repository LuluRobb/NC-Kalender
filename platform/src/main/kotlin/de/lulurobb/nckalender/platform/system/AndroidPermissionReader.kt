package de.lulurobb.nckalender.platform.system

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import de.lulurobb.nckalender.core.reminder.PermissionReader
import de.lulurobb.nckalender.model.system.PermissionState

/**
 * [PermissionReader] over the system (ER-07, 8.6): notifications count as allowed when `POST_NOTIFICATIONS` is granted,
 * the app's notifications are not switched off and, if [reminderChannelId] is given and the channel exists, that channel
 * is not blocked. Exact alarms are allowed when `AlarmManager.canScheduleExactAlarms()` says so (with `USE_EXACT_ALARM`
 * this is always true on Android 13 and later; the call keeps the reader right if the permission is ever swapped).
 *
 * Read again on every resume, the user can change both in the system settings.
 *
 * @param reminderChannelId id of the reminder notification channel (created with the notifier, 8.4); null before that.
 */
class AndroidPermissionReader(
    private val context: Context,
    private val reminderChannelId: String? = null,
) : PermissionReader {

    override fun read(): PermissionState = PermissionState(
        notificationsAllowed = notificationsAllowed(),
        exactAlarmsAllowed = exactAlarmsAllowed(),
    )

    private fun notificationsAllowed(): Boolean {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        val channel = reminderChannelId?.let { manager.getNotificationChannel(it) }
        return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun exactAlarmsAllowed(): Boolean =
        context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
}
