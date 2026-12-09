package de.lulurobb.nckalender.platform.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import de.lulurobb.nckalender.platform.NcPlatform
import kotlin.coroutines.cancellation.CancellationException

/**
 * Worker of the periodic and the "sync soon" work (7.9): calls the hook `runSync` with the trigger from the input data.
 * It never asks for a repeat: unreachable server, invalid login or any error end the work with success, so background
 * work runs only in the chosen interval (battery, 7.9). Cancellation by WorkManager passes through.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    // If minSdk is ever lowered below 31, expedited work needs getForegroundInfo() here.
    override suspend fun doWork(): Result {
        val trigger = SyncWork.triggerOf(inputData.getString(SyncWork.KEY_TRIGGER))
        try {
            NcPlatform.get(applicationContext).hooks.runSync(trigger)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The details were handled (or hidden, SE-02) by the sync; a worker does not repeat itself.
        }
        return Result.success()
    }
}
