package de.lulurobb.nckalender.ui.map

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import de.lulurobb.nckalender.ui.setup.findActivity
import de.lulurobb.nckalender.ui.setup.rememberLoginBrowser
import de.lulurobb.nckalender.ui.setup.settingsNextAfterRequest
import de.lulurobb.nckalender.ui.setup.startQuietly

/**
 * The route of the map screen "Ort wählen" (TE-03): connects [LocationPickerScreen] with [model] and the map view. "Übernehmen" calls
 * [onApply] with the address at the pin (it replaces the location text of the form), [onBack] leaves the text as it was.
 *
 * "Mein Standort" asks for the precise and the approximate location permission together when neither is granted; the answer
 * goes to the model, which tells the user what to do after a refusal. The settings buttons open the app details (permission
 * refused for good) or the location settings of the system (location switched off). A device without the map library shows no map but
 * keeps the search ([mapAvailable] false when `prepareMap` answers null). A tap on the attribution opens the copyright page of the
 * map data in the browser (the app's browser helper, https only). A tap on the map takes the focus (and so the keyboard) from the
 * search field. [onBack] and [onApply] are read at the time of the tap, so a changed lambda is used at once.
 */
@Composable
fun LocationPickerRoute(
    model: LocationPickerModel,
    onBack: () -> Unit,
    onApply: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val browser = rememberLoginBrowser()
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnApply by rememberUpdatedState(onApply)
    // Prepares the library once on the main thread; null means no map on this device.
    val style = remember(model) { model.mapStyle() }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = result.values.any { it }
        val activity = context.findActivity()
        val rationale = LOCATION_PERMISSIONS.any { activity?.shouldShowRequestPermissionRationale(it) == true }
        // The same rule as the notification permission: a refusal without rationale means the dialog will not show again.
        model.onLocationPermission(granted, askAgainPossible = !settingsNextAfterRequest(granted, rationale))
    }

    val actions = remember(model, launcher, context, browser) {
        LocationPickerActions(
            onBack = { currentOnBack() },
            onQuery = model::onQuery,
            onClear = model::clearQuery,
            onSubmit = model::submitSearch,
            onChooseHit = model::chooseHit,
            onLocate = {
                if (context.hasLocationPermission()) model.locate() else launcher.launch(LOCATION_PERMISSIONS)
            },
            onApply = { model.applyText()?.let { currentOnApply(it) } },
            onRetryMap = model::retryMap,
            onDismissMessage = model::dismissMessage,
            onOpenAppSettings = {
                context.startQuietly(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            },
            onOpenLocationSettings = { context.startQuietly(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
            onOpenAttribution = { browser.open(COPYRIGHT_URL) },
        )
    }

    LocationPickerScreen(
        state = state,
        actions = actions,
        mapAvailable = style != null,
        modifier = modifier,
        map = { mapModifier ->
            if (style != null) {
                MapLibreMap(
                    styleUrl = style,
                    // A map that is made while the first move is waiting starts right there.
                    camera = state.move?.camera ?: state.camera,
                    move = state.move,
                    onCameraIdle = model::onCameraIdle,
                    onUserMoveStart = model::onUserMoveStart,
                    onAttached = model::onMapAttached,
                    onMoveDone = model::onMoveDone,
                    onFailed = model::onMapFailed,
                    onTap = {
                        focus.clearFocus()
                        model.onMapTap()
                    },
                    modifier = mapModifier,
                )
            }
        },
    )
}

/** The copyright page of OpenStreetMap, which the attribution of the map data points to (ODbL). */
private const val COPYRIGHT_URL = "https://www.openstreetmap.org/copyright"

private val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

private fun Context.hasLocationPermission(): Boolean =
    LOCATION_PERMISSIONS.any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
