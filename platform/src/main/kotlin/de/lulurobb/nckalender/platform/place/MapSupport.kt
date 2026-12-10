package de.lulurobb.nckalender.platform.place

import android.content.Context
import de.lulurobb.nckalender.remote.place.OsmHosts
import okhttp3.Call
import org.maplibre.android.MapLibre
import org.maplibre.android.log.Logger
import org.maplibre.android.module.http.HttpRequestUtil

/**
 * Prepares the map library (MapLibre Native, OpenGL) for the map in the event form (TE-03). Nothing of MapLibre is touched
 * before [prepare] is called, so the library, its native code and its cache stay out of the app start.
 *
 * [prepare] sets up, once per process:
 * - logging off (`Logger.NONE`, no request addresses in the log, SE-02),
 * - the library itself (`MapLibre.getInstance`, no API key, no telemetry exists in this version),
 * - the HTTP client of the library: the `Call.Factory` of `:remote` (https only, host `tiles.openfreemap.org` only, the
 *   OpenStreetMap User-Agent, SE-01, SE-03), for every map view of the process.
 *
 * Idempotent and synchronized. When the native library cannot be loaded (a [LinkageError], for example on a device without the
 * ABI) the answer is null and stays null: the screen then offers no map. Call it on the main thread, before the first map view.
 */
class MapSupport internal constructor(
    context: Context,
    private val callFactory: () -> Call.Factory,
) {
    private val context: Context = context.applicationContext ?: context
    private var style: String? = null
    private var failed = false

    /** The style address of the map, or null when the map cannot be used. */
    @Synchronized
    fun prepare(): String? {
        style?.let { return it }
        if (failed) return null
        return try {
            Logger.setVerbosity(Logger.NONE)
            MapLibre.getInstance(context)
            HttpRequestUtil.setLogEnabled(false)
            HttpRequestUtil.setPrintRequestUrlOnFailure(false)
            HttpRequestUtil.setOkHttpClient(callFactory())
            OsmHosts.STYLE_URL.also { style = it }
        } catch (_: LinkageError) {
            failed = true
            null
        }
    }
}
