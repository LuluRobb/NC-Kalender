package de.lulurobb.nckalender.platform.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import de.lulurobb.nckalender.core.reminder.AlarmScheduler
import java.time.Instant

/** How the one alarm is registered (8.3). */
internal enum class AlarmMethod {
    /** `setExactAndAllowWhileIdle`: on the minute, also in Doze (ER-03). */
    EXACT_ALLOW_WHILE_IDLE,

    /** `setAndAllowWhileIdle`: the fallback when exact alarms are unexpectedly not allowed (8.3, 8.6). */
    INEXACT_ALLOW_WHILE_IDLE,
    ;

    companion object {
        /** Exact when the system allows it, otherwise the inexact fallback. `setAlarmClock` is never used (8.3). */
        fun choose(exactAllowed: Boolean): AlarmMethod = if (exactAllowed) EXACT_ALLOW_WHILE_IDLE else INEXACT_ALLOW_WHILE_IDLE
    }
}

/**
 * [AlarmScheduler] on the AlarmManager (ER-03, 8.3): there is only ever one alarm, the next trigger. It is a broadcast to
 * [ReminderAlarmReceiver] (not exported) with a fixed request code, `FLAG_IMMUTABLE | FLAG_UPDATE_CURRENT`, so a new call
 * replaces the old alarm. Null cancels it. The permission `USE_EXACT_ALARM` is declared by the app manifest.
 *
 * Device item (14.3): `setExactAndAllowWhileIdle` is throttled in deep Doze (about one alarm per 9 minutes per app), so
 * two reminders that are less than about 9 minutes apart may arrive together or late. Check on the target devices.
 */
class AndroidAlarmScheduler(private val context: Context) : AlarmScheduler {
    private val manager: AlarmManager = context.getSystemService(AlarmManager::class.java)

    override fun scheduleNext(at: Instant?) {
        if (at == null) {
            // Cancels the alarm and the pending intent itself: a lookup without creating one (isScheduled) then finds nothing.
            // An intent that was never created is not created just to be cancelled.
            existingPendingIntent()?.let {
                manager.cancel(it)
                it.cancel()
            }
            return
        }
        val pending = pendingIntent()
        val millis = at.toEpochMilli()
        when (AlarmMethod.choose(exactAllowed())) {
            AlarmMethod.EXACT_ALLOW_WHILE_IDLE -> try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending)
            } catch (_: SecurityException) {
                // The permission was withdrawn between the check and the call: the inexact alarm is better than none.
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending)
            }
            AlarmMethod.INEXACT_ALLOW_WHILE_IDLE -> manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending)
        }
    }

    override fun exactAllowed(): Boolean = manager.canScheduleExactAlarms()

    /** True when an alarm is registered with the system (device tests). */
    internal fun isScheduled(): Boolean = existingPendingIntent() != null

    private fun existingPendingIntent(): PendingIntent? =
        PendingIntent.getBroadcast(context, REQUEST_CODE, intent(), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)

    private fun intent(): Intent = Intent(context, ReminderAlarmReceiver::class.java).setAction(ReminderAlarmReceiver.ACTION_ALARM)

    private fun pendingIntent(): PendingIntent =
        PendingIntent.getBroadcast(context, REQUEST_CODE, intent(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    internal companion object {
        /** The fixed request code of the one alarm. */
        const val REQUEST_CODE = 0x4E43
    }
}
