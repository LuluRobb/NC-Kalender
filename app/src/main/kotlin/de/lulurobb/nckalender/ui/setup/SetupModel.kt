package de.lulurobb.nckalender.ui.setup

import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.ui.settings.shownName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the setup screens show for one step of the flow (KO-02 to KO-05, 7.2). */
sealed interface SetupScreen {

    /**
     * The server entry. [relogin] is true while the account is rejected (KO-04): the address is then the stored one,
     * shown but not editable. [error] is the last failure, [addressConfirmation] marks the one that only asks to
     * confirm the prefilled address (a redirect to another host, KO-02).
     */
    data class Entry(val address: String, val relogin: Boolean, val error: SetupError?) : SetupScreen {
        val addressConfirmation: Boolean get() = error?.isAddressConfirmation(relogin) == true

        /**
         * "Im Browser anmelden" is offered. Not at a re-login whose server moved to another host (KO-04): logging in
         * there would mix two servers, so the user first logs out and "Später" is the only way on.
         */
        val loginOffered: Boolean get() = !(relogin && error == SetupError.HOST_CHANGED)

        /** The address is a server address and stays out of [toString] like it does in the account record (SE-02). */
        override fun toString(): String = "Entry(relogin=$relogin, error=$error)"
    }

    /** The address is checked (status.php, login start). */
    data class Checking(val relogin: Boolean) : SetupScreen

    /** The browser login runs; [serverUnreachable] says that the last polls found no connection (KO-05). */
    data class Waiting(val relogin: Boolean, val serverUnreachable: Boolean) : SetupScreen

    /** The login was approved and the account is set up. */
    data class Discovering(val relogin: Boolean) : SetupScreen
}

/** True while system back must do nothing: the short discovery step has no cancel (the account is being set up). */
val SetupScreen.blocksBack: Boolean get() = this is SetupScreen.Discovering

/**
 * Everything the setup screens draw. [pendingBrowserUrl] is a login address that waits to be opened in the browser
 * (taken with [SetupModel.takeBrowserUrl]). [browserFailed] says that the last try to open it found no browser. [returnToName] is
 * the name of the account the add mode leads back to (KO-08): set while an account is being added, then the server entry shows
 * "Zurück zu <Name>" and the hint about the browser session; it is a name and stays out of [toString] (SE-02).
 */
data class SetupUiState(
    val screen: SetupScreen,
    val notices: List<SetupNotice>,
    val deviceEntryMayRemain: Boolean,
    val pendingBrowserUrl: String?,
    val browserFailed: Boolean,
    internal val view: SetupView,
    internal val typedAddress: String,
    internal val relogin: Boolean,
    val returnToName: String? = null,
    /** The address the shown error was raised for; the error disappears while the field text differs from it. */
    internal val errorAddress: String? = null,
) {
    /** Keeps the server address and the login address out of logs (SE-02). */
    override fun toString(): String = "SetupUiState(screen=$screen, notices=$notices, deviceEntryMayRemain=$deviceEntryMayRemain)"
}

/**
 * State holder of the setup and re-login screens (9.1, KO-02 to KO-05, 7.2, 7.11). It follows [AppPlatform.setup] and
 * adds what the screens need on top:
 * - the address the user typed: it is replaced by the prefill of the platform when the entry opens and after an error
 *   (a redirect brings the final address, KO-02), and kept while the user edits it;
 * - the one-time hints: a remote wipe and a failed revoke at log out (the settings flags `wipeNoticePending` and
 *   `revokeFailedNoticePending`). They are latched when first seen, so they stay visible while the screen is open, and
 *   [noticesShown] clears the flags in the settings, so the next start does not show them again;
 * - the one-shot "open the browser" event, kept as [SetupUiState.pendingBrowserUrl] until the screen takes it (also
 *   across a rotation, and while the app is not visible);
 * - the lifecycle calls that start and stop the polling (7.2 step 6).
 *
 * In the add mode (KO-08, [AppPlatform.returnToAccount] set) the screen shows the way back; the notices wait for the dialog of the app.
 *
 * A re-login (KO-04) always uses the stored address: [submit] passes the prefill of the platform and the screen does not
 * offer an input. Leaving the flow (back, "Abbrechen") is [de.lulurobb.nckalender.state.AppController.onBack], because
 * the app controller also has to return a re-login to the main view (9.2). The scope must outlive the screen.
 */
class SetupModel(private val platform: AppPlatform, scope: CoroutineScope) {

    private val mutableState = MutableStateFlow(initialState())

    val state: StateFlow<SetupUiState> = mutableState.asStateFlow()

    init {
        scope.launch { platform.setup.collect { view -> mutableState.update { it.withView(view) } } }
        scope.launch { platform.deviceEntryMayRemain.collect { flag -> mutableState.update { it.copy(deviceEntryMayRemain = flag) } } }
        scope.launch { platform.openBrowser.collect { url -> mutableState.update { it.copy(pendingBrowserUrl = url, browserFailed = false) } } }
        scope.launch { platform.returnToAccount.collect { item -> mutableState.update { it.copy(returnToName = item?.shownName()) } } }
        scope.launch {
            platform.settings.collect { settings ->
                mutableState.update { it.withNotices(settings.wipeNoticePending, settings.revokeFailedNoticePending) }
            }
        }
    }

    private fun initialState(): SetupUiState {
        val view = platform.setup.value
        val settings = platform.settings.value
        val base = SetupUiState(
            screen = SetupScreen.Entry("", relogin = false, error = null),
            notices = emptyList(),
            deviceEntryMayRemain = platform.deviceEntryMayRemain.value,
            pendingBrowserUrl = null,
            browserFailed = false,
            view = SetupView.Done,
            typedAddress = "",
            relogin = false,
            returnToName = platform.returnToAccount.value?.shownName(),
        )
        return base.withView(view).withNotices(settings.wipeNoticePending, settings.revokeFailedNoticePending)
    }

    // ---- Calls from the screens ----

    /** The user edits the address field (first setup only). */
    fun onAddressChange(text: String) {
        mutableState.update { it.withTypedAddress(text) }
    }

    /** "Im Browser anmelden": the platform checks the address and starts the login. At a re-login the stored address is used. */
    fun submit() {
        val current = mutableState.value
        val address = if (current.relogin) (current.view as? SetupView.EnterServer)?.prefill.orEmpty() else current.typedAddress
        platform.submitServer(address)
    }

    /**
     * Takes the login address that waits to be opened in the browser, or null. Only one caller gets it, so a screen that
     * is composed twice during a transition opens the browser once.
     */
    fun takeBrowserUrl(): String? {
        var taken: String? = null
        mutableState.update {
            taken = it.pendingBrowserUrl
            it.copy(pendingBrowserUrl = null)
        }
        return taken
    }

    /** "Anmeldeseite noch einmal öffnen": the login address of the waiting login goes to the screen again. */
    fun reopenBrowser() {
        mutableState.update { state ->
            val url = (state.view as? SetupView.WaitingForBrowser)?.loginUrl
            if (url == null) state else state.copy(pendingBrowserUrl = url, browserFailed = false)
        }
    }

    /** The screen reports whether it could open the browser; false shows a hint on the waiting screen. */
    fun onBrowserResult(opened: Boolean) {
        mutableState.update { it.copy(browserFailed = !opened) }
    }

    /**
     * The hints are on the screen: clears the settings flags so that the next start does not show them again (7.2,
     * 7.11). The hints stay visible until the flow is done.
     */
    fun noticesShown() {
        val state = mutableState.value
        if (state.notices.isEmpty()) return
        val wipe = SetupNotice.REMOTE_WIPE in state.notices
        val revoke = SetupNotice.REVOKE_FAILED in state.notices
        platform.updateSettings {
            it.copy(
                wipeNoticePending = it.wipeNoticePending && !wipe,
                revokeFailedNoticePending = it.revokeFailedNoticePending && !revoke,
            )
        }
    }

    /** The app is visible: polling goes on (7.2 step 6). */
    fun onForeground() = platform.onSetupForeground()

    /** The app is not visible: polling stops (7.2 step 6). */
    fun onBackground() = platform.onSetupBackground()
}

private fun SetupUiState.withTypedAddress(text: String): SetupUiState {
    val entry = screen as? SetupScreen.Entry ?: return copy(typedAddress = text)
    // The error belongs to the address it was raised for: another text hides it, the same text brings it back.
    val raised = (view as? SetupView.EnterServer)?.error
    val error = if (entry.relogin || errorAddress == null || text == errorAddress) raised else null
    return copy(typedAddress = text, screen = entry.copy(address = if (entry.relogin) entry.address else text, error = error))
}

/** The state after the platform reported [next]. */
private fun SetupUiState.withView(next: SetupView): SetupUiState {
    val previous = view
    val relogin = when (next) {
        is SetupView.EnterServer -> next.relogin
        is SetupView.WaitingForBrowser -> next.relogin
        SetupView.Done -> false
        SetupView.CheckingServer, SetupView.Discovering -> this.relogin
    }
    val typed = when {
        next !is SetupView.EnterServer -> typedAddress
        previous !is SetupView.EnterServer -> next.prefill
        next.error != null -> next.prefill
        // The platform sends a new prefill while the user has not touched the field.
        typedAddress == previous.prefill -> next.prefill
        else -> typedAddress
    }
    val screen = when (next) {
        is SetupView.EnterServer -> SetupScreen.Entry(if (next.relogin) next.prefill else typed, next.relogin, next.error)
        SetupView.CheckingServer -> SetupScreen.Checking(relogin)
        is SetupView.WaitingForBrowser -> SetupScreen.Waiting(next.relogin, next.serverUnreachable)
        SetupView.Discovering -> SetupScreen.Discovering(relogin)
        // No account yet (the route shows the entry): an empty entry. With an account the screen is not shown.
        SetupView.Done -> SetupScreen.Entry(typed, relogin = false, error = null)
    }
    return copy(
        screen = screen,
        view = next,
        typedAddress = typed,
        relogin = relogin,
        errorAddress = if (next is SetupView.EnterServer && next.error != null) next.prefill else null,
        // A finished flow ends the hints; a new one is latched again from the settings flags.
        notices = if (next == SetupView.Done) emptyList() else notices,
    )
}

/** Latches a hint when its settings flag is set; a flag that is cleared does not remove it (it stays while the screen is open). */
private fun SetupUiState.withNotices(wipePending: Boolean, revokeFailedPending: Boolean): SetupUiState {
    // While an account is added (KO-08) there are other accounts: the notices come as the dialog of the app once an account is up (DESIGN 8).
    if (returnToName != null) return this
    var list = notices
    if (wipePending && SetupNotice.REMOTE_WIPE !in list) list = list + SetupNotice.REMOTE_WIPE
    if (revokeFailedPending && SetupNotice.REVOKE_FAILED !in list) list = list + SetupNotice.REVOKE_FAILED
    return if (list == notices) this else copy(notices = list)
}
