package de.lulurobb.nckalender.ui.settings

import de.lulurobb.nckalender.state.AppPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the log out flow is (KO-06). */
sealed interface LogoutState {
    /** Nothing happens. */
    data object Idle : LogoutState

    /** The number of changes that were not uploaded is being counted. */
    data object Counting : LogoutState

    /**
     * The confirmation dialog is due. [pendingChanges] is the number of waiting, conflicting and rejected changes that
     * would be lost (KO-06); null when counting them failed, the dialog then warns without a number.
     */
    data class Confirming(val pendingChanges: Int?) : LogoutState

    /** The platform is tearing the account down. */
    data object LoggingOut : LogoutState

    /** `logout()` failed or ended incomplete; the user can try again (7.11, PROJEKTSTAND 5). */
    data object Failed : LogoutState
}

/**
 * State holder of the log out flow (KO-06, 7.11): [request] counts the changes that would be lost and asks for the
 * confirmation dialog, [confirm] logs out, [cancel] leaves the flow. The platform deletes the account and all local
 * data and restarts the process, so after a successful `logout()` the screen is simply gone. A failing or incomplete
 * `logout()` (an exception, for example `TeardownIncomplete`) ends in [LogoutState.Failed] with a retry, never in a
 * crash. The platform call runs non-cancellable: the route changes to the setup as soon as the account is gone and
 * the composition scope that started it may end, but the teardown must not stop half way.
 */
class LogoutModel(private val platform: AppPlatform, private val scope: CoroutineScope) {

    private val mutableState = MutableStateFlow<LogoutState>(LogoutState.Idle)
    val state: StateFlow<LogoutState> = mutableState.asStateFlow()

    /** The "Abmelden" button: counts the changes, then the state becomes [LogoutState.Confirming]. */
    fun request() {
        val from = mutableState.value
        if (from != LogoutState.Idle && from != LogoutState.Failed) return
        if (!mutableState.compareAndSet(from, LogoutState.Counting)) return
        scope.launch {
            val pending = try {
                platform.pendingChangesForLogout()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            // A cancel during counting wins.
            mutableState.compareAndSet(LogoutState.Counting, LogoutState.Confirming(pending))
        }
    }

    /** "Abmelden" in the dialog, or "Erneut versuchen" after a failure. */
    fun confirm() {
        val from = mutableState.value
        if (from !is LogoutState.Confirming && from != LogoutState.Failed) return
        if (!mutableState.compareAndSet(from, LogoutState.LoggingOut)) return
        scope.launch {
            try {
                withContext(NonCancellable) { platform.logout() }
                mutableState.value = LogoutState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.value = LogoutState.Failed
            }
        }
    }

    /** "Abbrechen", back or a tap outside the dialog. Leaves the flow before the teardown started. */
    fun cancel() {
        val from = mutableState.value
        if (from == LogoutState.Counting || from is LogoutState.Confirming) mutableState.compareAndSet(from, LogoutState.Idle)
    }

    /** Hides the failure message. */
    fun dismissFailure() {
        mutableState.compareAndSet(LogoutState.Failed, LogoutState.Idle)
    }
}
