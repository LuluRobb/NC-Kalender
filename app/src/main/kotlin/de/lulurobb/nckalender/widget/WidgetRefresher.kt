package de.lulurobb.nckalender.widget

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.glance.appwidget.updateAll
import de.lulurobb.nckalender.platform.NcPlatform
import de.lulurobb.nckalender.platform.startup.StartupState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * At most one value per [intervalMillis] (WI-03, throttle): the first value goes through at once, values that come during the
 * wait are merged into one that follows after it. A burst of changes (a sync run writes many objects) so draws the widgets
 * at most every few seconds and never loses the last change.
 */
internal fun <T> Flow<T>.throttled(intervalMillis: Long): Flow<T> =
    conflate().transform { value ->
        emit(value)
        delay(intervalMillis)
    }

/** Milliseconds from [now] to the next midnight of [zone] (at least 1 second, so a zone gap cannot loop). */
internal fun millisToMidnight(now: ZonedDateTime): Long =
    Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(now.zone)).toMillis().coerceAtLeast(1_000L)

/**
 * Keeps the widgets up to date while the process runs (WI-03): redraws after each finished sync run, after every change of
 * the occurrences of the visible calendars (own changes, sync, hiding a calendar, deletes), when an account appears, when an
 * activity of the app stops (calendar colours and settings change there), at midnight, and once when the start-up is done.
 * Redraws are throttled ([THROTTLE_MILLIS]). A dead process is woken by the system events of [NcWidgetReceiver] and
 * the launcher update; the start of the process runs [start] again. Started once by `NcApplication`, main process only.
 */
internal class WidgetRefresher private constructor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val manual = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private fun begin() {
        val platform = NcPlatform.get(context)
        (context as Application).registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStopped(activity: Activity) {
                manual.tryEmit(Unit)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        scope.launch {
            platform.startupState.first { it == StartupState.Running }
            merge(
                flowOf(Unit),
                manual,
                changes(platform),
                syncRuns(platform),
                accountChanges(platform),
            ).throttled(THROTTLE_MILLIS).collect { redraw() }
        }
    }

    /** Every change of the occurrences around today, restarted each day so the window follows the date. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun changes(platform: NcPlatform): Flow<Unit> =
        dayTicks(platform).flatMapLatest { today ->
            val zone = platform.time.zone()
            platform.store.observeOccurrences(
                today.minusDays(WINDOW_DAYS).atStartOfDay(zone).toInstant(),
                today.plusDays(WINDOW_DAYS).atStartOfDay(zone).toInstant(),
            ).drop(1).map { }.catch { e -> if (e is CancellationException) throw e }
        }

    /** Today's date at the start and again after each midnight (WI-03). */
    private fun dayTicks(platform: NcPlatform): Flow<LocalDate> = flow {
        while (true) {
            val now = ZonedDateTime.ofInstant(platform.time.now(), platform.time.zone())
            emit(now.toLocalDate())
            delay(millisToMidnight(now))
            manual.tryEmit(Unit)
        }
    }

    private fun syncRuns(platform: NcPlatform): Flow<Unit> =
        platform.coordinator.lastReport.filterNotNull().map { it.finishedAt }.distinctUntilChanged().map { }

    private fun accountChanges(platform: NcPlatform): Flow<Unit> =
        platform.accounts.observe().map { it != null }.distinctUntilChanged().drop(1).map { }
            .catch { e -> if (e is CancellationException) throw e }

    private suspend fun redraw() {
        try {
            MonthWidget().updateAll(context)
            WeekWidget().updateAll(context)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next change draws them again.
        }
    }

    companion object {
        /** Shortest time between two redraws (WI-03). */
        const val THROTTLE_MILLIS = 5_000L

        /** The observed occurrence window around today: the month grid and the week both lie inside it. */
        private const val WINDOW_DAYS = 45L

        @Volatile
        private var started = false

        /** Starts the refresher of this process (once). Call in the main process after [NcPlatform.init]. */
        fun start(application: Application) {
            if (started) return
            started = true
            WidgetRefresher(application).begin()
        }
    }
}
