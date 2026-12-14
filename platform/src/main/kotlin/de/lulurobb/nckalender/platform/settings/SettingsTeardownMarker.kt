package de.lulurobb.nckalender.platform.settings

import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.core.account.TeardownMarker
import de.lulurobb.nckalender.core.settings.SettingsService

/**
 * TEMPORARY adapter until the account registry is wired in the platform (AP-31): keeps the behaviour of the
 * single-account version, where the teardown marker is the device setting `teardownPending` and a remote wipe is told
 * apart by `wipeNoticePending` (KO-06, 7.11). Marker and wipe notice are written in one update, as before.
 *
 * Replaced by `RegistryTeardownMarker`; then this class is deleted.
 */
internal class SettingsTeardownMarker(private val settings: SettingsService) : TeardownMarker {
    override suspend fun pendingKind(): TeardownKind? {
        val current = settings.settings.value
        if (!current.teardownPending) return null
        return if (current.wipeNoticePending) TeardownKind.REMOTE_WIPE else TeardownKind.LOGOUT
    }

    override suspend fun mark(kind: TeardownKind) {
        settings.update { it.copy(teardownPending = true, wipeNoticePending = it.wipeNoticePending || kind == TeardownKind.REMOTE_WIPE) }
    }

    override suspend fun complete() {
        settings.setTeardownPending(false)
    }
}
