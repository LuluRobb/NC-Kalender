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

/**
 * [ChangeNotifier] (ER-08, DESIGN 9.3): one notification per changed event in the channel `changes`
 * ("Änderungen in geteilten Kalendern", default importance), grouped per calendar, with a summary notification when more
 * than [ChangeGroup.SUMMARY_FROM] are active in a calendar, and only the summary "N Änderungen in <Kalender>" when one run brings
 * more than [ChangeGroup.COLLAPSE_ABOVE] ([planGroup]; the summary alerts, the single ones stay quiet, `GROUP_ALERT_SUMMARY`).
 * The notification of the same event UID in the same calendar is replaced by a newer one (stable tag and id). A tap opens the detail of the event, for a deleted event the day view ([tapTargetOf]). Title and time of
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
            val prefix = "$TAG_PREFIX${group.calendarId}\u0000"
            val active = manager.activeNotifications.filter { it.notification.group == groupKey }
            val previousCollapsed = active.firstOrNull { it.tag == groupKey && it.id == SUMMARY_ID }?.notification?.extras?.getInt(EXTRA_COLLAPSED) ?: 0
            val activeTags = active.mapNotNull { it.tag }.filter { it.startsWith(prefix) }.toSet()
            val plan = planGroup(group, previousCollapsed, activeTags) { tagOf(group.calendarId, it) }
            plan.cancel.forEach { manager.cancel(it, it.hashCode()) }
            if (plan.postIndividually) {
                for (notice in group.notices) {
                    val tag = tagOf(group.calendarId, notice)
                    manager.notify(tag, tag.hashCode(), build(notice, formatter, groupKey, tag, tag.hashCode(), quiet = plan.summary))
                }
            }
            if (plan.summary) manager.notify(groupKey, SUMMARY_ID, summary(group.calendarName, plan, groupKey))
        }
    }

    /**
     * Removes every notification of the channel `changes`: the single ones and the summaries of all calendars. Used when the
     * process leaves its account (switch, add, cancel of an add: notifications belong to the active account only, KO-09,
     * architektur 16.6). A class method on purpose: the [ChangeNotifier] interface of `:core` does not know it. Notifications of
     * other channels (reminders) are left alone. Idempotent.
     */
    fun cancelAll() {
        for (active in manager.activeNotifications) {
            if (active.notification.channelId == NotificationContract.CHANNEL_CHANGES) manager.cancel(active.tag, active.id)
        }
    }

    /** One notification per event: the tag has the event UID only, so repeated changes to one series replace each other. */
    private fun tagOf(calendarId: Long, notice: ChangeNotice) = "$TAG_PREFIX$calendarId\u0000${notice.uid}"

    private fun build(notice: ChangeNotice, formatter: ChangeTextFormatter, groupKey: String, tag: String, id: Int, quiet: Boolean): Notification {
        val publicVersion = Notification.Builder(context, NotificationContract.CHANNEL_CHANGES)
            .setSmallIcon(R.drawable.platform_ic_notification)
            .setContentTitle(context.getString(R.string.platform_channel_changes_name))
            .build()
        val text = formatter.text(notice, time.today(), time.zone())
        return Notification.Builder(context, NotificationContract.CHANNEL_CHANGES)
            .setSmallIcon(R.drawable.platform_ic_notification)
            .setCategory(Notification.CATEGORY_EVENT)
            .setContentTitle(formatter.title(notice))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setGroup(groupKey)
            // With a summary on screen the summary alerts, the single notifications stay quiet.
            .setGroupAlertBehavior(if (quiet) Notification.GROUP_ALERT_SUMMARY else Notification.GROUP_ALERT_ALL)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(contentIntent(notice, tag, id))
            .build()
    }

    /** "N Änderungen in <Kalender>"; a tap opens the app. [GroupPlan.collapsed] is kept in the extras, so the next run can continue the count. */
    private fun summary(calendarName: String, plan: GroupPlan, groupKey: String): Notification =
        Notification.Builder(context, NotificationContract.CHANNEL_CHANGES)
            .setSmallIcon(R.drawable.platform_ic_notification)
            .setCategory(Notification.CATEGORY_EVENT)
            .setContentTitle(context.resources.getQuantityString(R.plurals.platform_change_summary, plan.total, plan.total, calendarName))
            .setGroup(groupKey)
            .setGroupSummary(true)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
            .setAutoCancel(true)
            .setExtras(android.os.Bundle().apply { putInt(EXTRA_COLLAPSED, plan.collapsed) })
            .setContentIntent(launchIntent("$groupKey\u0000summary", groupKey.hashCode(), null))
            .build()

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

        /** Extra of the summary: how many changes only the summary holds (a large run showed no single notifications). */
        const val EXTRA_COLLAPSED = "de.lulurobb.nckalender.extra.COLLAPSED_CHANGES"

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
        val locale = notificationLocale()
        val reminder = ReminderTextFormatter(
            today = context.getString(R.string.platform_reminder_today),
            tomorrow = context.getString(R.string.platform_reminder_tomorrow),
            datePattern = context.getString(R.string.platform_reminder_date_pattern),
            timePattern = timePattern(context, locale),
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
