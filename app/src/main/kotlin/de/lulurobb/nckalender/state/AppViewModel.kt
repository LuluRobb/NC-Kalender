package de.lulurobb.nckalender.state

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.createSavedStateHandle
import de.lulurobb.nckalender.ui.settings.LicenseSource
import de.lulurobb.nckalender.ui.settings.SettingsModels
import de.lulurobb.nckalender.wiring.AppScreens
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The one `ViewModel` of an activity (9.1): holds the [AppController] (and with it the navigation state) and all screen
 * models ([screens]) across configuration changes, so rotating the device keeps the open screen, an open form, a running
 * log out and the login state. The [platform] is the implementation of [AppPlatform] of the activity; the app passes the
 * real one (`NcPlatformAdapter`), tests a [FakeAppPlatform].
 *
 * With a [savedState] the selected tab and the calendar mode also survive process death (they are written
 * on every change and read at creation, see [NavRestore]); the stack of sub screens is not restored. A restored process
 * without an account shows the setup, and the first run then starts from a fresh main view (see `AppController`).
 */
class AppViewModel(
    val platform: AppPlatform,
    time: TimeSource = TimeSource(),
    savedState: SavedStateHandle? = null,
    licenseSource: LicenseSource = NoLicenses,
    appName: String = "",
) : ViewModel() {

    val controller = AppController(
        platform,
        viewModelScope,
        time,
        restored = savedState?.let { NavRestore.restore(it[NavRestore.KEY_TAB], it[NavRestore.KEY_MODE]) },
    )

    /** The screen models of this activity, on the scope of this view model. */
    val screens = AppScreens(
        controller = controller,
        scope = viewModelScope,
        time = time,
        settingsModels = { p, scope -> SettingsModels(p, scope, licenseSource, appName, time) },
    )

    init {
        if (savedState != null) {
            viewModelScope.launch {
                controller.state
                    .map { NavRestore.encodeTab(it.tab) to NavRestore.encodeMode(it.calendarMode) }
                    .distinctUntilChanged()
                    .collect { (tab, mode) ->
                        savedState[NavRestore.KEY_TAB] = tab
                        savedState[NavRestore.KEY_MODE] = mode
                    }
            }
        }
    }

    /**
     * Creates the view model with a platform; used with `ViewModelProvider(owner, Factory(platform, ...))`. [licenseSource]
     * and [appName] are for the licenses page (10.5).
     */
    class Factory(
        private val platform: AppPlatform,
        private val licenseSource: LicenseSource = NoLicenses,
        private val appName: String = "",
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            require(modelClass.isAssignableFrom(AppViewModel::class.java)) { "Unknown view model class ${modelClass.name}" }
            @Suppress("UNCHECKED_CAST")
            return AppViewModel(platform, savedState = extras.createSavedStateHandle(), licenseSource = licenseSource, appName = appName) as T
        }
    }

    /** No licence texts (tests). */
    private object NoLicenses : LicenseSource {
        override fun readList(): String = ""

        override fun readText(spdx: String): String? = null
    }
}
