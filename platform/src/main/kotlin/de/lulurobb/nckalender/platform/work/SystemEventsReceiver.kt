package de.lulurobb.nckalender.platform.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.lulurobb.nckalender.platform.hooks.RescheduleReason

/**
 * Receiver of the system events that invalidate the planned reminders (ER-05, 8.5): `BOOT_COMPLETED`, `TIME_SET`,
 * `TIMEZONE_CHANGED` and `MY_PACKAGE_REPLACED`. It does nothing but hand over to the expedited one-time work
 * `reschedule` ([RescheduleWorker]), so it returns at once. All four are protected system broadcasts that reach a
 * receiver that is not exported; any other action is ignored.
 */
class SystemEventsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val reason = SystemEventRouting.reasonFor(intent.action) ?: return
        RescheduleScheduling.enqueue(context, reason)
    }
}

/** Which system action means which reason (8.5); pure, so the routing is tested on the JVM. */
internal object SystemEventRouting {
    /** The reason for a system action, or null for an action that is not one of the four. */
    fun reasonFor(action: String?): RescheduleReason? = when (action) {
        Intent.ACTION_BOOT_COMPLETED -> RescheduleReason.BOOT
        Intent.ACTION_TIME_CHANGED -> RescheduleReason.TIME_SET
        Intent.ACTION_TIMEZONE_CHANGED -> RescheduleReason.TIMEZONE_CHANGED
        Intent.ACTION_MY_PACKAGE_REPLACED -> RescheduleReason.PACKAGE_REPLACED
        else -> null
    }
}
