package de.lulurobb.nckalender.servercheck

import de.lulurobb.nckalender.remote.dav.PrincipalMatch
import de.lulurobb.nckalender.remote.dav.PrincipalType
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Picks the group for the group colour probe from the hits of a principal search. A substring hit is not enough: only a group
 * whose id or display name equals the configured value (case-insensitive) counts, and only if exactly one does. Otherwise the
 * probe is skipped, so it never shares a test calendar with a group nobody meant.
 */
object GroupSelection {

    sealed interface Pick {
        data class Found(val principal: String) : Pick
        data class Skipped(val reason: String) : Pick
    }

    fun select(hits: List<PrincipalMatch>, wanted: String): Pick {
        val groups = hits.filter { it.type == PrincipalType.GROUP }.distinctBy { it.principal }
        val exact = groups.filter { idOf(it.principal).equals(wanted, ignoreCase = true) || it.displayName?.trim().equals(wanted, ignoreCase = true) }
        return when {
            exact.size == 1 -> Pick.Found(exact.single().principal)
            exact.isEmpty() -> Pick.Skipped("keine Gruppe mit genau diesem Namen oder dieser Kennung (${groups.size} Gruppen unter ${hits.size} Treffern)")
            else -> Pick.Skipped("mehrere Gruppen passen (${exact.size}), Auswahl nicht eindeutig")
        }
    }

    /**
     * The last path segment of a principal address, decoded (`principal:principals/groups/<id>`). A plus stays a plus, and a
     * malformed escape leaves the raw segment instead of throwing.
     */
    private fun idOf(principal: String): String {
        val raw = principal.trimEnd('/').substringAfterLast('/')
        return runCatching { URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8) }.getOrDefault(raw)
    }
}
