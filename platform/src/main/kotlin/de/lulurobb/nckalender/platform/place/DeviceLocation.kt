package de.lulurobb.nckalender.platform.place

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import de.lulurobb.nckalender.model.place.DeviceFix
import de.lulurobb.nckalender.model.place.GeoPoint
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The position of the device for the button "Mein Standort" of the map in the event form (TE-03), through the platform
 * `LocationManager` (no Google Play services). The position is read only after the user tapped that button, never at the start of
 * the screen and never from an old fix (no "last known" position). One position per call, never continuous updates, nothing is stored or sent
 * anywhere: the caller shows it on the map and may ask Nominatim for the address of the point the user confirms.
 *
 * The permission is asked by the screen. Every call checks it again and treats a `SecurityException` (the user revoked it
 * meanwhile) as "no permission". The position is [DeviceFix.Found.approximate] when only the approximate permission is granted.
 */
class DeviceLocation(context: Context) {

    private val context: Context = context.applicationContext ?: context

    /** True when the precise or the approximate location permission is granted. */
    fun hasPermission(): Boolean = hasPrecise() || hasApproximate()

    private fun hasPrecise(): Boolean = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun hasApproximate(): Boolean = granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun granted(permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun manager(): LocationManager? = context.getSystemService(LocationManager::class.java)

    /**
     * Asks for one fresh position and waits at most [timeoutMillis] (cancelling the caller cancels the request).
     * [DeviceFix.NoPermission] without permission, [DeviceFix.LocationOff] when location is switched off in the system,
     * [DeviceFix.Unavailable] when no provider is on or no position came in time.
     */
    suspend fun current(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS): DeviceFix {
        if (!hasPermission()) return DeviceFix.NoPermission
        val manager = manager() ?: return DeviceFix.Unavailable
        if (!manager.isLocationEnabled) return DeviceFix.LocationOff
        val precise = hasPrecise()
        val provider = chooseProvider(precise, manager.getProviders(true).toSet()) ?: return DeviceFix.Unavailable
        val location = try {
            withTimeoutOrNull(timeoutMillis) { request(manager, provider) }
        } catch (_: SecurityException) {
            return DeviceFix.NoPermission
        } ?: return DeviceFix.Unavailable
        return DeviceFix.Found(GeoPoint(location.latitude, location.longitude), approximate = !precise)
    }

    private suspend fun request(manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { continuation ->
            // Explicit check right before the call (also seen by lint). A revoked permission ends as NoPermission via current().
            if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
                context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
            ) {
                continuation.resumeWithException(SecurityException("Location permission is not granted"))
                return@suspendCancellableCoroutine
            }
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            try {
                // The consumer only resumes the coroutine, so it may run on the calling thread of the system.
                manager.getCurrentLocation(provider, signal, DirectExecutor) { location ->
                    if (continuation.isActive) continuation.resume(location)
                }
            } catch (e: SecurityException) {
                continuation.resumeWithException(e)
            }
        }

    private object DirectExecutor : Executor {
        override fun execute(command: Runnable) = command.run()
    }

    companion object {
        /** Longest wait for a fresh position: 15 seconds. */
        const val DEFAULT_TIMEOUT_MILLIS = 15_000L

        /**
         * Which provider to ask, from the [available] (enabled) ones: the fused provider when there is one (it picks
         * the sources and respects the approximate permission), else GPS (only with [precise] permission), else the network
         * provider. Null when none fits.
         */
        fun chooseProvider(precise: Boolean, available: Set<String>): String? = when {
            LocationManager.FUSED_PROVIDER in available -> LocationManager.FUSED_PROVIDER
            precise && LocationManager.GPS_PROVIDER in available -> LocationManager.GPS_PROVIDER
            LocationManager.NETWORK_PROVIDER in available -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
    }
}
