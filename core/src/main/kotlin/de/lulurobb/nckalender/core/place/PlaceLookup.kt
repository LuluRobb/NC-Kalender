package de.lulurobb.nckalender.core.place

import de.lulurobb.nckalender.core.settings.InMemorySettingsStore
import de.lulurobb.nckalender.core.settings.SettingsStore
import de.lulurobb.nckalender.core.sync.ConnectivityMonitor
import de.lulurobb.nckalender.model.place.GeoBounds
import de.lulurobb.nckalender.model.place.GeoPoint
import de.lulurobb.nckalender.model.place.PlaceHit
import de.lulurobb.nckalender.model.place.PlaceResult
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.map
import de.lulurobb.nckalender.remote.place.NominatimPlace
import de.lulurobb.nckalender.remote.place.NominatimViewbox
import de.lulurobb.nckalender.remote.place.PlaceApi
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Place search and reverse lookup for the map in the event form (TE-03), with the usage policy of the public Nominatim
 * service (the Nominatim usage policy of the OpenStreetMap Foundation) built in:
 *
 * - one request per second for the whole app ([spacer]), one at a time;
 * - no search while typing: the caller searches on submit; a query shorter than [MIN_QUERY] characters finds nothing without a request;
 * - an identifying User-Agent (in `:remote`);
 * - stop on request: after 403, 429, 418 or 509 no request goes out for [PAUSE_MILLIS] (a longer `Retry-After` extends the pause,
 *   at most [MAX_PAUSE_MILLIS]); in that time the answer is [PlaceResult.FAILED]. `:remote` hands on `Retry-After` in seconds,
 *   capped at one hour. A refusal that comes after a pause has run out (no success in between) doubles the pause: 10 minutes,
 *   20, 40 ... up to 24 hours; a success resets it. The pause is kept in the device settings (wall clock), so it survives a
 *   restart of the app;
 * - repeated identical requests are answered from a cache of the last [CACHE_SIZE] answers (no request).
 *
 * Order of the checks: short query, cache (a cached answer is also right offline and during a pause), offline
 * ([PlaceResult.OFFLINE], no request), paused, request. Only successful answers (also "nothing found") are cached; a failure is never kept. Cache keys: search = language, query and the box [near] rounded to
 * two decimals (about one kilometre, so a small pan of the map does not miss the cache); reverse = language and the coordinates
 * rounded to five decimals (about one metre), which are also the coordinates that go out.
 *
 * Failures: no connection ([RemoteFailure.Unreachable]) = [PlaceResult.OFFLINE]; every other failure = [PlaceResult.FAILED].
 * No personal data is kept; the cache lives in memory only, the pause (two numbers) in the settings. Safe to call from several coroutines.
 *
 * @param api the Nominatim client; asked on each request, so it may be created lazily.
 * @param language BCP 47 language of the names, for example `de`.
 * @param clock wall clock in epoch milliseconds, only used for the pause (it must survive a restart, so no monotonic clock);
 *   a pause that ends further ahead than [MAX_PAUSE_MILLIS] (the clock was set back) no longer counts.
 * @param pauseStore where the pause is kept; the default keeps it in memory only.
 */
class PlaceLookup(
    private val api: () -> PlaceApi,
    private val connectivity: ConnectivityMonitor,
    private val language: () -> String,
    private val spacer: RequestSpacer,
    private val clock: () -> Long,
    private val pauseStore: SettingsStore = InMemorySettingsStore(),
) {
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, PlaceResult>(CACHE_SIZE + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PlaceResult>?): Boolean = size > CACHE_SIZE
    }

    /** Searches [query] (trimmed, cut to [MAX_QUERY] characters), ranked towards [near] when given. */
    suspend fun search(query: String, near: GeoBounds?): PlaceResult {
        val text = query.trim().take(MAX_QUERY).trim()
        if (text.length < MIN_QUERY) return PlaceResult.EMPTY
        val lang = language().ifBlank { "en" }
        val key = "s|$lang|${near?.let(::nearKey).orEmpty()}|$text"
        val viewbox = near?.let { NominatimViewbox(west = it.west, south = it.south, east = it.east, north = it.north) }
        return lookup(key) { api().search(text, lang, viewbox) }
    }

    /** The address at [point]: one hit, or [PlaceResult.EMPTY] when there is none (open sea). */
    suspend fun reverse(point: GeoPoint): PlaceResult {
        if (!point.latitude.isFinite() || !point.longitude.isFinite() ||
            point.latitude !in -90.0..90.0 || point.longitude !in -180.0..180.0
        ) {
            return PlaceResult.EMPTY
        }
        val lat = rounded(point.latitude)
        val lon = rounded(point.longitude)
        val lang = language().ifBlank { "en" }
        val key = "r|$lang|${coordinate(lat)}|${coordinate(lon)}"
        return lookup(key) { api().reverse(lat, lon, lang).map { listOfNotNull(it) } }
    }

    private suspend fun lookup(key: String, request: suspend () -> DavResult<List<NominatimPlace>>): PlaceResult {
        cached(key)?.let { return it }
        if (!connectivity.online.value) return PlaceResult.OFFLINE
        if (paused()) return PlaceResult.FAILED
        return spacer.run {
            // The request may have waited behind others: an answer or a pause that arrived meanwhile counts.
            cached(key) ?: if (paused()) PlaceResult.FAILED else when (val result = request()) {
                is DavResult.Ok -> toResult(result.value).also {
                    synchronized(lock) { cache[key] = it }
                    clearPause()
                }
                is DavResult.Failed -> failure(result.failure)
            }
        }
    }

    private fun cached(key: String): PlaceResult? = synchronized(lock) { cache[key] }

    /** True while a pause runs. */
    private fun paused(): Boolean {
        val until = pauseStore.settings.value.placePausedUntil ?: return false
        val now = clock()
        // A pause that ends more than the longest pause ahead cannot be real (the clock was set back): it no longer counts.
        return now < until && until - now <= MAX_PAUSE_MILLIS
    }

    /** A success ends the series of refusals: the next pause starts at ten minutes again. */
    private fun clearPause() {
        val current = pauseStore.settings.value
        if (current.placePausedUntil != null || current.placePauseMillis != 0L) {
            pauseStore.update { it.copy(placePausedUntil = null, placePauseMillis = 0L) }
        }
    }

    private fun toResult(places: List<NominatimPlace>): PlaceResult {
        val seen = HashSet<String>()
        val hits = places.map(::toHit).filter { seen.add(it.label.lowercase(Locale.ROOT)) }
        return if (hits.isEmpty()) PlaceResult.EMPTY else PlaceResult(hits = hits)
    }

    private fun toHit(place: NominatimPlace): PlaceHit {
        val box = place.boundingBox?.takeIf { it.size == 4 }
        return PlaceHit(
            label = ShortAddress.of(place),
            detail = place.displayName,
            point = GeoPoint(place.latitude, place.longitude),
            bounds = box?.let { GeoBounds(south = it[0], west = it[2], north = it[1], east = it[3]) },
        )
    }

    private fun failure(failure: RemoteFailure): PlaceResult = when (failure) {
        RemoteFailure.Unreachable -> PlaceResult.OFFLINE
        RemoteFailure.Forbidden -> pause(null)
        is RemoteFailure.Throttled -> pause(failure.retryAfterSeconds)
        is RemoteFailure.ServerError -> if (failure.status == 509) pause(failure.retryAfterSeconds) else PlaceResult.FAILED
        is RemoteFailure.Rejected -> if (failure.status == 418) pause(null) else PlaceResult.FAILED
        else -> PlaceResult.FAILED
    }

    private fun pause(retryAfterSeconds: Long?): PlaceResult {
        synchronized(lock) {
            val current = pauseStore.settings.value
            val now = clock()
            val running = paused()
            // A refusal after a pause ran out doubles the last pause; one that arrives during a pause (a request that was already
            // under way) neither doubles nor shortens it.
            val last = current.placePauseMillis
            val base = if (running || last <= 0L) maxOf(last, PAUSE_MILLIS) else (last * 2).coerceAtMost(MAX_PAUSE_MILLIS)
            val hinted = ((retryAfterSeconds ?: 0L) * 1000).coerceIn(0L, MAX_PAUSE_MILLIS)
            val millis = maxOf(base, hinted)
            val until = maxOf(if (running) current.placePausedUntil ?: 0L else 0L, now + millis)
            pauseStore.update { it.copy(placePausedUntil = until, placePauseMillis = millis) }
        }
        return PlaceResult.FAILED
    }

    private fun nearKey(box: GeoBounds): String =
        listOf(box.south, box.west, box.north, box.east).joinToString(",") { String.format(Locale.ROOT, "%.2f", it) }

    private fun rounded(value: Double): Double = (value * COORDINATE_SCALE).roundToLong() / COORDINATE_SCALE

    private fun coordinate(value: Double): String = String.format(Locale.ROOT, "%.5f", value)

    companion object {
        /** The search starts at three characters (a shorter text gives only noise and costs a request). */
        const val MIN_QUERY = 3

        /** Longest query that is sent. */
        const val MAX_QUERY = 200

        /** First pause after a block, 10 minutes; each repeated refusal doubles it. */
        const val PAUSE_MILLIS = 600_000L

        /** Longest pause, 24 hours. */
        const val MAX_PAUSE_MILLIS = 86_400_000L

        /** Number of cached answers. */
        const val CACHE_SIZE = 50

        private const val COORDINATE_SCALE = 100_000.0
    }
}
