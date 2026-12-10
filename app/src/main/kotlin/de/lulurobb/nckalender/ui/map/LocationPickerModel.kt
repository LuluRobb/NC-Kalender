package de.lulurobb.nckalender.ui.map

import de.lulurobb.nckalender.model.place.DeviceFix
import de.lulurobb.nckalender.model.place.GeoBounds
import de.lulurobb.nckalender.model.place.GeoPoint
import de.lulurobb.nckalender.model.place.PlaceHit
import de.lulurobb.nckalender.state.AppPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** The position and zoom of the map (TE-03). The pin of the screen always marks [center]. */
data class MapCamera(val center: GeoPoint, val zoom: Double)

/**
 * An order for the map to move (TE-03): [camera] (centre and zoom), or [bounds] when set (a street, a city). The [id] is new for
 * every order; the map answers with `onMoveDone(id)` when it arrived or was interrupted. [animate] false jumps without an
 * animation (the first move of the screen, so no tiles of the overview are loaded on the way).
 */
data class CameraMove(val id: Long, val camera: MapCamera, val bounds: GeoBounds?, val animate: Boolean = true)

/** One short message of the map screen (TE-03). The screen maps each one to a text. */
enum class PickerMessage {
    SEARCH_SHORT,
    NO_HITS,
    SEARCH_FAILED,
    NO_ADDRESS,
    ADDRESS_FAILED,
    LOCATION_DENIED,
    LOCATION_DENIED_FOREVER,
    LOCATION_OFF,
    LOCATION_UNAVAILABLE,
    LOCATION_APPROXIMATE,
}

/**
 * What the map screen shows (TE-03).
 *
 * @property camera the last position the map reported; a map that is created anew starts there.
 * @property move the order the map has to carry out, null when none is open.
 * @property candidate the address at the pin, which "Übernehmen" writes into the form; null when there is none (yet).
 * @property resolving true while the address at the pin is not known: a lookup is waiting or running, or the user is moving the
 *   map (during the gesture and the fling the old address no longer belongs to the pin).
 * @property zoomTooLow the map is zoomed out too far to pick a place by moving it.
 * @property offline the device has no Internet, or the last request found no connection. This is not the state of the sync: the
 *   Nextcloud server being out of reach does not matter here.
 * @property applied "Übernehmen" was used; the address is handed out only once.
 */
data class LocationPickerState(
    val query: String = "",
    val searching: Boolean = false,
    val hits: List<PlaceHit> = emptyList(),
    val showHits: Boolean = false,
    val camera: MapCamera = LocationPickerModel.OVERVIEW,
    val move: CameraMove? = null,
    val candidate: String? = null,
    val resolving: Boolean = false,
    val zoomTooLow: Boolean = false,
    val locating: Boolean = false,
    val offline: Boolean = false,
    val mapFailed: Boolean = false,
    val message: PickerMessage? = null,
    val applied: Boolean = false,
) {
    /** "Übernehmen" is enabled: there is an address, no lookup is running that could replace it, and it was not used yet. */
    val canApply: Boolean get() = candidate != null && !resolving && !applied
}

/**
 * The model of the map screen "Ort wählen" (TE-03). It holds no map object: the screen reports where the map stands
 * ([onCameraIdle]) and carries out the orders in [LocationPickerState.move]. The services of the platform do the work and
 * enforce their own limits (one request per second, cache, offline), SE-03 allows the map hosts only while this screen is open.
 *
 * Start: when [initialText] looks like an address ([isSearchable]: no link, no meeting id, no phone number) one forward search
 * jumps to the first hit; otherwise the map shows Germany. The position of the device is read only after a tap on "Mein
 * Standort" ([locate]), never at the start. Nothing is sent while the user types: a search starts only with [submitSearch].
 * The first action of the user (search, hit, locate, moving the map) cancels the search of the start, whose late answer must not
 * move the map afterwards.
 *
 * The address at the pin is looked up [debounceMillis] after the user stopped moving the map, when the zoom is 15 or more and the
 * pin moved at least 10 m since the last lookup. While the user moves the map the old address is not valid, so "Übernehmen"
 * is disabled ([LocationPickerState.resolving]); an answer for a point that is no longer the latest one is dropped. A hit chosen
 * from the list needs no lookup, it brings its own label. The address can be applied once ([applyText]).
 *
 * Use [scope] for the work of the model; tests pass a scope with virtual time.
 */
class LocationPickerModel(
    private val platform: AppPlatform,
    private val scope: CoroutineScope,
    private val initialText: String,
    private val debounceMillis: Long = 600,
    /** Monotonic milliseconds; only used to space the automatic retries of a failed map. Tests pass virtual time. */
    private val clock: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
) {
    /** The device has Internet (the connectivity of the platform, not the reachability of the Nextcloud). */
    private var internet = platform.internetAvailable.value

    /** The last place request found no connection although the device believes it is online. */
    private var lookupOffline = false

    private val mutable = MutableStateFlow(
        LocationPickerState(query = initialText.take(MAX_QUERY), offline = !internet),
    )
    val state: StateFlow<LocationPickerState> = mutable.asStateFlow()

    private var startJob: Job? = null
    private var searchJob: Job? = null
    private var reverseJob: Job? = null
    private var visibleBounds: GeoBounds? = null

    /** The point of the latest address lookup (running or done); an answer for any other point is dropped. */
    private var lastLookup: GeoPoint? = null
    private var nextMoveId = 1L

    /** The order whose arrival starts an address lookup (a "Mein Standort" move), with the place it leads to. */
    private var lookupAfterMove: Long = NO_MOVE
    private var lookupTarget: MapCamera? = null

    /** Gives up waiting for that move after [MOVE_TIMEOUT_MILLIS]: no map may be shown, or the order may not be carried out. */
    private var moveTimeoutJob: Job? = null

    /** When the last automatic retry of a failed map happened, null before the first one. */
    private var lastAutoRetry: Long? = null

    init {
        scope.launch {
            var previous = internet
            platform.internetAvailable.collect { online ->
                onInternet(wasOnline = previous, online = online)
                previous = online
            }
        }
        startJob = scope.launch { start() }
    }

    /** The style address of the map, or null when this device has no map. Main thread; prepares the map library. */
    fun mapStyle(): String? = platform.prepareMap()

    /** The user edits the search text (at most 200 characters, the length that goes out). Never starts a request. */
    fun onQuery(text: String) {
        mutable.update {
            it.copy(query = text.take(MAX_QUERY), message = if (it.message == PickerMessage.SEARCH_SHORT) null else it.message)
        }
    }

    /** Empties the search field, drops a running search and hides the hit list. */
    fun clearQuery() {
        userActed()
        searchJob?.cancel()
        mutable.update {
            it.copy(
                query = "",
                searching = false,
                hits = emptyList(),
                showHits = false,
                message = if (it.message.isSearchMessage()) null else it.message,
            )
        }
    }

    /** The user sent the search (keyboard action). A second search while one runs is ignored. */
    fun submitSearch() {
        val text = mutable.value.query.trim()
        if (text.length < MIN_QUERY) {
            mutable.update { it.copy(message = PickerMessage.SEARCH_SHORT) }
            return
        }
        if (searchJob?.isActive == true) return
        userActed()
        mutable.update { it.copy(searching = true, message = null) }
        searchJob = scope.launch {
            val result = platform.searchPlaces(text, nearBounds())
            when {
                result.offline -> {
                    lookupOffline = true
                    mutable.update { it.copy(searching = false, hits = emptyList(), showHits = false) }
                    publishOffline()
                }
                result.failed -> mutable.update {
                    it.copy(searching = false, hits = emptyList(), showHits = false, message = PickerMessage.SEARCH_FAILED)
                }
                result.hits.isEmpty() -> {
                    lookupOffline = false
                    mutable.update { it.copy(searching = false, hits = emptyList(), showHits = false, message = PickerMessage.NO_HITS) }
                }
                else -> {
                    lookupOffline = false
                    mutable.update { it.copy(searching = false, hits = result.hits, showHits = true) }
                }
            }
            publishOffline()
        }
    }

    /** The user picked a hit of the list: the map goes there and the hit's label is the address, no lookup needed. */
    fun chooseHit(hit: PlaceHit) {
        userActed()
        searchJob?.cancel()
        goToHit(hit, animate = true)
        mutable.update { it.copy(searching = false, showHits = false, message = null) }
    }

    /**
     * The user put a finger on the map and it starts to move (gesture; the fling that follows belongs to it). The address of the
     * old place is no longer valid: "Übernehmen" stays disabled until the map has stopped and the new address is there.
     */
    fun onUserMoveStart() {
        userActed()
        forgetPendingMove()
        if (reverseJob?.isActive == true) {
            // The answer that was on its way is lost: whatever place the map stops at needs a new lookup.
            reverseJob?.cancel()
            lastLookup = null
        }
        // Below zoom 15 no lookup follows, so there is nothing to wait for (and no flashing "Adresse wird gesucht").
        val lookupFollows = mutable.value.camera.zoom >= ZOOM_LOOKUP
        mutable.update { it.copy(resolving = lookupFollows) }
    }

    /**
     * A map view was made (first time, or anew after a rotation or a retry). A new view reports no idle for the position it starts at,
     * so a wait for the end of a gesture that the old view did not finish would never end: the address at the camera position is
     * looked up now. Does nothing when the address is known or a lookup is on its way.
     */
    fun onMapAttached() {
        val current = mutable.value
        if (!current.resolving || reverseJob?.isActive == true || lookupAfterMove != NO_MOVE) return
        lastLookup = null
        scheduleLookup(current.camera.center, current.camera.zoom)
        // A zoom below 15 makes no lookup: nothing is pending then.
        mutable.update { if (reverseJob?.isActive == true) it else it.copy(resolving = false) }
    }

    /**
     * The map stands still at [camera]. [bounds] is the visible area (null if unknown), [byUser] is true when the user moved the
     * map by a gesture. Moves by gesture start the address lookup; moves ordered by this model do not (see [onMoveDone]).
     */
    fun onCameraIdle(camera: MapCamera, bounds: GeoBounds?, byUser: Boolean) {
        visibleBounds = bounds
        mutable.update { it.copy(camera = camera) }
        if (byUser) {
            userActed()
            scheduleLookup(camera.center, camera.zoom)
        }
    }

    /** The map carried out (or gave up) the order [id]. A "Mein Standort" move now looks up the address at its target. */
    fun onMoveDone(id: Long) {
        mutable.update { if (it.move?.id == id) it.copy(move = null) else it }
        if (id == lookupAfterMove) lookupAtMoveTarget()
    }

    /** The move of "Mein Standort" arrived (or the wait ran out): the address at its target is looked up now. */
    private fun lookupAtMoveTarget() {
        val target = lookupTarget
        forgetPendingMove()
        if (target != null) {
            scheduleLookup(target.center, target.zoom)
            // A target below zoom 15 makes no lookup, and then nothing is pending any more.
            mutable.update { if (reverseJob?.isActive == true) it else it.copy(resolving = false) }
        } else {
            mutable.update { it.copy(resolving = false) }
        }
    }

    private fun forgetPendingMove() {
        lookupAfterMove = NO_MOVE
        lookupTarget = null
        moveTimeoutJob?.cancel()
        moveTimeoutJob = null
    }

    /** A tap on the map: hides the hit list. */
    fun onMapTap() {
        mutable.update { if (it.showHits) it.copy(showHits = false) else it }
    }

    /** "Mein Standort": one fresh position, the map goes there and looks up the address. The screen asks for the permission first. */
    fun locate() {
        if (mutable.value.locating) return
        userActed()
        mutable.update { it.copy(locating = true, message = null) }
        scope.launch {
            val fix = platform.currentLocation()
            when (fix) {
                is DeviceFix.Found -> {
                    val zoom = if (fix.approximate) ZOOM_APPROXIMATE else ZOOM_PRECISE
                    val camera = MapCamera(fix.point, zoom)
                    // The map flies there: an address that is on its way belongs to the old place, and the old one is no longer valid.
                    reverseJob?.cancel()
                    lastLookup = null
                    val id = issueMove(camera, null, animate = true)
                    lookupAfterMove = id
                    lookupTarget = camera
                    moveTimeoutJob?.cancel()
                    // If the move is never reported (no map, an order that cannot be carried out) the address is looked up anyway.
                    moveTimeoutJob = scope.launch {
                        delay(MOVE_TIMEOUT_MILLIS)
                        if (lookupAfterMove == id) lookupAtMoveTarget()
                    }
                    mutable.update {
                        it.copy(
                            locating = false,
                            resolving = true,
                            message = if (fix.approximate) PickerMessage.LOCATION_APPROXIMATE else null,
                        )
                    }
                }
                DeviceFix.NoPermission -> finishLocate(PickerMessage.LOCATION_DENIED)
                DeviceFix.LocationOff -> finishLocate(PickerMessage.LOCATION_OFF)
                DeviceFix.Unavailable -> finishLocate(PickerMessage.LOCATION_UNAVAILABLE)
            }
        }
    }

    /**
     * The system answered the location permission request of "Mein Standort". [askAgainPossible] is false when the system will not
     * show the dialog again, so only the app settings can grant it.
     */
    fun onLocationPermission(granted: Boolean, askAgainPossible: Boolean) {
        if (granted) {
            locate()
        } else {
            mutable.update {
                it.copy(message = if (askAgainPossible) PickerMessage.LOCATION_DENIED else PickerMessage.LOCATION_DENIED_FOREVER)
            }
        }
    }

    /** The map library reported that the map cannot be loaded. */
    fun onMapFailed() {
        mutable.update { it.copy(mapFailed = true, resolving = reverseJob?.isActive == true) }
    }

    /** "Erneut versuchen" (or the connection is back): the screen builds the map anew. */
    fun retryMap() {
        mutable.update { it.copy(mapFailed = false, resolving = reverseJob?.isActive == true) }
    }

    /** Hides the current message. */
    fun dismissMessage() {
        mutable.update { it.copy(message = null) }
    }

    /**
     * The text for the location field of the form, or null when there is no address to take over. It is handed out once: a
     * second tap during the exit animation of the screen gets null.
     */
    fun applyText(): String? {
        val current = mutable.value
        if (!current.canApply) return null
        mutable.update { it.copy(applied = true) }
        return current.candidate
    }

    private suspend fun start() {
        val text = initialText.trim()
        if (!isSearchable(text)) return
        mutable.update { it.copy(searching = true) }
        val result = platform.searchPlaces(text, null)
        // The user may have acted while the answer was on its way: then it is no longer wanted.
        currentCoroutineContext().ensureActive()
        mutable.update { it.copy(searching = false) }
        if (result.offline) lookupOffline = true else if (!result.failed) lookupOffline = false
        publishOffline()
        result.hits.firstOrNull()?.let { goToHit(it, animate = false) }
    }

    /** The first action of the user ends the search of the start; its answer must not move the map or replace the address. */
    private fun userActed() {
        val job = startJob ?: return
        startJob = null
        if (job.isActive) {
            job.cancel()
            mutable.update { it.copy(searching = false) }
        }
    }

    private fun onInternet(wasOnline: Boolean, online: Boolean) {
        internet = online
        if (online) lookupOffline = false
        publishOffline()
        // The connection is back: a map that failed to load tries again by itself, but not more often than every few seconds.
        if (online && !wasOnline && mutable.value.mapFailed) {
            val now = clock()
            val last = lastAutoRetry
            if (last == null || now - last >= AUTO_RETRY_GAP_MILLIS) {
                lastAutoRetry = now
                retryMap()
            }
        }
    }

    private fun publishOffline() {
        val offline = !internet || lookupOffline
        mutable.update { if (it.offline == offline) it else it.copy(offline = offline) }
    }

    private fun goToHit(hit: PlaceHit, animate: Boolean) {
        reverseJob?.cancel()
        lastLookup = hit.point
        forgetPendingMove()
        issueMove(MapCamera(hit.point, ZOOM_HIT), hit.bounds, animate)
        mutable.update { it.copy(candidate = hit.label, resolving = false, zoomTooLow = false) }
    }

    private fun issueMove(camera: MapCamera, bounds: GeoBounds?, animate: Boolean): Long {
        val id = nextMoveId++
        mutable.update { it.copy(move = CameraMove(id, camera, bounds, animate)) }
        return id
    }

    private fun finishLocate(message: PickerMessage) {
        mutable.update { it.copy(locating = false, message = message) }
    }

    /** Only a map that shows a city or closer sends its area with the search: a wide area would only mislead the ranking. */
    private fun nearBounds(): GeoBounds? = if (mutable.value.camera.zoom >= ZOOM_NEAR) visibleBounds else null

    /** Starts the lookup of the address at [point] after the pause, or marks the map as too far out to pick a place. */
    private fun scheduleLookup(point: GeoPoint, zoom: Double) {
        if (zoom < ZOOM_LOOKUP) {
            reverseJob?.cancel()
            lastLookup = null
            mutable.update {
                it.copy(zoomTooLow = true, candidate = null, resolving = false, message = it.message.withoutAddressMessage())
            }
            return
        }
        mutable.update { if (it.zoomTooLow) it.copy(zoomTooLow = false) else it }
        val last = lastLookup
        if (last != null && metersBetween(last, point) < LOOKUP_DISTANCE_METERS) {
            // Back at the place of the last lookup: its address still holds (or its answer is still on the way).
            mutable.update { it.copy(resolving = reverseJob?.isActive == true) }
            return
        }
        lastLookup = point
        reverseJob?.cancel()
        mutable.update { it.copy(resolving = true, message = it.message.withoutAddressMessage()) }
        reverseJob = scope.launch {
            delay(debounceMillis)
            val result = platform.placeAt(point)
            // The map moved on while the answer was on its way: it belongs to another place.
            if (lastLookup != point) return@launch
            val hit = result.hits.firstOrNull()
            when {
                result.offline || result.failed -> {
                    lastLookup = null
                    if (result.offline) lookupOffline = true
                    mutable.update { it.copy(resolving = false, candidate = null, message = PickerMessage.ADDRESS_FAILED) }
                }
                hit == null -> {
                    lookupOffline = false
                    mutable.update { it.copy(resolving = false, candidate = null, message = PickerMessage.NO_ADDRESS) }
                }
                else -> {
                    lookupOffline = false
                    mutable.update { it.copy(resolving = false, candidate = hit.label) }
                }
            }
            publishOffline()
        }
    }

    companion object {
        /** Germany as a whole, where the map starts without any other hint. */
        val OVERVIEW = MapCamera(GeoPoint(51.16, 10.45), 5.0)

        private const val NO_MOVE = 0L
        private const val NANOS_PER_MILLI = 1_000_000L

        /** How long a "Mein Standort" move may take to report before the address is looked up at its target anyway. */
        private const val MOVE_TIMEOUT_MILLIS = 3_000L

        /** The shortest time between two automatic retries of a failed map. */
        private const val AUTO_RETRY_GAP_MILLIS = 5_000L
        private const val MIN_QUERY = 3
        private const val MAX_QUERY = 200
        private const val ZOOM_LOOKUP = 15.0
        private const val ZOOM_NEAR = 8.0
        private const val ZOOM_HIT = 16.0
        private const val ZOOM_PRECISE = 17.0
        private const val ZOOM_APPROXIMATE = 13.0
        private const val LOOKUP_DISTANCE_METERS = 10.0
        private const val EARTH_RADIUS_METERS = 6_371_000.0

        /** Characters that make a text a link, a mail address or a query string and never a street. */
        private val LINK_CHARACTERS = charArrayOf('/', '@', '?', '=')

        /** A word, a dot and a top level domain of two or more letters of one case: `meet.google.com`, `zoom.us`, but not `Raum 2.14` or `St.Gallen`. */
        private val DOMAIN = Regex("""[\p{L}\p{N}-]+(?:\.[\p{L}\p{N}-]+)*\.(?:\p{Ll}{2,}|\p{Lu}{2,})(?![\p{L}\p{N}])""")

        /** A word that introduces an id or a secret, followed by a colon or a number: `Passwort: x`, `ID 123`, `PIN1234`. Whole words, any case. */
        private val SECRET_KEYWORD = Regex(
            """(?<![\p{L}\p{N}])(?:passwort|password|pwd|pin|code|meeting|id)(?!\p{L})\s*(?::|\p{N})""",
            RegexOption.IGNORE_CASE,
        )

        /** A run of letters and digits (no blanks, no punctuation), the unit of [looksLikeCode]. */
        private val ALNUM_RUN = Regex("""[\p{L}\p{N}]+""")

        /** A token of 6 or more characters that mixes letters and digits is an id or a password (`abcXYZ12`), not part of an address. */
        private fun looksLikeCode(token: String): Boolean =
            token.length >= CODE_TOKEN_LENGTH && token.any { it.isLetter() } && token.any { it.isDigit() }

        private const val CODE_TOKEN_LENGTH = 6

        /**
         * The text of the form can be sent as a search on its own: 3 to 200 characters that look like an address or a place. Nothing that
         * looks like a link, a meeting id or a phone number is sent to the search service: no `/ @ ? =`, no `://` or `www.`, no word
         * with a domain ending (`meet.google.com`, `zoom.us`), no text without a letter, no text with more digits than letters, no word of 6 or more characters that mixes letters and digits
         * (`abcXYZ12`) and no keyword like `Passwort`, `PIN`, `Code`, `Meeting` or `ID` followed by a colon or a number.
         */
        internal fun isSearchable(text: String): Boolean {
            val trimmed = text.trim()
            if (trimmed.length < MIN_QUERY || trimmed.length > MAX_QUERY) return false
            if (trimmed.indexOfAny(LINK_CHARACTERS) >= 0) return false
            val lower = trimmed.lowercase()
            if ("://" in lower || "www." in lower) return false
            val letters = trimmed.count { it.isLetter() }
            val digits = trimmed.count { it.isDigit() }
            if (letters == 0 || digits > letters) return false
            if (SECRET_KEYWORD.containsMatchIn(trimmed)) return false
            if (ALNUM_RUN.findAll(trimmed).any { looksLikeCode(it.value) }) return false
            return DOMAIN.find(trimmed) == null
        }

        /** Distance of two points in metres (haversine). */
        internal fun metersBetween(a: GeoPoint, b: GeoPoint): Double {
            val lat1 = Math.toRadians(a.latitude)
            val lat2 = Math.toRadians(b.latitude)
            val dLat = lat2 - lat1
            val dLon = Math.toRadians(b.longitude - a.longitude)
            val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
            return 2 * EARTH_RADIUS_METERS * asin(sqrt(h))
        }

        private fun PickerMessage?.isSearchMessage(): Boolean =
            this == PickerMessage.SEARCH_SHORT || this == PickerMessage.NO_HITS || this == PickerMessage.SEARCH_FAILED

        private fun PickerMessage?.withoutAddressMessage(): PickerMessage? =
            if (this == PickerMessage.NO_ADDRESS || this == PickerMessage.ADDRESS_FAILED) null else this
    }
}
