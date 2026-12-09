package de.lulurobb.nckalender.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope

/**
 * The one `ViewModel` of an activity (9.1): holds the [AppController] (and with it the navigation state) across
 * configuration changes, so rotating the device keeps the open screen. The [platform] is the implementation of
 * [AppPlatform] of the activity; the wiring package passes the real one, the debug gallery a [FakeAppPlatform].
 */
class AppViewModel(val platform: AppPlatform, time: TimeSource = TimeSource()) : ViewModel() {

    val controller = AppController(platform, viewModelScope, time)

    /** Creates the view model with a platform; used with `ViewModelProvider(owner, Factory(platform))`. */
    class Factory(private val platform: AppPlatform) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(AppViewModel::class.java)) { "Unknown view model class ${modelClass.name}" }
            return AppViewModel(platform) as T
        }
    }
}
