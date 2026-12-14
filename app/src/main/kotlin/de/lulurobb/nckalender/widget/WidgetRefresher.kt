package de.lulurobb.nckalender.widget

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.platform.NcPlatform
import de.lulurobb.nckalender.platform.startup.StartupState
import de.lulurobb.nckalender.ui.theme.AccentSourceResolver
import de.lulurobb.nckalender.ui.theme.SystemAccent
import de.lulurobb.nckalender.ui.theme.SystemAccentTones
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
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.emitAll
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

/** Moment of the midnight fallback alarm: one minute after the next midnight of [now]'s zone (epoch milliseconds). */
internal fun nextMidnightAlarmMillis(now: ZonedDateTime): Long =
    now.toInstant().toEpochMilli() + millisToMidnight(now) + MIDNIGHT_SLACK_MILLIS

private const val MIDNIGHT_SLACK_MILLIS = 60_000L

/**
 * The redraw trigger for a change of the resolved accent (DA-07): emits when the setting or the cached server colour changes the
 * resolved tones, never for the current value (the start already draws once) and never when the resolved tones stay the same.
 */
internal fun accentRedraws(source: Flow<AccentSource>, serverColor: Flow<Int?>, wallpaper: SystemAccentTones?): Flow<Unit> =
    AccentSourceResolver.flow(source, serverColor, wallpaper).drop(1).map { }

/**
 * Runs [body] only while switched on (WI-03): [set] starts it once and stops it again, both idempotent. The refresher
 * switches it with the number of placed widgets, so nothing is observed without a widget.
 */
internal class ObservationSwitch(private val scope: CoroutineScope, private val body: suspend () -> Unit) {
    private var job: Job? = null

    @Synchronized
    fun isOn(): Boolean = job?.isActive == true

    @Synchronized
    fun set(on: Boolean) {
        if (on) {
            if (job?.isActive != true) job = scope.launch { body() }
        } else {
            job?.cancel()
            job = null
        }
    }
}

/**
 * Inexact alarm at the next local midnight (no exact-alarm permission) as a fallback besides `DATE_CHANGED` (WI-03): an
 * explicit broadcast to the widget receiver, which redraws and arms the next one. One alarm per receiver class.
 */
internal object MidnightAlarm {
    const val ACTION = "de.lulurobb.nckalender.widget.MIDNIGHT"

    private fun intent(context: Context, receiver: Class<*>): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0, Intent(ACTION).setClass(context, receiver), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun arm(context: Context, receiver: Class<*>) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val now = ZonedDateTime.now()
        manager.set(AlarmManager.RTC, nextMidnightAlarmMillis(now), intent(context, receiver))
    }

    fun cancel(context: Context, receiver: Class<*>) {
        context.getSystemService(AlarmManager::class.java)?.cancel(intent(context, receiver))
    }
}

/**
 * Keeps the widgets up to date while the process runs (WI-03), but only while at least one widget is placed
 * ([evaluate], called at the start of the process and by the enable/disable callbacks of the receivers). Then it redraws
 * after each finished sync run, after every change of the visible occurrences (own changes, sync, hiding a calendar,
 * deletes), when the resolved accent changes (setting "Akzentfarbe" or the cached server colour, DA-07), when an account appears or goes, when the start-up state changes (the observation starts again after a
 * logout or re-login), when an activity of the app stops (colours and settings change there), at midnight, and once at the
 * start. Redraws are throttled ([THROTTLE_MILLIS]).
 *
 * The change signal is cheap: only the change notification of the occurrence query is used (`Query.asFlow()` without
 * `mapToList`), the list is not read. A dead process is woken by `DATE_CHANGED`, `TIME_SET`, `TIMEZONE_CHANGED`, the
 * midnight alarm ([MidnightAlarm]) and the launcher update of [NcWidgetReceiver]. Started once by `NcApplication`.
 */
internal class WidgetRefresher private constructor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val manual = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val observation = ObservationSwitch(scope) { observe() }

    /** Counts the placed widgets and switches the observation and the midnight alarms; call after a widget was enabled or disabled. */
    fun evaluate() {
        scope.launch {
            try {
                val manager = GlanceAppWidgetManager(context)
                val month = manager.getGlanceIds(MonthWidget::class.java).isNotEmpty()
                val week = manager.getGlanceIds(WeekWidget::class.java).isNotEmpty()
                observation.set(month || week)
                if (month) MidnightAlarm.arm(context, MonthWidgetReceiver::class.java) else MidnightAlarm.cancel(context, MonthWidgetReceiver::class.java)
                if (week) MidnightAlarm.arm(context, WeekWidgetReceiver::class.java) else MidnightAlarm.cancel(context, WeekWidgetReceiver::class.java)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The next callback decides again.
            }
        }
    }

    private fun begin() {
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
        evaluate()
    }

    /** Collects the triggers and redraws; stays alive across logout and re-login (the start-up state and the account key the inner flows). */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun observe() {
        val platform = NcPlatform.get(context)
        merge(
            manual,
            accentChanges(platform),
            platform.startupState.flatMapLatest { state ->
                if (state != StartupState.Running) {
                    flowOf(Unit)
                } else {
                    accountPresence(platform).flatMapLatest {
                        merge(flowOf(Unit), changes(platform), syncRuns(platform))
                            .catch { e -> if (e is CancellationException) throw e }
                    }
                }
            },
        ).throttled(THROTTLE_MILLIS).collect { redraw() }
    }

    /**
     * A change of the resolved accent (the setting "Akzentfarbe" or the cached server colour, DA-07) redraws the widgets; the first
     * value is the current one and is skipped, the start already draws once.
     */
    private fun accentChanges(platform: NcPlatform): Flow<Unit> =
        accentRedraws(
            platform.settingsStore.settings.map { it.accentSource },
            platform.serverAccentColor,
            SystemAccent.read(context),
        )

    /** Every change of the occurrence tables around today (no list is read), restarted each day so the window follows the date. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun changes(platform: NcPlatform): Flow<Unit> =
        dayTicks(platform).flatMapLatest { today ->
            val zone = platform.time.zone()
            platform.store.observeOccurrenceChanges(
                today.minusDays(WINDOW_DAYS).atStartOfDay(zone).toInstant(),
                today.plusDays(WINDOW_DAYS).atStartOfDay(zone).toInstant(),
            ).drop(1)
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

    /** Whether an account exists; a change restarts the inner observation and redraws. Failing reads count as "no account". */
    private fun accountPresence(platform: NcPlatform): Flow<Boolean> =
        flow { emitAll(platform.accounts.observe().map { it != null }) }
            .catch { e -> if (e is CancellationException) throw e else emit(false) }
            .distinctUntilChanged()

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
        var current: WidgetRefresher? = null
            private set

        /** Starts the refresher of this process (once). Call in the main process after [NcPlatform.init]. */
        @Synchronized
        fun start(application: Application) {
            if (current != null) return
            current = WidgetRefresher(application).also { it.begin() }
        }
    }
}
