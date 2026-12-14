package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.setup.PermissionsScreen
import de.lulurobb.nckalender.ui.setup.PermissionsModel
import de.lulurobb.nckalender.ui.setup.PermissionsUiState
import de.lulurobb.nckalender.ui.setup.SetupModel
import de.lulurobb.nckalender.ui.setup.SetupRoute
import de.lulurobb.nckalender.ui.setup.SetupScreenContent
import de.lulurobb.nckalender.ui.theme.NcTheme
import java.time.Instant

/**
 * The scenarios of the setup flow, the re-login and the permission page (AP-21, 9.10). Each state scenario sets a
 * [FakeAppPlatform] and draws what the setup screens draw for it; `setup-flow` runs the whole flow with `AppRoot` and
 * the app controller (the buttons on top stand in for the browser: they confirm the login or let the server fail). The
 * ids are `adb shell am start -n de.lulurobb.nckalender/.ui.gallery.GalleryActivity -e scenario <id>`.
 */
internal object SetupScenarios {

    private const val SERVER = "https://${FakeData.SERVER_HOST}"
    private const val GROUP = "Einrichtung"

    private val rejectedAccount = FakeData.account.copy(state = AccountState.AUTH_INVALID)

    private fun errorId(error: SetupError, suffix: String = "") = "setup-error-" + error.name.lowercase().replace('_', '-') + suffix

    val all: List<Scenario> = buildList {
        add(Scenario("setup-entry", GROUP, "Server eingeben: leer") { StateScenario(SetupView.EnterServer("", null, relogin = false)) })
        SetupError.entries.forEach { error ->
            add(Scenario(errorId(error), GROUP, "Server eingeben: Fehler ${error.name}") {
                StateScenario(SetupView.EnterServer(SERVER_INPUT, error, relogin = false))
            })
        }
        add(Scenario(errorId(SetupError.LOGIN_ANSWER_LOST, "-device"), GROUP, "Fehler LOGIN_ANSWER_LOST mit Hinweis Geräte-Eintrag") {
            StateScenario(SetupView.EnterServer(SERVER, SetupError.LOGIN_ANSWER_LOST, relogin = false)) { deviceEntryMayRemain.value = true }
        })
        add(Scenario(errorId(SetupError.LOCAL_STORAGE_FAILED, "-device"), GROUP, "Fehler LOCAL_STORAGE_FAILED mit Hinweis Geräte-Eintrag") {
            StateScenario(SetupView.EnterServer(SERVER, SetupError.LOCAL_STORAGE_FAILED, relogin = false)) { deviceEntryMayRemain.value = true }
        })
        add(Scenario("setup-relogin", GROUP, "Erneut anmelden") {
            StateScenario(SetupView.EnterServer(SERVER, null, relogin = true), rejectedAccount)
        })
        add(Scenario("setup-relogin-error-unreachable", GROUP, "Erneut anmelden: Server nicht erreichbar") {
            StateScenario(SetupView.EnterServer(SERVER, SetupError.UNREACHABLE, relogin = true), rejectedAccount)
        })
        add(Scenario("setup-relogin-error-host-changed", GROUP, "Erneut anmelden: Adresse hat sich geändert") {
            StateScenario(SetupView.EnterServer(SERVER, SetupError.HOST_CHANGED, relogin = true), rejectedAccount)
        })
        add(Scenario("setup-relogin-error-other-account", GROUP, "Erneut anmelden: anderes Konto") {
            StateScenario(SetupView.EnterServer(SERVER, SetupError.OTHER_ACCOUNT, relogin = true), rejectedAccount)
        })
        add(Scenario("setup-add-mode", GROUP, "Konto hinzufügen: Zurück zu <Name> und Browser-Hinweis") {
            StateScenario(SetupView.EnterServer("", null, relogin = false)) { returnToAccount.value = FakeData.accountItems.first() }
        })
        add(Scenario("setup-add-mode-exists", GROUP, "Konto hinzufügen: Konto bereits vorhanden") {
            StateScenario(SetupView.EnterServer(SERVER_INPUT, SetupError.ACCOUNT_EXISTS, relogin = false)) {
                returnToAccount.value = FakeData.accountItems.first()
            }
        })
        add(Scenario("setup-checking", GROUP, "Server wird geprüft") { StateScenario(SetupView.CheckingServer) })
        add(Scenario("setup-waiting", GROUP, "Warten auf den Browser") { StateScenario(waiting(unreachable = false)) })
        add(Scenario("setup-waiting-unreachable", GROUP, "Warten: Server nicht erreichbar") { StateScenario(waiting(unreachable = true)) })
        add(Scenario("setup-relogin-waiting", GROUP, "Erneut anmelden: Warten auf den Browser") {
            StateScenario(waiting(unreachable = false, relogin = true), rejectedAccount)
        })
        add(Scenario("setup-discovering", GROUP, "Konto wird eingerichtet") { StateScenario(SetupView.Discovering) })
        add(Scenario("setup-notice-wipe", GROUP, "Hinweis nach Remote-Wipe") {
            StateScenario(SetupView.EnterServer("", null, relogin = false)) { settings.value = AppSettings(wipeNoticePending = true) }
        })
        add(Scenario("setup-notice-revoke", GROUP, "Hinweis nach nicht widerrufenem App-Passwort") {
            StateScenario(SetupView.EnterServer("", null, relogin = false)) { settings.value = AppSettings(revokeFailedNoticePending = true) }
        })
        add(Scenario("setup-notice-device-entry", GROUP, "Hinweis: Geräte-Eintrag kann bleiben") {
            StateScenario(SetupView.EnterServer(SERVER, SetupError.LOGIN_ANSWER_LOST, relogin = false)) { deviceEntryMayRemain.value = true }
        })
        add(Scenario("setup-permissions-missing", GROUP, "Fast geschafft: nichts erlaubt") {
            PermissionsScenario(PermissionsUiState(notificationsAllowed = false, exactAlarmsAllowed = false, userName = FakeData.account.displayName))
        })
        add(Scenario("setup-permissions-partial", GROUP, "Fast geschafft: Benachrichtigungen fehlen") {
            PermissionsScenario(PermissionsUiState(notificationsAllowed = false, exactAlarmsAllowed = true, userName = FakeData.account.displayName))
        })
        add(Scenario("setup-permissions-allowed", GROUP, "Fast geschafft: alles erlaubt") {
            PermissionsScenario(PermissionsUiState(notificationsAllowed = true, exactAlarmsAllowed = true, userName = FakeData.account.displayName))
        })
        add(Scenario("setup-flow", GROUP, "Ablauf mit AppRoot: Eingabe, Warten, Berechtigungen, Hauptansicht") { FlowScenario(relogin = false) })
        add(Scenario("setup-flow-add", GROUP, "Ablauf eines weiteren Kontos mit AppRoot (Zurück: bricht ab, Berechtigungen nur wenn nötig)") {
            FlowScenario(relogin = false, add = true)
        })
        add(Scenario("setup-flow-relogin", GROUP, "Ablauf einer erneuten Anmeldung mit AppRoot (Zurück: Hauptansicht)") { FlowScenario(relogin = true) })
    }

    private const val SERVER_INPUT = "cloud.example.org"

    private fun waiting(unreachable: Boolean, relogin: Boolean = false) = SetupView.WaitingForBrowser(
        loginUrl = FakeAppPlatform.DEMO_LOGIN_URL,
        expiresAt = Instant.parse("2026-12-09T09:40:00Z"),
        relogin = relogin,
        serverUnreachable = unreachable,
    )

    @Composable
    private fun StateScenario(view: SetupView, account: AccountView? = null, configure: FakeAppPlatform.() -> Unit = {}) {
        val scope = rememberCoroutineScope()
        val model = remember {
            val platform = FakeAppPlatform().apply {
                this.account.value = account
                setup.value = view
                configure()
            }
            SetupModel(platform, scope)
        }
        val state by model.state.collectAsState()
        SetupScreenContent(state, model, onCancel = {})
    }

    @Composable
    private fun PermissionsScenario(state: PermissionsUiState) {
        PermissionsScreen(state, onOpenNotifications = {}, onOpenExactAlarms = {}, onContinue = {})
    }

    /**
     * The whole flow on a fake platform. The first setup starts without an account, the re-login with a rejected one and
     * starts the re-login. The strip on top stands in for the browser and the server.
     */
    @Composable
    private fun FlowScenario(relogin: Boolean, add: Boolean = false) {
        val scope = rememberCoroutineScope()
        val parts = remember {
            val platform = FakeAppPlatform().apply {
                if (relogin) {
                    account.value = rejectedAccount
                    startRelogin()
                } else if (add) {
                    accounts.value = FakeData.accountItems
                    returnToAccount.value = FakeData.accountItems.first()
                    setup.value = SetupView.EnterServer("", null, relogin = false)
                } else {
                    setup.value = SetupView.EnterServer("", null, relogin = false)
                }
            }
            val controller = AppController(platform, scope)
            Triple(platform, controller, SetupModel(platform, scope) to PermissionsModel(platform, scope))
        }
        val (platform, controller, models) = parts
        val (setupModel, permissionsModel) = models
        Box(Modifier.fillMaxSize()) {
            AppRoot(controller) { route ->
                when (route) {
                    is AppRoute.Setup -> SetupRoute(
                        step = route.step,
                        model = setupModel,
                        permissionsModel = permissionsModel,
                        onCancel = { controller.onBack() },
                        onFinishPermissions = controller::finishPermissions,
                    )
                    else -> Box(Modifier.fillMaxSize().background(NcTheme.colors.bg), contentAlignment = Alignment.Center) {
                        Text("Hauptansicht", style = NcTheme.type.title, color = NcTheme.colors.label)
                    }
                }
            }
            Column(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.End,
            ) {
                NcButton(
                    "Demo: Anmeldung bestätigen",
                    {
                        val view = if (relogin) rejectedAccount.copy(state = AccountState.ACTIVE) else FakeData.account
                        // A second account skips the permission step when nothing is missing (KO-08); the first one shows it.
                        platform.permissions.value = platform.permissions.value.copy(notificationsAllowed = add)
                        platform.returnToAccount.value = null
                        platform.completeLogin(view)
                    },
                    style = NcButtonStyle.Outlined,
                    small = true,
                )
                NcButton(
                    "Demo: Server nicht erreichbar",
                    { (platform.setup.value as? SetupView.WaitingForBrowser)?.let { platform.setup.value = it.copy(serverUnreachable = true) } },
                    style = NcButtonStyle.Outlined,
                    small = true,
                )
                NcButton(
                    "Demo: Fehler Anmeldung verloren",
                    { platform.failLogin(SetupError.LOGIN_ANSWER_LOST, deviceEntryMayRemain = true) },
                    style = NcButtonStyle.Outlined,
                    small = true,
                )
            }
        }
    }
}
