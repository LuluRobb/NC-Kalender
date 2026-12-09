package de.lulurobb.nckalender.ui.importing

import android.content.ContentResolver
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcSpinner
import de.lulurobb.nckalender.ui.components.rememberBarMaterial
import de.lulurobb.nckalender.ui.detail.EventRoute
import de.lulurobb.nckalender.ui.detail.EventScreens
import de.lulurobb.nckalender.ui.theme.AccentPalette
import de.lulurobb.nckalender.ui.theme.ApplyWindowTheme
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.ui.theme.SystemAccent
import de.lulurobb.nckalender.ui.theme.ThemeBootstrap
import de.lulurobb.nckalender.ui.theme.isDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * What the `Application` offers the activities for the platform (9.1). The wiring lets `NcApplication` implement it; as long as it does not,
 * [ExternalEventActivity] only shows the hint to open the app first.
 */
interface AppPlatformSource {
    val platform: AppPlatform
}

/**
 * The view model of [ExternalEventActivity]: its own [AppController] (one per activity, 9.1), the event screens and the import screens
 * on it. It survives rotation, so an open form or import does too. [start] runs the call once.
 */
class ExternalHost(val platform: AppPlatform) : ViewModel() {

    val controller = AppController(platform, viewModelScope)
    val screens = EventScreens(controller, viewModelScope)
    val imports = ImportScreens(controller, viewModelScope)

    private val mutableOpened = MutableStateFlow(false)

    /** True once the screen of the call was opened; when the stack is empty again afterwards, the call is done and the activity closes. */
    val opened: StateFlow<Boolean> = mutableOpened.asStateFlow()

    /** Starts the call: a file leads to the import screen, an insert request to the prefilled new event form (IM-01, IM-03). */
    fun start(request: ExternalRequest, resolver: ContentResolver) {
        viewModelScope.launch {
            when (request) {
                is ExternalRequest.ImportFile -> imports.open(ImportFileReader(resolver).read(Uri.parse(request.uri)))
                is ExternalRequest.InsertEvent -> screens.openNewForm(prefill = platform.insertPrefill(request.extras))
                ExternalRequest.Unsupported -> return@launch
            }
            mutableOpened.value = true
        }
    }

    class Factory(private val platform: AppPlatform) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            require(modelClass.isAssignableFrom(ExternalHost::class.java)) { "Unknown view model class ${modelClass.name}" }
            @Suppress("UNCHECKED_CAST")
            return ExternalHost(platform) as T
        }
    }
}

/**
 * Calls from other apps (IM-01, IM-03, 10.1): "Open with" and "Share" for `.ics` files lead to the import screen, "Zum Kalender hinzufügen"
 * (`ACTION_INSERT`) to the new event form with the given title, time, place and description.
 *
 * A separate activity, not intent filters on [de.lulurobb.nckalender.MainActivity]: it runs in the task of the calling app, so back (and the end
 * of the call) returns there and the main activity of the app is not touched, and a call never lands on top of the user's own navigation
 * stack. It has its own `AppController`, and the same screens.
 *
 * Without an account the activity shows a hint with a button to the app (10.1 step 1): the call is not kept for after the login, because
 * the app cannot hold a file permission across the setup; the sender starts the call again.
 * When the screen is done (imported, saved, left) the activity shows the snackbar for a moment and closes.
 */
class ExternalEventActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = ThemeBootstrap.read(this)
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val dark = isDarkTheme(mode, systemDark)
        window.setBackgroundDrawable(ColorDrawable(if (dark) AccentPalette.BG_DARK else AccentPalette.BG_LIGHT))
        val barStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        val accent = SystemAccent.read(this)

        val request = ExternalIntents.parse(intentData(intent))
        val platform = (application as? AppPlatformSource)?.platform
        val hint = when {
            request is ExternalRequest.Unsupported -> R.string.external_unsupported
            platform == null || platform.account.value == null -> R.string.external_need_account
            else -> null
        }
        val host = if (hint == null && platform != null) ViewModelProvider(this, ExternalHost.Factory(platform))[ExternalHost::class.java] else null
        if (host != null && savedInstanceState == null) host.start(request, contentResolver)

        setContent {
            val currentDark = isDarkTheme(mode, isSystemInDarkTheme())
            ApplyWindowTheme(currentDark)
            NcTheme(dark = currentDark, accentTones = accent, barMaterial = rememberBarMaterial()) {
                if (host == null) {
                    ExternalHint(
                        text = stringResource(hint ?: R.string.external_unsupported),
                        openApp = hint == R.string.external_need_account,
                        onOpenApp = ::openApp,
                        onClose = ::finish,
                    )
                } else {
                    ExternalContent(host, onDone = ::finish)
                }
            }
        }
    }

    private fun openApp() {
        packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it) }
        finish()
    }

    @Suppress("DEPRECATION")
    private fun intentData(intent: Intent): ExternalIntentData {
        val extras = intent.extras
        val insert = ExternalIntents.INSERT_EXTRA_KEYS.associateWith { key -> extras?.get(key) }.filterValues { it != null }
        val stream: Uri? = try {
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        } catch (_: RuntimeException) {
            null
        }
        return ExternalIntentData(
            action = intent.action,
            mimeType = intent.type,
            dataUri = intent.dataString,
            streamUri = stream?.toString(),
            extras = insert,
        )
    }

}

/** Time the snackbar of the result stays visible before the activity closes. */
private const val RESULT_MILLIS = 1800L

@Composable
private fun ExternalContent(host: ExternalHost, onDone: () -> Unit) {
    val opened by host.opened.collectAsState()
    AppRoot(host.controller) { route ->
        when {
            host.imports.handles(route) -> ImportRoute(route as AppRoute.Import, host.imports)
            host.screens.handles(route) -> EventRoute(route, host.screens)
            else -> Waiting(done = opened && route is AppRoute.Main, onDone = onDone)
        }
    }
}

/** The empty ground below the screens: a spinner while the call starts, and the end of the call once the screen is gone. */
@Composable
private fun Waiting(done: Boolean, onDone: () -> Unit) {
    LaunchedEffect(done) {
        if (done) {
            delay(RESULT_MILLIS)
            onDone()
        }
    }
    Column(
        Modifier.fillMaxSize().background(NcTheme.colors.bg).statusBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!done) {
            NcSpinner()
            Text(stringResource(R.string.external_waiting), style = NcTheme.type.body, color = NcTheme.colors.label2)
        }
    }
}

/** The hint without an account or for a call the app does not take (10.1 step 1). */
@Composable
internal fun ExternalHint(text: String, openApp: Boolean, onOpenApp: () -> Unit, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(NcTheme.colors.bg).statusBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.Start,
    ) {
        Text(text, style = NcTheme.type.body, color = NcTheme.colors.label)
        if (openApp) NcButton(stringResource(R.string.external_open_app), onOpenApp, wide = true)
        NcButton(stringResource(R.string.external_close), onClose, wide = true, style = NcButtonStyle.Outlined)
    }
}
