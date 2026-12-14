package de.lulurobb.nckalender.ui.importing

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import de.lulurobb.nckalender.ui.setup.SetupTitle
import de.lulurobb.nckalender.ui.setup.SetupBrand
import de.lulurobb.nckalender.ui.setup.SetupFrame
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
import de.lulurobb.nckalender.NcApplication
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.StartupGate
import de.lulurobb.nckalender.platform.NcPlatform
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
import de.lulurobb.nckalender.ui.theme.rememberAccentTones
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
 * on it. It survives rotation, so an open form or import does too. [start] runs the call once; the flag lives here (not in
 * `savedInstanceState`), so a rotation neither repeats the call nor leaves it unstarted. The controller shows its screens over a
 * running re-login: the call goes on with the existing account, the local changes are uploaded after the login (10.1).
 */
class ExternalHost(val platform: AppPlatform) : ViewModel() {

    val controller = AppController(platform, viewModelScope, screensOverRelogin = true)
    val screens = EventScreens(controller, viewModelScope)
    val imports = ImportScreens(controller, viewModelScope)

    private val mutableOpened = MutableStateFlow(false)

    /** True once the screen of the call was opened; when the stack is empty again afterwards, the call is done and the activity closes. */
    val opened: StateFlow<Boolean> = mutableOpened.asStateFlow()

    private var started = false

    /**
     * Starts the call once: a file leads to the import screen, an insert request to the prefilled new event form (IM-01, IM-03).
     * Call it when the account is known. Unexpected exceptions never end the activity: an unreadable file shows the import
     * screen with its problem, a failing prefill opens the empty form.
     */
    fun start(request: ExternalRequest, resolver: ContentResolver) {
        if (started || request is ExternalRequest.Unsupported) return
        started = true
        viewModelScope.launch {
            // The controller learns the account a moment after the platform: a screen pushed earlier would be refused.
            controller.state.first { it.account != null }
            try {
                when (request) {
                    is ExternalRequest.ImportFile -> imports.open(imports.readOrProblem(resolver, Uri.parse(request.uri)))
                    is ExternalRequest.InsertEvent -> screens.openNewForm(prefill = prefillOrNull(request))
                    ExternalRequest.Unsupported -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Nothing more to show: the activity closes after the short wait.
            }
            mutableOpened.value = true
        }
    }

    private suspend fun prefillOrNull(request: ExternalRequest.InsertEvent) = try {
        platform.insertPrefill(request.extras)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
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
 * The activity waits for the same start-up as the app ([StartupGate]: database open, account read, problem screens for a failed
 * start) and starts the call only then. Without an account it shows a hint with a button to the app (10.1 step 1): the call is not
 * kept for after the login, because the app cannot hold a file permission across the setup; the sender starts the call again.
 * A running re-login does not stop the call (the existing account is used, 10.1). The extras of the intent come from outside and are
 * read defensively. When the screen is done (imported, saved, left) the activity shows the snackbar for a moment and closes.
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
        val wallpaper = SystemAccent.read(this)

        val request = ExternalIntents.parse(intentData(intent))
        val app = application as? NcApplication
        val platform = (application as? AppPlatformSource)?.platform
        val hint = when {
            request is ExternalRequest.Unsupported -> R.string.external_unsupported
            platform == null || app == null -> R.string.external_need_account
            else -> null
        }
        val host = if (hint == null && platform != null) ViewModelProvider(this, ExternalHost.Factory(platform))[ExternalHost::class.java] else null

        setContent {
            val currentDark = isDarkTheme(mode, isSystemInDarkTheme())
            val nc = NcPlatform.get(this)
            val accent by rememberAccentTones(nc.settingsStore.settings, nc.serverAccentColor, wallpaper)
            ApplyWindowTheme(currentDark)
            NcTheme(dark = currentDark, accentTones = accent, barMaterial = rememberBarMaterial()) {
                if (host == null || app == null) {
                    ExternalHint(
                        text = stringResource(hint ?: R.string.external_unsupported),
                        openApp = hint == R.string.external_need_account,
                        onOpenApp = ::openApp,
                        onClose = ::finish,
                    )
                } else {
                    StartupGate(NcPlatform.get(this), app, host.platform) {
                        val account by host.platform.account.collectAsState()
                        if (account == null) {
                            ExternalHint(
                                text = stringResource(R.string.external_need_account),
                                openApp = true,
                                onOpenApp = ::openApp,
                                onClose = ::finish,
                            )
                        } else {
                            LaunchedEffect(host) { host.start(request, contentResolver) }
                            ExternalContent(host, onDone = ::finish)
                        }
                    }
                }
            }
        }
    }

    private fun openApp() {
        packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it) }
        finish()
    }

    /** The intent as plain values. It comes from another app: every read of its extras can throw (`BadParcelableException`), so each is guarded. */
    @Suppress("DEPRECATION")
    private fun intentData(intent: Intent): ExternalIntentData {
        val extras = runCatching { intent.extras }.getOrNull()
        val insert = ExternalIntents.INSERT_EXTRA_KEYS
            .associateWith { key -> runCatching { extras?.get(key) }.getOrNull() }
            .filterValues { it != null }
        val stream: Uri? = runCatching { intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) }.getOrNull()
        val dataUri = runCatching { intent.dataString }.getOrNull()
        val streamUri = stream?.toString()
        // A VIEW or SEND without a type (an explicit call): ask the provider for the type of the file.
        val mimeType = runCatching { intent.type ?: intent.resolveType(this) }.getOrNull()
            ?: runCatching { (if (intent.action == Intent.ACTION_SEND) streamUri else dataUri)?.let { contentResolver.getType(Uri.parse(it)) } }.getOrNull()
        return ExternalIntentData(
            action = intent.action,
            mimeType = mimeType,
            dataUri = dataUri,
            streamUri = streamUri,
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
            // Nothing of the call is on screen: still starting (spinner), or the screen is gone again (the call is done).
            else -> Waiting(done = opened, onDone = onDone)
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

/**
 * The hint without an account or for a call the app does not take (10.1 step 1), in the layout of the login screens
 * ([SetupFrame]): brand, title, text, then the buttons. [openApp] is the case without an account.
 */
@Composable
internal fun ExternalHint(text: String, openApp: Boolean, onOpenApp: () -> Unit, onClose: () -> Unit) {
    SetupFrame {
        SetupBrand()
        SetupTitle(stringResource(if (openApp) R.string.external_need_account_title else R.string.external_unsupported_title))
        Spacer(Modifier.height(16.dp))
        Text(text, style = NcTheme.type.body, color = NcTheme.colors.label2)
        Spacer(Modifier.height(32.dp))
        if (openApp) {
            NcButton(stringResource(R.string.external_open_app), onOpenApp, wide = true)
            Spacer(Modifier.height(8.dp))
        }
        NcButton(stringResource(R.string.external_close), onClose, wide = true, style = NcButtonStyle.Outlined)
    }
}
