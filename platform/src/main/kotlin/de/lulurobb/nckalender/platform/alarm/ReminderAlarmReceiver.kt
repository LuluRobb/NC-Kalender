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
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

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
        // The delivery is its own job. The receiver ends after the budget whatever the job does (a stuck call must not
        // keep the broadcast open), and then hands the same work to WorkManager.
        val delivery = scope.async { NcPlatform.get(app).hooks.onReminderAlarm() }
        scope.launch {
            try {
                if (!AlarmDelivery.finishedInBudget(delivery, BUDGET_MILLIS)) {
                    RescheduleScheduling.enqueue(app, RescheduleReason.ALARM_HANDOFF)
                }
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

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
