package de.lulurobb.nckalender.ui.theme

import de.lulurobb.nckalender.RepoFiles
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertTrue

/**
 * Source scan for the press feedback convention: every `clickable`, `selectable` and `toggleable` gets the Material ripple
 * from the theme, so there is no app-wide indication of our own and a control that turns the indication off
 * (`indication = null`) must draw the ripple somewhere else with `.indication(`.
 */
class RippleConventionTest {

    private val sources: List<File> = File(RepoFiles.root, "app/src/main/kotlin").walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .toList()

    @Test
    fun `there are sources to scan`() {
        assertTrue(sources.size > 100, "found ${sources.size} files")
    }

    @Test
    fun `the grey press indication of the old design is gone`() {
        val offenders = sources.filter { file ->
            val text = file.readText()
            "PressIndication" in text || "LocalIndication provides" in text
        }
        assertTrue(offenders.isEmpty(), "Remove the own indication, the theme ripple applies: ${offenders.map { it.name }}")
    }

    @Test
    fun `a file that turns the indication off draws a ripple with indication`() {
        val offenders = sources.filter { file ->
            val text = file.readText()
            Regex("""indication\s*=\s*null""").containsMatchIn(text) && !text.contains(".indication(")
        }
        assertTrue(offenders.isEmpty(), "indication = null without a matching .indication( call: ${offenders.map { it.name }}")
    }
}
