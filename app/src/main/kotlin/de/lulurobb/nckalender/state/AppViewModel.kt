package de.lulurobb.nckalender.state

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.createSavedStateHandle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The one `ViewModel` of an activity (9.1): holds the [AppController] (and with it the navigation state) across
 * configuration changes, so rotating the device keeps the open screen. The [platform] is the implementation of
 * [AppPlatform] of the activity; the wiring package passes the real one, the debug gallery a [FakeAppPlatform].
 *
 * With a [savedState] the selected tab and the calendar mode also survive process death (they are written
 * on every change and read at creation, see [NavRestore]); the stack of sub screens is not restored.
 */
class AppViewModel(
    val platform: AppPlatform,
    time: TimeSource = TimeSource(),
    savedState: SavedStateHandle? = null,
) : ViewModel() {

    val controller = AppController(
        platform,
        viewModelScope,
        time,
        restored = savedState?.let { NavRestore.restore(it[NavRestore.KEY_TAB], it[NavRestore.KEY_MODE]) },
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

    /** Creates the view model with a platform; used with `ViewModelProvider(owner, Factory(platform))`. */
    class Factory(private val platform: AppPlatform) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            require(modelClass.isAssignableFrom(AppViewModel::class.java)) { "Unknown view model class ${modelClass.name}" }
            @Suppress("UNCHECKED_CAST")
            return AppViewModel(platform, savedState = extras.createSavedStateHandle()) as T
        }
    }
}
