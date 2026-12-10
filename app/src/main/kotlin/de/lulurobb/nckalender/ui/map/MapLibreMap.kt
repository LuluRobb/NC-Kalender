package de.lulurobb.nckalender.ui.map

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.lulurobb.nckalender.model.place.GeoBounds
import de.lulurobb.nckalender.model.place.GeoPoint
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdate
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.exceptions.InvalidLatLngBoundsException
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap as NativeMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/**
 * The map of the screen "Ort wählen" (TE-03): a MapLibre [MapView] in texture mode, so it composes like any other view. No
 * logo, attribution button, compass, rotation or tilt (the screen draws its own attribution, SE-03: the style address comes
 * from the platform). [camera] is only the start position; later moves come as [move] orders, one animation each (the order
 * can ask for a jump instead), answered with [onMoveDone]. [onCameraIdle] reports where the map stands, the visible area and
 * whether a gesture of the user moved it; [onUserMoveStart] reports that such a gesture began and [onAttached] that a map view is
 * ready (a new view starts without any idle report).
 *
 * [onFailed] is called when the style cannot be loaded or the view cannot be created at all. A failure that is reported after the
 * style has loaded (a tile that could not be fetched) is ignored: the map keeps working with what it has.
 *
 * The view is created by the view system when the node is attached and destroyed when it is released ([MapHolder]), so a
 * composition that is abandoned never leaves a native map behind. Its lifecycle follows the lifecycle owner of the composition.
 * [styleUrl] must come from `AppPlatform.prepareMap`, which prepares the library first.
 */
@Composable
internal fun MapLibreMap(
    styleUrl: String,
    camera: MapCamera,
    move: CameraMove?,
    onCameraIdle: (MapCamera, GeoBounds?, Boolean) -> Unit,
    onUserMoveStart: () -> Unit,
    onAttached: () -> Unit,
    onMoveDone: (Long) -> Unit,
    onFailed: () -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val idleState = rememberUpdatedState(onCameraIdle)
    val moveStartState = rememberUpdatedState(onUserMoveStart)
    val attachedState = rememberUpdatedState(onAttached)
    val doneState = rememberUpdatedState(onMoveDone)
    val failedState = rememberUpdatedState(onFailed)
    val tapState = rememberUpdatedState(onTap)
    val holder = remember { MapHolder() }
    var nativeMap by remember(holder) { mutableStateOf<NativeMap?>(null) }

    AndroidView(
        factory = { ctx ->
            holder.create(ctx, camera, lifecycle, onFailed = { failedState.value() }) { view ->
                var styleLoaded = false
                view.addOnDidFinishLoadingStyleListener { styleLoaded = true }
                view.addOnDidFailLoadingMapListener { if (!styleLoaded) failedState.value() }
                view.getMapAsync { map ->
                    map.setStyle(Style.Builder().fromUri(styleUrl))
                    // Only a gesture of the user counts as "the user moved the map": animations of the screen and the first idle do not.
                    var byUser = false
                    map.addOnCameraMoveStartedListener { reason ->
                        if (reason == NativeMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                            byUser = true
                            moveStartState.value()
                        }
                    }
                    map.addOnCameraIdleListener {
                        val position = map.cameraPosition
                        val target = position.target
                        val bounds = visibleBounds(map)
                        val moved = byUser
                        byUser = false
                        if (target != null) {
                            idleState.value(MapCamera(GeoPoint(target.latitude, target.longitude), position.zoom), bounds, moved)
                        }
                    }
                    map.addOnMapClickListener {
                        tapState.value()
                        false
                    }
                    nativeMap = map
                }
            }
        },
        modifier = modifier,
        onRelease = { holder.release() },
    )

    // A map that is ready (also a new one after a rotation, which reports no idle for its start position) tells the model.
    LaunchedEffect(nativeMap) {
        if (nativeMap != null) attachedState.value()
    }

    LaunchedEffect(nativeMap, move?.id) {
        val map = nativeMap ?: return@LaunchedEffect
        val order = move ?: return@LaunchedEffect
        val update = cameraUpdate(map, order, (BOUNDS_PADDING_DP * density).toInt())
        if (order.animate) {
            map.animateCamera(
                update,
                MOVE_MILLIS,
                object : NativeMap.CancelableCallback {
                    override fun onFinish() = doneState.value(order.id)

                    override fun onCancel() = doneState.value(order.id)
                },
            )
        } else {
            map.moveCamera(update)
            doneState.value(order.id)
        }
    }
}

/**
 * Owns the [MapView] of one [MapLibreMap]: made in [create] (when the view system attaches the node, so never by a composition
 * that is thrown away), driven by the lifecycle owner, told about low memory, and destroyed in [release].
 */
private class MapHolder : ComponentCallbacks {
    private var view: MapView? = null
    private var lifecycle: Lifecycle? = null
    private var appContext: Context? = null
    private var started = false
    private var resumed = false

    private val observer = LifecycleEventObserver { _, event ->
        val map = view ?: return@LifecycleEventObserver
        when (event) {
            Lifecycle.Event.ON_START -> if (!started) { started = true; map.onStart() }
            Lifecycle.Event.ON_RESUME -> if (!resumed) { resumed = true; map.onResume() }
            Lifecycle.Event.ON_PAUSE -> if (resumed) { resumed = false; map.onPause() }
            Lifecycle.Event.ON_STOP -> if (started) { started = false; map.onStop() }
            else -> Unit
        }
    }

    /** The view with the map; a view that cannot be created (no native library, no GL) is an empty one and reports [onFailed]. */
    fun create(
        context: Context,
        camera: MapCamera,
        lifecycle: Lifecycle,
        onFailed: () -> Unit,
        setUp: (MapView) -> Unit,
    ): FrameLayout {
        val map = try {
            val options = MapLibreMapOptions.createFromAttributes(context)
                .textureMode(true)
                .camera(CameraPosition.Builder().target(LatLng(camera.center.latitude, camera.center.longitude)).zoom(camera.zoom).build())
                .minZoomPreference(MIN_ZOOM)
                .maxZoomPreference(MAX_ZOOM)
                .logoEnabled(false)
                .attributionEnabled(false)
                .compassEnabled(false)
                .rotateGesturesEnabled(false)
                .tiltGesturesEnabled(false)
            MapView(context, options).also { it.onCreate(null) }
        } catch (_: LinkageError) {
            null
        } catch (_: RuntimeException) {
            null
        }
        if (map == null) return FrameLayout(context).also { it.post(onFailed) }
        view = map
        this.lifecycle = lifecycle
        appContext = context.applicationContext
        appContext?.registerComponentCallbacks(this)
        setUp(map)
        // Replays the events up to the current state of the owner, so the view starts and resumes at once.
        lifecycle.addObserver(observer)
        return map
    }

    /** Stops, pauses and destroys the view (once). */
    fun release() {
        val map = view ?: return
        view = null
        lifecycle?.removeObserver(observer)
        lifecycle = null
        appContext?.unregisterComponentCallbacks(this)
        appContext = null
        if (resumed) map.onPause()
        if (started) map.onStop()
        resumed = false
        started = false
        map.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    override fun onLowMemory() {
        view?.onLowMemory()
    }
}

/** The camera update of an order: fit the bounds (never closer than [BOUNDS_MAX_ZOOM]) or go to the centre and zoom. */
private fun cameraUpdate(map: NativeMap, order: CameraMove, padding: Int): CameraUpdate {
    val byCentre = CameraUpdateFactory.newLatLngZoom(order.camera.center.toLatLng(), order.camera.zoom)
    val area = order.bounds ?: return byCentre
    val fitted = try {
        map.getCameraForLatLngBounds(
            LatLngBounds.from(area.north, area.east, area.south, area.west),
            intArrayOf(padding, padding, padding, padding),
        )
    } catch (_: InvalidLatLngBoundsException) {
        null
    } ?: return byCentre
    val target = fitted.target ?: return byCentre
    return CameraUpdateFactory.newLatLngZoom(target, fitted.zoom.coerceAtMost(BOUNDS_MAX_ZOOM))
}

private fun visibleBounds(map: NativeMap): GeoBounds? = try {
    val box = map.projection.getVisibleRegion(false).latLngBounds
    GeoBounds(box.latitudeSouth, box.longitudeWest, box.latitudeNorth, box.longitudeEast)
} catch (_: RuntimeException) {
    null
}

private fun GeoPoint.toLatLng(): LatLng = LatLng(latitude, longitude)

private const val MIN_ZOOM = 3.0
private const val MAX_ZOOM = 19.0
private const val BOUNDS_MAX_ZOOM = 17.0
private const val BOUNDS_PADDING_DP = 48
private const val MOVE_MILLIS = 600
