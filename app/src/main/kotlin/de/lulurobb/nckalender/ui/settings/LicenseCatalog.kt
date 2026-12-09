package de.lulurobb.nckalender.ui.settings

import android.content.res.AssetManager
import java.io.FileNotFoundException

/**
 * One line of the licenses page (10.5): a library or group of libraries of the third party list, or the app itself.
 * [licenses] are SPDX ids; each has a text asset `licenses/<id>.txt`. [url] is the project address, null for the app.
 */
data class LicenseEntry(
    /** Stable id for the route (`AppRoute.LicenseDetail`), a slug of the name. */
    val id: String,
    val name: String,
    val licenses: List<String>,
    val url: String?,
)

/**
 * The licenses page data from `assets/licenses/third_party.tsv` (10.5): lines `pattern TAB name TAB SPDX TAB address`, an
 * SPDX column may list several licenses separated by commas. Lines with the same name are one entry (their licenses
 * are joined). The pattern column serves the Gradle task `verifyThirdPartyNotices` and is not shown.
 */
object LicenseCatalog {

    /** Id of the entry of the app itself. */
    const val APP_ID = "app"

    /** The SPDX id of the license of the app. */
    const val APP_LICENSE = "GPL-3.0"

    /** The entry of the app itself, shown first (GPLv3, ANFORDERUNGEN 16). */
    fun appEntry(name: String): LicenseEntry = LicenseEntry(APP_ID, name, listOf(APP_LICENSE), url = null)

    /**
     * The libraries of [tsv], sorted by name without regard to case. A line without four columns or with an empty name
     * or license is skipped (the build task and a unit test hold the file to its format). Ids are unique.
     */
    fun parse(tsv: String): List<LicenseEntry> {
        class Draft(val name: String, val licenses: LinkedHashSet<String>, val url: String)

        val drafts = LinkedHashMap<String, Draft>()
        for (line in tsv.lineSequence()) {
            if (line.isBlank()) continue
            val columns = line.split('\t')
            if (columns.size < 4) continue
            val name = columns[1].trim()
            val licenses = columns[2].split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (name.isEmpty() || licenses.isEmpty()) continue
            val draft = drafts.getOrPut(name) { Draft(name, LinkedHashSet(), columns[3].trim()) }
            draft.licenses.addAll(licenses)
        }
        val used = hashSetOf(APP_ID)
        return drafts.values
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            .map { draft ->
                LicenseEntry(uniqueId(slug(draft.name), used), draft.name, draft.licenses.toList(), draft.url.ifEmpty { null })
            }
    }

    /** Lower case letters and digits of [name], other runs as one "-"; "library" when nothing is left. */
    internal fun slug(name: String): String {
        val text = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return text.ifEmpty { "library" }
    }

    private fun uniqueId(base: String, used: MutableSet<String>): String {
        var candidate = base
        var counter = 2
        while (!used.add(candidate)) candidate = "$base-${counter++}"
        return candidate
    }
}

/** Where the license data comes from; the app reads assets, tests read the files of the repository. */
interface LicenseSource {
    /** The text of `third_party.tsv`. */
    fun readList(): String

    /** The text of the license [spdx] (`licenses/<spdx>.txt`), null when there is none. */
    fun readText(spdx: String): String?
}

/** [LicenseSource] on the assets of the app. */
class AssetLicenseSource(private val assets: AssetManager) : LicenseSource {

    override fun readList(): String = read("$DIR/third_party.tsv")

    override fun readText(spdx: String): String? {
        // The id comes from our own list; the check keeps it a plain file name anyway.
        if (!SPDX_ID.matches(spdx)) return null
        return try {
            read("$DIR/$spdx.txt")
        } catch (_: FileNotFoundException) {
            null
        }
    }

    private fun read(path: String): String = assets.open(path).use { it.readBytes().toString(Charsets.UTF_8) }

    private companion object {
        const val DIR = "licenses"
        val SPDX_ID = Regex("[A-Za-z0-9.+-]+")
    }
}
