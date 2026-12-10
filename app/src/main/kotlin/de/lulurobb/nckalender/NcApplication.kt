package de.lulurobb.nckalender

import android.app.Application
import android.text.format.DateFormat
import de.lulurobb.nckalender.platform.NcPlatform
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.ui.common.AppLocale
import de.lulurobb.nckalender.ui.importing.AppPlatformSource
import de.lulurobb.nckalender.widget.WidgetRefresher
import de.lulurobb.nckalender.wiring.NcPlatformAdapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Application class (AP-21, AP-26). The app wires everything by hand, there is no DI library.
 *
 * In the main process `onCreate` creates the platform facade ([NcPlatform.init] with the update repository of the build)
 * and runs its start-up ([startPlatform]) in the background: no database or network access on the main thread (the
 * construction reads only the small settings file that `ThemeBootstrap` reads before the first frame anyway). The process
 * `:restart` of `ProcessRestart` runs this class too and must neither create nor start the platform: there `onCreate`
 * returns at once.
 *
 * [appPlatform] is the one [AppPlatform] of the process (`NcPlatformAdapter`); its flows outlive every activity. It is
 * also the [AppPlatformSource] of the activities of the import package.
 */
class NcApplication : Application(), AppPlatformSource {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> })

    private val failed = MutableStateFlow(false)

    /** True when the last start-up threw (the database could not be opened); the activity shows "Erneut versuchen". */
    val startFailed: StateFlow<Boolean> = failed.asStateFlow()

    /** The real platform of the screens. Only in the main process (MainActivity and ExternalEventActivity run there). */
    val appPlatform: AppPlatform by lazy {
        NcPlatformAdapter(NcPlatform.get(this), BuildConfig.VERSION_NAME)
    }

    /** [appPlatform] for `ExternalEventActivity` (IM-01, IM-03: files and "Zum Kalender hinzufügen" from other apps). */
    override val platform: AppPlatform get() = appPlatform

    override fun onCreate() {
        super.onCreate()
        // English clock follows the system 12/24 h setting (DA-04).
        AppLocale.systemIs24Hour = { DateFormat.is24HourFormat(this) }
        if (!NcPlatform.isMainProcess(this)) return
        NcPlatform.init(this, BuildConfig.UPDATE_REPO.ifBlank { null })
        startPlatform()
        // A shared .ics file does not stay on the device (TE-10).
        scope.launch(Dispatchers.IO) { de.lulurobb.nckalender.ui.detail.EventShare.clearAll(this@NcApplication) }
        // Widgets follow syncs, changes, midnight and the start-up (WI-03).
        WidgetRefresher.start(this)
    }

    /**
     * Runs the start-up of the platform in the background; also the "Erneut versuchen" of the error screen. A failure sets
     * [startFailed] (the platform state falls back to `NotStarted`), a new attempt clears it first.
     */
    fun startPlatform() {
        val platform = NcPlatform.get(this)
        failed.value = false
        scope.launch {
            try {
                platform.start()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed.value = true
            }
        }
    }
}
