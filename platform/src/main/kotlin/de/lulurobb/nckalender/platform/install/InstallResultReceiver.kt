package de.lulurobb.nckalender.platform.install

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import de.lulurobb.nckalender.platform.R

/**
 * Receives the status of an install session (10.3). The `PendingIntent` that carries it must be mutable (the system adds
 * the status extras), so the receiver is not exported and the intent is explicit.
 *
 * A status that needs the user (the system confirmation, UP-02) is offered by [ConfirmationRoute]: with the app in the
 * foreground the confirmation screen is started at once; otherwise (the user left the app during the download) the
 * system blocks activity starts from a receiver, so a high-importance notification "Update bereit" in its own channel
 * "Updates" opens it on tap. If starting fails, or the system sent no confirmation intent, the waiting call gets a
 * failure instead of waiting. Every other status is passed on to [PackageInstallerApkInstaller]. The status text of the
 * system is never used (SE-02). If the process was restarted meanwhile (the app replaced itself) nobody waits and the
 * status is ignored.
 */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RESULT) return
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (InstallStatus.step(status, confirmationShown = true) !is InstallStep.NeedsUserAction) {
            InstallResults.send(sessionId, InstallEvent.Status(status))
            return
        }
        val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        if (confirm == null) {
            InstallResults.send(sessionId, InstallEvent.Status(PackageInstaller.STATUS_FAILURE))
            return
        }
        if (offerConfirmation(context, sessionId, confirm)) {
            InstallResults.send(sessionId, InstallEvent.ConfirmationShown)
            InstallResults.send(sessionId, InstallEvent.Status(status))
        } else {
            InstallResults.send(sessionId, InstallEvent.Status(PackageInstaller.STATUS_FAILURE))
        }
    }

    /** Starts the confirmation or posts the notification; false when neither worked. */
    private fun offerConfirmation(context: Context, sessionId: Int, confirm: Intent): Boolean {
        if (ConfirmationRoute.choose(appInForeground()) == ConfirmationRoute.START_ACTIVITY) {
            try {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(confirm)
                return true
            } catch (_: RuntimeException) {
                // Blocked or not startable: the notification is the second way.
            }
        }
        return UpdateReadyNotification.post(context, sessionId, confirm)
    }

    private fun appInForeground(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)
        return state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }

    internal companion object {
        /** Action of the result intent. */
        const val ACTION_RESULT = "de.lulurobb.nckalender.platform.INSTALL_RESULT"
    }
}

/**
 * The notification "Update bereit - zum Installieren tippen" (B1). It has its own channel "Updates" (high importance),
 * separate from the reminders: the user may switch reminders off without wanting to miss a ready update, and the two
 * have nothing in common. A tap opens the confirmation of the system through the `PendingIntent` of the session.
 */
internal object UpdateReadyNotification {
    const val CHANNEL_ID = "updates"
    private const val NOTIFICATION_ID = 0x4E55

    /** Posts the notification; false if the system refused it. */
    fun post(context: Context, sessionId: Int, confirm: Intent): Boolean = try {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.platform_channel_updates_name), NotificationManager.IMPORTANCE_HIGH)
        channel.description = context.getString(R.string.platform_channel_updates_description)
        manager.createNotificationChannel(channel)
        val open = PendingIntent.getActivity(
            context,
            sessionId,
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.platform_ic_notification)
            .setContentTitle(context.getString(R.string.platform_update_ready_title))
            .setContentText(context.getString(R.string.platform_update_ready_text))
            .setCategory(Notification.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
        true
    } catch (_: RuntimeException) {
        false
    }

    /** Removes the notification (the install ended or timed out). */
    fun cancel(context: Context) {
        try {
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        } catch (_: RuntimeException) {
            // Nothing to remove.
        }
    }
}
