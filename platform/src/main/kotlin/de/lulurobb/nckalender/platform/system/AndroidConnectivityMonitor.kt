package de.lulurobb.nckalender.platform.system

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import de.lulurobb.nckalender.core.sync.ConnectivityMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * [ConnectivityMonitor] on the default network of the system (SY-05, SY-09). Online means the default network can carry
 * Internet traffic (`NET_CAPABILITY_INTERNET`). The "validated" flag is deliberately not required: a Nextcloud in the
 * home network is reachable on a Wi-Fi that has no Internet and so never gets validated.
 *
 * Note for the sync worker (AP-18): WorkManager's `CONNECTED` constraint needs a validated network, so it never runs
 * on such a home-network Wi-Fi. The worker must not depend on that constraint (or must use no network constraint and
 * let the request fail); [online] here is the better signal for the UI.
 *
 * The callback is registered once and lives as long as the process (the monitor is created once by `NcPlatform`).
 * Needs `ACCESS_NETWORK_STATE`, which the app manifest declares.
 *
 * If the system refuses the registration the state stays at its initial value; a wrong "online" only costs a failed
 * request, a wrong "offline" would stop the sync, so the fallback is online.
 */
// Lint only sees this library manifest, which declares no permissions on purpose; ACCESS_NETWORK_STATE is declared in
// the app manifest, so the MissingPermission reports of this class are false positives.
@SuppressLint("MissingPermission")
class AndroidConnectivityMonitor(context: Context) : ConnectivityMonitor {
    private val manager: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)
    private val state = MutableStateFlow(initialState())

    override val online: StateFlow<Boolean> = state.asStateFlow()

    init {
        try {
            manager?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    state.value = manager.getNetworkCapabilities(network).canCarryInternet()
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    state.value = networkCapabilities.canCarryInternet()
                }

                override fun onLost(network: Network) {
                    state.value = false
                }
            })
        } catch (_: RuntimeException) {
            // SecurityException or too many callbacks: keep the initial value (see the class comment).
        }
    }

    private fun initialState(): Boolean {
        val current = manager ?: return true
        return try {
            val network = current.activeNetwork ?: return false
            current.getNetworkCapabilities(network).canCarryInternet()
        } catch (_: RuntimeException) {
            true
        }
    }

    private fun NetworkCapabilities?.canCarryInternet(): Boolean =
        this?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
