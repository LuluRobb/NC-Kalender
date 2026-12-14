package de.lulurobb.nckalender

import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.platform.NcPlatform
import de.lulurobb.nckalender.platform.system.CustomTabsLauncher
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.AppViewModel
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.rememberBarMaterial
import de.lulurobb.nckalender.ui.settings.AssetLicenseSource
import de.lulurobb.nckalender.ui.setup.LocalLoginBrowser
import de.lulurobb.nckalender.ui.setup.LoginBrowser
import de.lulurobb.nckalender.ui.theme.AccentPalette
import de.lulurobb.nckalender.ui.theme.ApplyWindowTheme
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.ui.theme.SystemAccent
import de.lulurobb.nckalender.ui.theme.ThemeBootstrap
import de.lulurobb.nckalender.ui.theme.isDarkTheme
import de.lulurobb.nckalender.ui.theme.rememberAccentTones
import de.lulurobb.nckalender.wiring.AppContent
import de.lulurobb.nckalender.wiring.StartupScreen
import de.lulurobb.nckalender.wiring.startupScreen
import de.lulurobb.nckalender.widget.widgetTargetOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * The one activity of the app (9.1, 9.2, AP-26).
 *
 * - **Theme.** Window background and system bar symbols follow the theme setting before `setContent`, so nothing flashes
 *   in the wrong colour in the first frame, and stay in step with the setting and the system mode ([ApplyWindowTheme],
 *   DA-02, 9.5). The setting is read from the shared preferences (`ThemeBootstrap`) and followed through a preference
 *   listener; the settings screen writes the same file. The accent follows the setting "Akzentfarbe" and the cached server colour
 *   (DA-01, DA-07, [rememberAccentTones]); both are read synchronously for the first frame, a change recolours at once.
 * - **Start-up (7.11).** Until the database is open only the window background shows; a logout or wipe that could not be
 *   finished shows "Erneut versuchen" ([NcPlatform.retryTeardown]); a start-up that threw (the local data could not be
 *   opened) shows an error with "Erneut versuchen" ([NcApplication.startPlatform]); while the process restarts nothing is
 *   drawn. The app shows once the account is read too ([AppPlatform.accountLoaded]), so a logged-in user never sees the
 *   server entry; a failing account stream shows the error screen. All of it is [StartupGate], shared with
 *   `ExternalEventActivity`.
 * - **State.** One [AppViewModel] holds the controller and all screen models (rotation keeps them).
 * - **Lifecycle (9.2).** `ON_START` asks for a sync if one is due (7.9) and lets a kept series change ask its question;
 *   `ON_RESUME` delivers due reminders, reads the permissions and the clock again (8.5, ER-07, AN-13); `ON_STOP` (not for a
 *   rotation) ends a selection by the background rule.
 * - **Notification tap (ER-04) and widget tap (WI-04).** `OPEN_OCCURRENCE` in [onCreate] (not again after a rotation) and
 *   [onNewIntent] opens the detail of that occurrence, `OPEN_DAY` the day view and `OPEN_MONTH` the month view of the widgets
 *   (not for an intent restored from the recent apps list); the contract is `WidgetTarget`.
 * - **Login browser (KO-02).** The setup screens open the login page in a Custom Tab ([LocalLoginBrowser]).
 * - **Import (IM-05).** The drawer entry opens the system file picker (`text/calendar`, any file as fallback); the picked
 *   file goes to [onImportPicked] and the import screen.
 */
class MainActivity : ComponentActivity() {

    private val themeMode = MutableStateFlow(ThemeMode.SYSTEM)

    // Strong reference: SharedPreferences holds its listeners weakly.
    private val themeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ThemeBootstrap.KEY_THEME_MODE) themeMode.value = ThemeBootstrap.read(this)
    }

    private lateinit var viewModel: AppViewModel

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportPicked(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        themeMode.value = ThemeBootstrap.read(this)
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val dark = isDarkTheme(themeMode.value, systemDark)
        window.setBackgroundDrawable(ColorDrawable(if (dark) AccentPalette.BG_DARK else AccentPalette.BG_LIGHT))
        val barStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        getSharedPreferences(ThemeBootstrap.PREFS_NAME, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(themeListener)

        val app = application as NcApplication
        val platform = NcPlatform.get(this)
        val factory = AppViewModel.Factory(
            platform = app.appPlatform,
            licenseSource = AssetLicenseSource(applicationContext.assets),
            appName = getString(R.string.app_name),
        )
        viewModel = ViewModelProvider(this, factory)[AppViewModel::class.java]
        // After a rotation the intent is the same one: its detail is open already.
        if (savedInstanceState == null) handleIntent(intent)

        // The wallpaper tones are read once; the setting and the cached server colour are followed in the composition (DA-07).
        val wallpaper = SystemAccent.read(this)
        val loginBrowser = LoginBrowser { url -> platform.customTabs.open(this, url) != CustomTabsLauncher.Outcome.NOT_OPENED }
        setContent {
            val mode by themeMode.collectAsState()
            val currentDark = isDarkTheme(mode, isSystemInDarkTheme())
            val accent by rememberAccentTones(platform.settingsStore.settings, platform.serverAccentColor, wallpaper)
            ApplyWindowTheme(currentDark)
            NcTheme(
                dark = currentDark,
                accentTones = accent,
                barMaterial = rememberBarMaterial(),
            ) {
                StartupGate(platform, app, app.appPlatform) {
                    CompositionLocalProvider(LocalLoginBrowser provides loginBrowser) {
                        AppContent(viewModel.screens, onImportFile = ::openFilePicker)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /**
     * `OPEN_OCCURRENCE` opens the detail of an occurrence (ER-04). The action is harmless even for a foreign sender (it opens only our own
     * UI and reads two extras), but an intent that comes back from the recent apps list is not a new tap on a notification: it is
     * ignored. The extras come from outside and may be unreadable (`BadParcelableException`): then nothing opens.
     */
    @Suppress("DEPRECATION")
    private fun handleIntent(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val extras = runCatching { intent.extras }.getOrNull()
        val target = widgetTargetOf(intent.action) { key -> runCatching { extras?.get(key) }.getOrNull() } ?: return
        viewModel.screens.openTarget(target)
    }

    override fun onStart() {
        super.onStart()
        viewModel.screens.onStarted()
    }

    override fun onResume() {
        super.onResume()
        viewModel.screens.onResumed()
    }

    override fun onStop() {
        viewModel.screens.onStopped(changingConfigurations = isChangingConfigurations)
        super.onStop()
    }

    override fun onDestroy() {
        getSharedPreferences(ThemeBootstrap.PREFS_NAME, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(themeListener)
        super.onDestroy()
    }

    /** ".ics-Datei importieren" in the drawer (IM-05): the system file picker; files without a calendar type are allowed too. */
    private fun openFilePicker() {
        pickFile.launch(arrayOf(CALENDAR_MIME_TYPE, ANY_MIME_TYPE))
    }

    /** The file the user picked for the import (IM-05): read in the background, then the import screen opens (IM-01). */
    private fun onImportPicked(uri: Uri) {
        viewModel.screens.imports.openFile(applicationContext.contentResolver, uri)
    }

    private companion object {
        const val CALENDAR_MIME_TYPE = "text/calendar"
        const val ANY_MIME_TYPE = "*/*"
    }
}

/**
 * The screen for the start-up state (7.11) around [content]: [content] shows when the database is open and the account is read,
 * the window background while the start runs, the problem screens for a half finished teardown or a failed start. Shared by the
 * activities of the app, so a call from another app waits for the same state as the app.
 */
@Composable
internal fun StartupGate(nc: NcPlatform, app: NcApplication, appPlatform: AppPlatform, content: @Composable () -> Unit) {
    val startup by nc.startupState.collectAsState()
    val startFailed by app.startFailed.collectAsState()
    val accountLoaded by appPlatform.accountLoaded.collectAsState()
    val accountFailed by appPlatform.accountFailed.collectAsState()
    when (startupScreen(startup, startFailed, accountLoaded, accountFailed)) {
        StartupScreen.APP -> content()
        StartupScreen.TEARDOWN_INCOMPLETE -> StartProblemScreen(
            title = stringResource(R.string.start_teardown_title),
            text = stringResource(R.string.start_teardown_text),
            retry = stringResource(R.string.start_teardown_retry),
            onRetry = { nc.retryTeardown() },
        )
        StartupScreen.START_FAILED -> StartProblemScreen(
            title = null,
            text = stringResource(R.string.start_failed_text),
            retry = stringResource(R.string.start_failed_retry),
            onRetry = { app.startPlatform() },
        )
        StartupScreen.UNSUPPORTED_VERSION -> StartProblemScreen(
            title = stringResource(R.string.start_newer_version_title),
            text = stringResource(R.string.start_newer_version_text),
            retry = null,
            onRetry = null,
        )
        StartupScreen.LOADING, StartupScreen.NOTHING -> Box(Modifier.fillMaxSize().background(NcTheme.colors.bg))
    }
}

/**
 * The start-up cannot go on (7.11): a logout or remote wipe stopped half way (its local data must be removed before
 * anything else runs), or the local calendar data could not be opened. [title] is optional, [text] says what happened;
 * the button runs [onRetry] (the start-up again, which finishes a pending teardown first). While it runs the button is
 * disabled; a failing attempt leaves the screen as it is. Without [retry] and [onRetry] there is no button (a newer data
 * version on the device: only installing the current version helps).
 */
@Composable
private fun StartProblemScreen(title: String?, text: String, retry: String?, onRetry: (suspend () -> Unit)?) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val colors = NcTheme.colors
    Column(
        modifier = Modifier.fillMaxSize().background(colors.bg).safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start,
    ) {
        if (title != null) {
            Text(
                text = title,
                style = NcTheme.type.title,
                color = colors.label,
                modifier = Modifier.padding(bottom = 12.dp).semantics { heading() },
            )
        }
        Text(
            text = text,
            style = if (title == null) NcTheme.type.title else NcTheme.type.body,
            color = if (title == null) colors.label else colors.label2,
            modifier = Modifier.padding(bottom = 24.dp),
        )
        if (retry != null && onRetry != null) {
            NcButton(
                text = retry,
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            onRetry()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Still not possible: the screen stays and the button can be tapped again.
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }
    }
}
