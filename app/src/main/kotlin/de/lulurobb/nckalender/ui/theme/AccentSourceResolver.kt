package de.lulurobb.nckalender.ui.theme

import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.viewlogic.color.ServerAccent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Picks the accent tones for the setting "Akzentfarbe" (DA-07, DESIGN 2.2). Pure, so the choice is tested on the JVM.
 * The setting selects exactly one source, there is no ranking between them:
 *
 * - [AccentSource.NEXTCLOUD]: the colour of the server, lightness limited by [ServerAccent.tones]. No usable colour
 *   (none cached, neutral) gives null, the standard blue; it does not fall back to the wallpaper.
 * - [AccentSource.WALLPAPER]: the system accent tones as read from the device; null (no system colour) gives the standard blue.
 * - [AccentSource.DEFAULT]: always null, the standard blue.
 *
 * Null is the input that [AccentPalette.derive] turns into the standard blue.
 */
object AccentSourceResolver {

    /** The tones for [source]; [serverColor] is the cached server colour (ARGB) or null, [wallpaper] the system accent tones or null. */
    fun resolve(source: AccentSource, serverColor: Int?, wallpaper: SystemAccentTones?): SystemAccentTones? = when (source) {
        AccentSource.NEXTCLOUD -> serverColor?.let(ServerAccent::tones)?.let { SystemAccentTones(tone40 = it.light, tone80 = it.dark) }
        AccentSource.WALLPAPER -> wallpaper
        AccentSource.DEFAULT -> null
    }

    /**
     * The tones as a flow that follows the setting and the cached server colour; emits again only when the resolved tones
     * change. [wallpaper] is read once by the caller (it only changes with the activity or process).
     */
    fun flow(source: Flow<AccentSource>, serverColor: Flow<Int?>, wallpaper: SystemAccentTones?): Flow<SystemAccentTones?> =
        combine(source, serverColor) { s, c -> resolve(s, c, wallpaper) }.distinctUntilChanged()
}
