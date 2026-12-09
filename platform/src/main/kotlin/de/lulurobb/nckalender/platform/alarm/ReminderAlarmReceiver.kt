package de.lulurobb.nckalender.platform.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.lulurobb.nckalender.platform.NcPlatform
import de.lulurobb.nckalender.platform.hooks.RescheduleReason
import de.lulurobb.nckalender.platform.work.RescheduleScheduling
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Receiver of the one reminder alarm (ER-03, 8.4). Not exported: only the pending intent of [AndroidAlarmScheduler]
 * reaches it. It calls the hook `onReminderAlarm` (which is `deliverDueAndSchedule(now)`) under `goAsync()` and gives up
 * after [BUDGET_MILLIS], well below the 10 seconds a receiver may run. If the work did not finish in time or failed, the
 * same work is handed to an expedited one-time work (`RescheduleWorker`), so a reminder is never lost, at most late.
 */
class ReminderAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALARM) return
        val pending = goAsync()
        val app = context.applicationContext
        scope.launch {
            try {
                val finished = withTimeoutOrNull(BUDGET_MILLIS) {
                    NcPlatform.get(app).hooks.onReminderAlarm()
                    true
                }
                if (finished == null) RescheduleScheduling.enqueue(app, RescheduleReason.ALARM_HANDOFF)
            } catch (_: Exception) {
                RescheduleScheduling.enqueue(app, RescheduleReason.ALARM_HANDOFF)
            } finally {
                pending.finish()
            }
        }
    }

    internal companion object {
        /** Action of the alarm intent. */
        const val ACTION_ALARM = "de.lulurobb.nckalender.platform.REMINDER_ALARM"

        /** How long the receiver works itself before it hands over (8.4: under 10 s). */
        const val BUDGET_MILLIS = 8_000L

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
