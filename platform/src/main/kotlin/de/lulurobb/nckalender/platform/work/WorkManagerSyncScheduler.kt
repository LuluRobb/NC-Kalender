package de.lulurobb.nckalender.platform.work

import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.SyncTrigger
import java.util.concurrent.TimeUnit

/**
 * [SyncScheduler] on WorkManager (SY-05, SY-06, 7.9). The scheduler only starts a run; the run itself is
 * `SyncWorker`, which calls the hook `runSync`.
 *
 * Network condition: an Internet capable network, but NOT the "validated" flag that `NetworkType.CONNECTED` implies. A
 * Nextcloud in the home network is reachable on a Wi-Fi without Internet, which is never validated, so the usual
 * CONNECTED constraint would never let the work run there (see the note at `AndroidConnectivityMonitor`).
 */
class WorkManagerSyncScheduler(context: Context) : SyncScheduler {
    private val work: WorkManager = WorkManager.getInstance(context.applicationContext)

    override fun requestSoon(trigger: SyncTrigger) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(networkConstraints())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(Data.Builder().putString(SyncWork.KEY_TRIGGER, trigger.name).build())
            .addTag(SyncWork.TAG)
            .build()
        work.enqueueUniqueWork(SyncWork.ONE_TIME_NAME, SyncWork.ONE_TIME_POLICY, request)
    }

    override fun setInterval(interval: SyncInterval) {
        when (val plan = SyncWork.periodicPlan(interval)) {
            SyncWork.PeriodicPlan.Cancel -> work.cancelUniqueWork(SyncWork.PERIODIC_NAME)
            is SyncWork.PeriodicPlan.Every -> {
                val request = PeriodicWorkRequestBuilder<SyncWorker>(plan.minutes, TimeUnit.MINUTES)
                    .setConstraints(networkConstraints())
                    .setInputData(Data.Builder().putString(SyncWork.KEY_TRIGGER, SyncTrigger.PERIODIC.name).build())
                    .addTag(SyncWork.TAG)
                    .build()
                work.enqueueUniquePeriodicWork(SyncWork.PERIODIC_NAME, SyncWork.PERIODIC_POLICY, request)
            }
        }
    }

    override fun cancelAll() {
        work.cancelAllWorkByTag(SyncWork.TAG)
    }

    internal companion object {
        /** Internet capable network, validated or not. */
        fun networkConstraints(): Constraints {
            val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
            return Constraints.Builder().setRequiredNetworkRequest(request, NetworkType.CONNECTED).build()
        }
    }
}
