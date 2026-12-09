package de.lulurobb.nckalender.ui.settings

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One paragraph of a license text, made for a narrow screen (10.5): [text] is the paragraph with its hard line breaks
 * joined, [indent] the nesting level 0 to 3 taken from the indentation of the original, [centered] marks the centred
 * headings of the GPL.
 */
data class LicenseBlock(val text: String, val indent: Int, val centered: Boolean)

/** The text of one license of an entry; [blocks] is empty and [missing] true when the asset does not exist. */
data class LicenseTextPart(val spdx: String, val blocks: List<LicenseBlock>, val missing: Boolean)

/** The list page: the app itself and the libraries. */
sealed interface LicenseListState {
    data object Loading : LicenseListState
    data class Ready(val app: LicenseEntry, val libraries: List<LicenseEntry>) : LicenseListState
    data object Failed : LicenseListState
}

/** The detail page of one entry with the texts of all its licenses. */
sealed interface LicenseDetailState {
    data object Loading : LicenseDetailState
    data class Ready(val entry: LicenseEntry, val texts: List<LicenseTextPart>) : LicenseDetailState
    data object NotFound : LicenseDetailState
    data object Failed : LicenseDetailState
}

/**
 * Loads the licenses page data (10.5): [list] parses the third party list, [detail] adds the license texts of one
 * entry. Reading and reflowing the texts (up to 35 KB) runs on [io]. The parsed list is kept, so the detail pages do
 * not read it again. [appName] is the name of the app's own entry.
 */
class LicensesModel(
    private val source: LicenseSource,
    private val appName: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()
    private var cached: List<LicenseEntry>? = null

    private suspend fun libraries(): List<LicenseEntry>? = mutex.withLock {
        cached ?: try {
            withContext(io) { LicenseCatalog.parse(source.readList()) }.also { cached = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun list(): LicenseListState {
        val libraries = libraries() ?: return LicenseListState.Failed
        return LicenseListState.Ready(LicenseCatalog.appEntry(appName), libraries)
    }

    suspend fun detail(id: String): LicenseDetailState {
        val libraries = libraries() ?: return LicenseDetailState.Failed
        val entry = if (id == LicenseCatalog.APP_ID) LicenseCatalog.appEntry(appName) else libraries.firstOrNull { it.id == id }
        if (entry == null) return LicenseDetailState.NotFound
        return try {
            val texts = withContext(io) {
                entry.licenses.map { spdx ->
                    val text = source.readText(spdx)
                    if (text == null) LicenseTextPart(spdx, emptyList(), missing = true) else LicenseTextPart(spdx, licenseBlocks(text), missing = false)
                }
            }
            LicenseDetailState.Ready(entry, texts)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            LicenseDetailState.Failed
        }
    }
}

private val RULE_LINE = Regex("^\\s*[=\\-]{3,}\\s*$")

/**
 * Splits a license text into paragraphs for a phone screen (10.5): blocks are separated by empty lines, the hard line
 * breaks inside a block are joined with a space (the texts are wrapped at about 72 characters), rule lines made of "="
 * or "-" are dropped. The indentation of the first line becomes a level of 0 to 3 (one level per four spaces); a first
 * line indented by more than 12 spaces is a centred heading. A line that ended early (under 50 characters) stays a
 * line of its own, so headings, terms and list items keep their shape.
 */
fun licenseBlocks(text: String): List<LicenseBlock> {
    val blocks = mutableListOf<LicenseBlock>()
    val current = mutableListOf<String>()

    fun flush() {
        if (current.isEmpty()) return
        val first = current.first()
        val lead = first.length - first.trimStart().length
        val lines = mutableListOf<String>()
        var previousLength = 0
        for (line in current) {
            val clean = line.trim()
            // A line that ended early was a real break (heading, term, list item), a long one was only wrapped.
            if (lines.isNotEmpty() && previousLength >= WRAP_FROM) lines[lines.lastIndex] = lines.last() + " " + clean else lines += clean
            previousLength = clean.length
        }
        val centered = lead > CENTER_FROM
        val indent = if (centered) 0 else (lead / SPACES_PER_LEVEL).coerceAtMost(MAX_INDENT)
        blocks += LicenseBlock(lines.joinToString("\n"), indent, centered)
        current.clear()
    }

    for (raw in text.replace("\r\n", "\n").split('\n')) {
        val line = raw.trimEnd()
        when {
            line.isBlank() -> flush()
            RULE_LINE.matches(line) -> Unit
            else -> current += line
        }
    }
    flush()
    return blocks
}

private const val CENTER_FROM = 12
private const val WRAP_FROM = 50
private const val SPACES_PER_LEVEL = 4
private const val MAX_INDENT = 3
