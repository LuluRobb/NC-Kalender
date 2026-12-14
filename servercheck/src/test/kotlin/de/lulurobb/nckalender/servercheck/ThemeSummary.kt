package de.lulurobb.nckalender.servercheck

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.ocs.ServerTheming

/**
 * Check a2b (DA-01, DA-07): turns the result of the app's theming client into one result line. Only the presence and
 * validity of the color is reported, never the value, and nothing else of the theming block.
 */
object ThemeSummary {
    const val PRESENT = "Farbe vorhanden/gueltig"
    const val NO_COLOR = "keine verwendbare Farbe"
    const val NO_BLOCK = "kein Themenblock"

    /** One result sentence for [result]; a failure class is named, never its content. */
    fun describe(result: DavResult<ServerTheming?>): String = when (result) {
        is DavResult.Ok -> when {
            result.value == null -> NO_BLOCK
            result.value?.color == null -> NO_COLOR
            else -> PRESENT
        }
        is DavResult.Failed -> "Abruf fehlgeschlagen: ${result.failure}"
    }

    /** True for an answer the app can use or fall back from; false for a failed request. */
    fun reachable(result: DavResult<ServerTheming?>): Boolean = result is DavResult.Ok
}
