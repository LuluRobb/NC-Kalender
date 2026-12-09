package de.lulurobb.nckalender.platform.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.lulurobb.nckalender.platform.NcPlatform
import de.lulurobb.nckalender.platform.hooks.RescheduleReason
import kotlin.coroutines.cancellation.CancellationException

/**
 * Worker of the work `reschedule` (ER-05, 8.5): calls the hook `onReschedule` after a restart, a change of time or
 * zone, an app update, or when the alarm receiver handed its work over. A failure is retried up to
 * [MAX_ATTEMPTS] times with the default back-off, because a lost planning means lost reminders.
 */
class RescheduleWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    // If minSdk is ever lowered below 31, expedited work needs getForegroundInfo() here.
    override suspend fun doWork(): Result {
        val reason = SyncWork.reasonOf(inputData.getString(SyncWork.KEY_REASON))
        return try {
            NcPlatform.get(applicationContext).hooks.onReschedule(reason)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    internal companion object {
        const val MAX_ATTEMPTS = 4
    }
}

/** Starts the work `reschedule` (ER-05, 8.5); used by the system events receiver and the alarm receiver. */
internal object RescheduleScheduling {

    /** Enqueues an expedited one-time `reschedule` work for [reason], after earlier ones of the same name. */
    fun enqueue(context: Context, reason: RescheduleReason) {
        val request = OneTimeWorkRequestBuilder<RescheduleWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(Data.Builder().putString(SyncWork.KEY_REASON, reason.name).build())
            .addTag(SyncWork.TAG)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(SyncWork.RESCHEDULE_NAME, SyncWork.RESCHEDULE_POLICY, request)
    }
}
