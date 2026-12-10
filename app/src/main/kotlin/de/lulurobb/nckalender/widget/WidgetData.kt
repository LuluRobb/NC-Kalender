package de.lulurobb.nckalender.widget

import android.content.Context
import de.lulurobb.nckalender.NcApplication
import de.lulurobb.nckalender.ui.common.AppLocale
import de.lulurobb.nckalender.core.time.today
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.platform.NcPlatform
import de.lulurobb.nckalender.platform.startup.StartupState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId

/**
 * Reads what the widgets show from the local database (WI-01, WI-02, no network). Runs on the worker of the widget update
 * (the queries switch to the IO dispatcher of the store). Waits a short time for the start-up of a cold process
 * ([NcPlatform.startupState]); without a running database (not started, failed, slow) the state is [WidgetState.OpenApp]
 * ("NC Kalender öffnen"), without an account [WidgetState.SignedOut] ("In NC Kalender anmelden"). Hidden calendars are not read ([de.lulurobb.nckalender.core.event.EventQueries]).
 */
internal object WidgetData {

    /** How long a widget update waits for the start-up of the process (a receiver may only run about 10 seconds). */
    private const val START_WAIT_MILLIS = 8_000L

    /** The month widget content; [offset] pages the shown month (0 = current, WI-01). */
    suspend fun month(context: Context, offset: Int = 0): WidgetState<MonthWidgetModel> = read(context) { platform, weekStart, zone ->
        val today = platform.time.today()
        val start = MonthWidgetBuilder.gridStart(MonthWidgetBuilder.shownMonth(today, offset), weekStart)
        val occurrences = platform.eventQueries.occurrencesOnce(
            start.atStartOfDay(zone).toInstant(),
            start.plusDays(MonthWidgetBuilder.WEEKS * 7L).atStartOfDay(zone).toInstant(),
        )
        MonthWidgetBuilder.build(today, weekStart, occurrences, zone, AppLocale.current(), offset)
    }

    suspend fun week(context: Context): WidgetState<WeekWidgetModel> = read(context) { platform, weekStart, zone ->
        val today = platform.time.today()
        val first = WeekWidgetBuilder.firstDay(today, weekStart)
        val occurrences = platform.eventQueries.occurrencesOnce(
            first.atStartOfDay(zone).toInstant(),
            first.plusDays(7).atStartOfDay(zone).toInstant(),
        )
        WeekWidgetBuilder.build(today, platform.time.now(), weekStart, occurrences, zone, AppLocale.current())
    }

    private suspend fun <T> read(context: Context, build: suspend (NcPlatform, WeekStart, ZoneId) -> T): WidgetState<T> {
        val platform = NcPlatform.get(context)
        val started = withTimeoutOrNull(START_WAIT_MILLIS) {
            platform.startupState.first { it != StartupState.NotStarted && it != StartupState.Starting }
        }
        // A failed or slow start-up says nothing about the account: neutral hint, not "anmelden".
        if (started != StartupState.Running || (context.applicationContext as? NcApplication)?.startFailed?.value == true) return WidgetState.OpenApp
        return try {
            if (platform.isDatabaseClosed() || platform.accounts.account() == null) {
                WidgetState.SignedOut
            } else {
                WidgetState.Ready(build(platform, platform.settingsStore.settings.value.weekStart, platform.time.zone()))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The database went away (logout) or is not readable: the sign-in hint, the next refresh tries again.
            WidgetState.SignedOut
        }
    }
}
