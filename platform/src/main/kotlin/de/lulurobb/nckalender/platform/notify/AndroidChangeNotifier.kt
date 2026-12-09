package de.lulurobb.nckalender.platform.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import de.lulurobb.nckalender.core.sync.ChangeKind
import de.lulurobb.nckalender.core.sync.ChangeNotice
import de.lulurobb.nckalender.core.sync.ChangeNotifier
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.core.time.today
import de.lulurobb.nckalender.platform.R
import java.util.Locale

/**
 * [ChangeNotifier] (ER-08, DESIGN 5.14, 6.12): one notification per changed event in the channel `changes`
 * ("Änderungen in geteilten Kalendern", default importance), grouped per calendar, with a summary notification when a calendar has
 * more than [ChangeGroup.SUMMARY_FROM] of them. The notification of the same event in the same calendar is replaced by a newer
 * one (stable tag and id). A tap opens the detail of the event, for a deleted event the day view ([tapTargetOf]). Title and time of
 * the event only (SE-*); on the lock screen the system setting for sensitive content decides: the public version has no event.
 *
 * Showing needs `POST_NOTIFICATIONS`; without it the system drops the notification.
 */
class AndroidChangeNotifier(
    private val context: Context,
    private val time: TimeSource,
) : ChangeNotifier {
    private val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    init {
        ensureChannel()
    }

    /** Creates the channel; creating it again changes nothing the user set. */
    fun ensureChannel() {
        val channel = NotificationChannel(
            NotificationContract.CHANNEL_CHANGES,
            context.getString(R.string.platform_channel_changes_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        channel.description = context.getString(R.string.platform_channel_changes_description)
        manager.createNotificationChannel(channel)
    }

    override fun show(notices: List<ChangeNotice>) {
        val formatter = ChangeNotificationTexts.formatterFor(context)
        for (group in groupByCalendar(notices)) {
            val groupKey = "$GROUP_PREFIX${group.calendarId}"
            for (notice in group.notices) {
                val tag = "$TAG_PREFIX${group.calendarId}\u0000${notice.uid}\u0000${notice.recurrenceKey}"
                val id = tag.hashCode()
                manager.notify(tag, id, build(notice, formatter, groupKey, tag, id))
            }
            if (group.needsSummary) manager.notify(groupKey, SUMMARY_ID, summary(group, groupKey))
        }
    }

    private fun build(notice: ChangeNotice, formatter: ChangeTextFormatter, groupKey: String, tag: String, id: Int): Notification {
        val publicVersion = Notification.Builder(context, NotificationContract.CHANNEL_CHANGES)
            .setSmallIcon(R.drawable.platform_ic_notification)
            .setContentTitle(context.getString(R.string.platform_channel_changes_name))
            .build()
        return Notification.Builder(context, NotificationContract.CHANNEL_CHANGES)
            .setSmallIcon(R.drawable.platform_ic_notification)
            .setCategory(Notification.CATEGORY_EVENT)
            .setContentTitle(formatter.title(notice))
            .setContentText(formatter.text(notice, time.today(), time.zone()))
            .setStyle(Notification.BigTextStyle().bigText(formatter.text(notice, time.today(), time.zone())))
            .setGroup(groupKey)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(contentIntent(notice, tag, id))
            .build()
    }

    private fun summary(group: ChangeGroup, groupKey: String): Notification {
        val count = group.notices.size
        return Notification.Builder(context, NotificationContract.CHANNEL_CHANGES)
            .setSmallIcon(R.drawable.platform_ic_notification)
            .setCategory(Notification.CATEGORY_EVENT)
            .setContentTitle(group.calendarName)
            .setContentText(context.resources.getQuantityString(R.plurals.platform_change_summary, count, count))
            .setGroup(groupKey)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(launchIntent("$groupKey\u0000summary", groupKey.hashCode(), null))
            .build()
    }

    private fun contentIntent(notice: ChangeNotice, tag: String, id: Int): PendingIntent = launchIntent(tag, id, tapTargetOf(notice, time.zone()))

    /**
     * Starts the launcher activity as the reminder notification does ([NotificationContract]): explicit component, new task, single
     * top. The pending intents are told apart by the identifier (the notification tag) and the request code (its id).
     */
    private fun launchIntent(tag: String, id: Int, target: ChangeTap?): PendingIntent {
        val intent = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)) {
            "The app has no launcher activity to open from a change notification"
        }
        intent.setIdentifier(tag)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        when (target) {
            is ChangeTap.Occurrence -> {
                intent.setAction(NotificationContract.ACTION_OPEN_OCCURRENCE)
                for ((key, value) in target.request.toExtras()) {
                    when (value) {
                        is Long -> intent.putExtra(key, value)
                        is String -> intent.putExtra(key, value)
                    }
                }
            }
            is ChangeTap.Day -> {
                intent.setAction(NotificationContract.ACTION_OPEN_DAY)
                intent.putExtra(NotificationContract.EXTRA_EPOCH_DAY, target.epochDay)
            }
            ChangeTap.App, null -> Unit
        }
        return PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    internal companion object {
        const val TAG_PREFIX = "change\u0000"
        const val GROUP_PREFIX = "changes-"

        /** Id of the summary notification; its tag is the group key, so it cannot collide with an event (those have [TAG_PREFIX]). */
        const val SUMMARY_ID = 0x4E54
    }
}

/**
 * The words of a change notification for a [Context] (the `platform_change_` strings). Used by [AndroidChangeNotifier] and, for
 * a preview of the texts, by the gallery of `:app`.
 */
object ChangeNotificationTexts {
    internal fun formatterFor(context: Context): ChangeTextFormatter {
        val locale = Locale.getDefault()
        val reminder = ReminderTextFormatter(
            today = context.getString(R.string.platform_reminder_today),
            tomorrow = context.getString(R.string.platform_reminder_tomorrow),
            datePattern = context.getString(R.string.platform_reminder_date_pattern),
            timePattern = context.getString(R.string.platform_reminder_time_pattern),
            allDaySingle = context.getString(R.string.platform_reminder_all_day_single),
            allDayRange = context.getString(R.string.platform_reminder_all_day_range),
            locale = locale,
        )
        return ChangeTextFormatter(
            titles = mapOf(
                ChangeKind.CREATED to context.getString(R.string.platform_change_title_created),
                ChangeKind.CHANGED to context.getString(R.string.platform_change_title_changed),
                ChangeKind.DELETED to context.getString(R.string.platform_change_title_deleted),
            ),
            withAuthor = mapOf(
                ChangeKind.CREATED to context.getString(R.string.platform_change_text_created),
                ChangeKind.CHANGED to context.getString(R.string.platform_change_text_changed),
                ChangeKind.DELETED to context.getString(R.string.platform_change_text_deleted),
            ),
            withoutAuthor = mapOf(
                ChangeKind.CREATED to context.getString(R.string.platform_change_text_created_unknown),
                ChangeKind.CHANGED to context.getString(R.string.platform_change_text_changed_unknown),
                ChangeKind.DELETED to context.getString(R.string.platform_change_text_deleted_unknown),
            ),
            withTime = context.getString(R.string.platform_change_text_with_time),
            untitled = context.getString(R.string.platform_reminder_untitled),
            times = reminder,
            locale = locale,
        )
    }

    /** Title and text of [notice] as the notification shows them; [today] and [zone] decide how the time is named ("Heute", "Morgen"). */
    fun of(context: Context, notice: ChangeNotice, today: java.time.LocalDate, zone: java.time.ZoneId): Pair<String, String> {
        val formatter = formatterFor(context)
        return formatter.title(notice) to formatter.text(notice, today, zone)
    }
}
