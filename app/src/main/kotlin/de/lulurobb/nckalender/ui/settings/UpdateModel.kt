package de.lulurobb.nckalender.ui.settings

import androidx.lifecycle.SavedStateHandle
import de.lulurobb.nckalender.model.update.UpdateFailure
import de.lulurobb.nckalender.model.update.UpdateState
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.ui.common.AppLocale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import kotlin.math.roundToInt

/** What the updates page shows (UP-01 to UP-05, 10.3). */
data class UpdateScreenState(
    val installedVersion: String,
    val update: UpdateState,
    /**
     * When the last check ended, if known (UP-01); only [UpdateState.Idle] and [UpdateState.UpToDate] know it. The
     * screen says "Heute" or "Gestern" while it draws, see [dayTimeText].
     */
    val lastCheckAt: Instant? = null,
) {

    /** "Nach Updates suchen" can start a check: not while the check is not set up, or a check, download or install runs. */
    val canCheck: Boolean
        get() = when (update) {
            is UpdateState.Idle, is UpdateState.UpToDate, is UpdateState.Available,
            is UpdateState.NeedsInstallPermission, is UpdateState.Failed,
            -> true
            UpdateState.NotConfigured, UpdateState.Checking, is UpdateState.Downloading, is UpdateState.Installing -> false
        }

    /** "Aktualisieren" can start the download (UP-02). */
    val canInstall: Boolean get() = update is UpdateState.Available

    /** A check, download or installation is going on. */
    val busy: Boolean
        get() = update is UpdateState.Checking || update is UpdateState.Downloading || update is UpdateState.Installing

    /** The version that is on offer or on its way, null in the states without one. */
    val offeredVersion: String?
        get() = when (val state = update) {
            is UpdateState.Available -> state.version
            is UpdateState.Downloading -> state.version
            is UpdateState.NeedsInstallPermission -> state.version
            is UpdateState.Installing -> state.version
            else -> null
        }
}

/**
 * State holder of the updates page (Einstellungen > Updates, UP-01 to UP-05, 10.3): shows the [UpdateState] of the
 * platform and starts its actions. The permission step (UP-03): in [UpdateState.NeedsInstallPermission] the page opens
 * the system setting "Unbekannte Apps installieren" through [openInstallPermission]; when the user comes back
 * ([onResumed]) the model asks the platform to start the update again, which re-checks the permission and goes on
 * with the download, or stays in the same state when it was not granted. The wait for the permission is kept in
 * [savedState], so it survives the death of the process while the system screen is open; it is dropped when the
 * system screen could not be opened.
 */
class UpdateModel(
    private val platform: AppPlatform,
    scope: CoroutineScope,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) {

    val state: StateFlow<UpdateScreenState> = platform.update
        .map { screenState(it) }
        .stateIn(scope, SharingStarted.Eagerly, screenState(platform.update.value))

    private fun screenState(update: UpdateState): UpdateScreenState {
        val checked = when (update) {
            is UpdateState.Idle -> update.lastCheckAt
            is UpdateState.UpToDate -> update.checkedAt
            else -> null
        }
        return UpdateScreenState(platform.versionName, update, checked)
    }

    private var awaitingPermission: Boolean
        get() = savedState.get<Boolean>(KEY_AWAITING_PERMISSION) == true
        set(value) {
            savedState[KEY_AWAITING_PERMISSION] = value
        }

    /** "Nach Updates suchen" (UP-01). Does nothing while it cannot start (see [UpdateScreenState.canCheck]). */
    fun check() {
        if (state.value.canCheck) platform.checkForUpdate()
    }

    /** "Aktualisieren" (UP-02): download and install the offered version. */
    fun install() {
        if (state.value.canInstall) platform.startUpdate()
    }

    /**
     * "Einstellung öffnen" (UP-03): remembers that the user went to the system setting and calls [open], which starts the
     * system screen and tells whether it could. When it could not (or threw), nothing is awaited. Only in
     * [UpdateState.NeedsInstallPermission].
     */
    fun openInstallPermission(open: () -> Boolean) {
        if (state.value.update !is UpdateState.NeedsInstallPermission) return
        awaitingPermission = true
        var opened = false
        try {
            opened = open()
        } finally {
            if (!opened) awaitingPermission = false
        }
    }

    /** The screen is in the foreground again (`ON_RESUME`): after the permission step the update goes on (UP-03). */
    fun onResumed() {
        if (!awaitingPermission) return
        awaitingPermission = false
        if (state.value.update is UpdateState.NeedsInstallPermission) platform.startUpdate()
    }
}

private const val KEY_AWAITING_PERMISSION = "update-awaiting-install-permission"

/** True when the failure is a normal outcome (no connection, nothing to install, cancelled) and not a defect: it is shown calmly (UP-05). */
val UpdateFailure.isCalm: Boolean
    get() = when (this) {
        UpdateFailure.OFFLINE, UpdateFailure.NO_RELEASE, UpdateFailure.NOT_NEWER, UpdateFailure.CANCELLED -> true
        UpdateFailure.NO_APK, UpdateFailure.DOWNLOAD, UpdateFailure.WRONG_PACKAGE,
        UpdateFailure.SIGNATURE_MISMATCH, UpdateFailure.INSTALL_FAILED,
        -> false
    }

/** The download progress as a whole percent between 0 and 100. */
fun progressPercent(progress: Float): Int = (progress.coerceIn(0f, 1f) * 100f).roundToInt()

/** A size for the "Download" line: bytes below 1 MB in KB, else MB with one decimal (decimal comma in German, point in English). */
data class SizeText(val value: String, val megabytes: Boolean)

fun sizeText(bytes: Long): SizeText {
    val kb = 1024.0
    val mb = kb * 1024.0
    return if (bytes < mb) {
        SizeText(String.format(AppLocale.current(), "%d", maxOf(1L, Math.round(bytes / kb))), megabytes = false)
    } else {
        SizeText(String.format(AppLocale.current(), "%.1f", bytes / mb), megabytes = true)
    }
}
