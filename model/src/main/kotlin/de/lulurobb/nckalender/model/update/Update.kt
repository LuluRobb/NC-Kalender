package de.lulurobb.nckalender.model.update

import java.time.Instant

/** Why an update check or installation failed (UP-05). */
enum class UpdateFailure {
    OFFLINE,
    NO_RELEASE,
    NO_APK,
    DOWNLOAD,
    NOT_NEWER,
    WRONG_PACKAGE,
    SIGNATURE_MISMATCH,
    INSTALL_FAILED,
    CANCELLED,
}

/** State of the update check and installation (UP-01 to UP-05). */
sealed interface UpdateState {
    data object NotConfigured : UpdateState
    data class Idle(val lastCheckAt: Instant?) : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val checkedAt: Instant) : UpdateState
    data class Available(val version: String, val sizeBytes: Long?) : UpdateState
    data class Downloading(val version: String, val progress: Float) : UpdateState

    /** UP-03. */
    data class NeedsInstallPermission(val version: String) : UpdateState
    data class Installing(val version: String) : UpdateState

    /** UP-05. */
    data class Failed(val reason: UpdateFailure) : UpdateState
}
