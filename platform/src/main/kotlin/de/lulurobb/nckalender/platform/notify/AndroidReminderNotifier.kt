package de.lulurobb.nckalender.platform.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import de.lulurobb.nckalender.core.reminder.DueReminder
import de.lulurobb.nckalender.core.reminder.ReminderNotifier
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.core.time.today
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.platform.R
import java.util.Locale

/**
 * [ReminderNotifier] (ER-03, ER-04, 8.4): one notification per reminder in the channel `reminders`
 * ("Erinnerungen", high importance, event category, default sound), with a stable id from the fire key
 * ([NotificationIds]), the title of the event, the time line and the place, `setWhen` the start, and a tap that opens the
 * detail of that occurrence ([NotificationContract]). There are no actions (no snooze, no navigation) and a swipe just
 * dismisses it. The notification is private on the lock screen with the public version "Termin-Erinnerung", so the
 * system setting for sensitive content decides (14.1 Nr. 17).
 *
 * Showing needs `POST_NOTIFICATIONS`; without it the system drops the notification.
 */
class AndroidReminderNotifier(
    private val context: Context,
    private val time: TimeSource,
) : ReminderNotifier {
    private val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    init {
        ensureChannel()
    }

    /** Creates the channel; creating it again changes nothing the user set. */
    fun ensureChannel() {
        val channel = NotificationChannel(
            NotificationContract.CHANNEL_REMINDERS,
            context.getString(R.string.platform_channel_reminders_name),
            NotificationManager.IMPORTANCE_HIGH,
        )
        channel.description = context.getString(R.string.platform_channel_reminders_description)
        manager.createNotificationChannel(channel)
    }

    override fun show(reminder: DueReminder) {
        val id = NotificationIds.of(reminder.uid, reminder.ref.recurrenceKey, reminder.alarmKey)
        manager.notify(id, build(reminder, id))
    }

    override fun cancelAll() {
        for (active in manager.activeNotifications) {
            if (active.notification.channelId == NotificationContract.CHANNEL_REMINDERS) manager.cancel(active.tag, active.id)
        }
    }

    private fun build(reminder: DueReminder, id: Int): Notification {
        val timeLine = formatter().timeLine(reminder.time, time.today(), time.zone())
        val title = reminder.title.ifBlank { context.getString(R.string.platform_reminder_untitled) }
        val location = reminder.location?.takeIf { it.isNotBlank() }
        val publicVersion = Notification.Builder(context, NotificationContract.CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.platform_ic_notification)
            .setContentTitle(context.getString(R.string.platform_reminder_public_title))
            .build()
        val builder = Notification.Builder(context, NotificationContract.CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.platform_ic_notification)
            .setCategory(Notification.CATEGORY_EVENT)
            .setContentTitle(title)
            .setContentText(timeLine)
            .setShowWhen(true)
            .setWhen(startMillis(reminder))
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(contentIntent(reminder, id))
        if (location != null) builder.setStyle(Notification.BigTextStyle().bigText("$timeLine\n$location"))
        return builder.build()
    }

    private fun startMillis(reminder: DueReminder): Long = when (val t = reminder.time) {
        is EventTime.Timed -> t.start.toEpochMilli()
        is EventTime.AllDay -> t.start.atStartOfDay(time.zone()).toInstant().toEpochMilli()
    }

    /** Opens the launcher activity of the app with the contract of [NotificationContract]; the request code is the notification id. */
    private fun contentIntent(reminder: DueReminder, id: Int): PendingIntent {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent().setPackage(context.packageName)
        intent.setAction(NotificationContract.ACTION_OPEN_OCCURRENCE)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        for ((key, value) in OpenOccurrenceRequest.of(reminder).toExtras()) {
            when (value) {
                is Long -> intent.putExtra(key, value)
                is String -> intent.putExtra(key, value)
            }
        }
        return PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun formatter(): ReminderTextFormatter =
        ReminderTextFormatter(
            today = context.getString(R.string.platform_reminder_today),
            tomorrow = context.getString(R.string.platform_reminder_tomorrow),
            datePattern = context.getString(R.string.platform_reminder_date_pattern),
            timePattern = context.getString(R.string.platform_reminder_time_pattern),
            allDaySingle = context.getString(R.string.platform_reminder_all_day_single),
            allDayRange = context.getString(R.string.platform_reminder_all_day_range),
            locale = Locale.getDefault(),
        )
}
