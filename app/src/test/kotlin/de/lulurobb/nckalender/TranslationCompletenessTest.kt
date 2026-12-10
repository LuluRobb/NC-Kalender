package de.lulurobb.nckalender

import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every text of the German default resources has an English counterpart and the other way round (DA-04), in `:app` and
 * `:platform`: strings, plurals with the same quantities, string arrays with the same length, and the same placeholders.
 * Strings marked `translatable="false"` are not translated and must not appear in `values-en`.
 */
class TranslationCompletenessTest {

    private sealed interface Entry {
        data class Text(val value: String) : Entry
        data class Plural(val items: Map<String, String>) : Entry
        data class Array(val items: List<String>) : Entry
    }

    private data class Resources(val entries: Map<String, Entry>, val untranslatable: Set<String>)

    private fun read(dir: File): Resources {
        val entries = sortedMapOf<String, Entry>()
        val untranslatable = mutableSetOf<String>()
        val files = dir.listFiles { file -> file.name.startsWith("strings") && file.extension == "xml" }.orEmpty().sortedBy { it.name }
        for (file in files) {
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
            val nodes = root.childNodes
            for (i in 0 until nodes.length) {
                val node = nodes.item(i) as? Element ?: continue
                val name = node.getAttribute("name")
                if (node.getAttribute("translatable") == "false") {
                    untranslatable += name
                    continue
                }
                val entry = when (node.tagName) {
                    "string" -> Entry.Text(node.textContent)
                    "plurals" -> Entry.Plural(children(node).associate { it.getAttribute("quantity") to it.textContent })
                    "string-array" -> Entry.Array(children(node).map { it.textContent })
                    else -> continue
                }
                assertTrue(entries.put(name, entry) == null, "${file.name}: $name is defined twice")
            }
        }
        return Resources(entries, untranslatable)
    }

    private fun children(node: Element): List<Element> =
        (0 until node.childNodes.length).mapNotNull { node.childNodes.item(it) as? Element }

    /** The placeholders of a text as a sorted list, "%%" ignored: "%1$s", "%2$02d", "%d". */
    private fun placeholders(text: String): List<String> =
        Regex("%(\\d+\\$)?[-#+ 0,(]*\\d*[a-zA-Z]").findAll(text.replace("%%", "")).map { it.value }.sorted().toList()

    private fun check(moduleName: String) {
        val res = File(RepoFiles.root, "$moduleName/src/main/res")
        val de = read(File(res, "values"))
        val en = read(File(res, "values-en"))
        val problems = mutableListOf<String>()
        for (name in de.entries.keys - en.entries.keys) problems += "$moduleName: missing in values-en: $name"
        for (name in en.entries.keys - de.entries.keys) problems += "$moduleName: only in values-en: $name"
        for (name in en.untranslatable) problems += "$moduleName: values-en translates a translatable=false text: $name"
        for ((name, german) in de.entries) {
            val english = en.entries[name] ?: continue
            when {
                german is Entry.Text && english is Entry.Text -> if (placeholders(german.value) != placeholders(english.value)) {
                    problems += "$moduleName: placeholders differ in $name: ${german.value} / ${english.value}"
                }
                german is Entry.Plural && english is Entry.Plural -> {
                    if (german.items.keys != english.items.keys) problems += "$moduleName: quantities differ in $name"
                    for ((quantity, text) in german.items) {
                        val other = english.items[quantity] ?: continue
                        if (placeholders(text) != placeholders(other)) problems += "$moduleName: placeholders differ in $name ($quantity)"
                    }
                }
                german is Entry.Array && english is Entry.Array ->
                    if (german.items.size != english.items.size) problems += "$moduleName: array length differs in $name"
                else -> problems += "$moduleName: $name has another kind in values-en"
            }
        }
        assertTrue(problems.isEmpty(), "Translation problems (DA-04):\n" + problems.joinToString("\n"))
        assertTrue(de.entries.size > 20, "$moduleName: too few texts found, is the path right?")
    }

    @Test
    fun `app texts are complete in English`() = check("app")

    @Test
    fun `platform texts are complete in English`() = check("platform")

    @Test
    fun `the placeholder reader finds positional and plain placeholders`() {
        assertEquals(listOf("%1\$s", "%2\$02d"), placeholders("a %2\$02d b %1\$s 100 %%"))
        assertEquals(listOf("%d"), placeholders("%d Termine"))
    }

    @Test
    fun `the app offers German and English for the per-app language`() {
        // The list of languages is generated by AGP from values/ (default, resources.properties) and values-en.
        assertTrue("generateLocaleConfig = true" in File(RepoFiles.root, "app/build.gradle.kts").readText())
        assertTrue(File(RepoFiles.root, "app/src/main/res/values-en").isDirectory)
        assertTrue("unqualifiedResLocale=de" in File(RepoFiles.root, "app/src/main/res/resources.properties").readText())
    }
}
