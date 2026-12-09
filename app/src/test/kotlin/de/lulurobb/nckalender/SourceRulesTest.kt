package de.lulurobb.nckalender

import java.io.File
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

/**
 * Rules for the sources of all modules, checked on the JVM (SE-02, no server address in the repository).
 *
 * - No android.util.Log, println or printStackTrace in src/main of any module: the app does no logging (SE-02).
 * - No http:// address and no host except example.org, invalid, github.com and api.github.com in sources and
 *   test data. XML namespace URIs and the license texts under assets/licenses are exempt.
 */
class SourceRulesTest {

    private val textExtensions = setOf("kt", "kts", "java", "xml", "json", "ics", "tsv", "txt", "properties", "md", "sq", "sqm", "pro")

    /** XML namespace URIs, no network access. */
    private val xmlNamespaceHosts = setOf("schemas.android.com", "www.w3.org")

    private val allowedHosts = setOf("github.com", "api.github.com", "example.org")

    private val loggingPattern = Regex("""android\.util\.Log\b|\bprintln\b|\bprintStackTrace\b""")

    private val urlPattern = Regex("""(https?)://([A-Za-z0-9.-]+)""")

    /** All text files under src of every module, without build output and the license texts. */
    private fun sourceFiles(sourceSet: String? = null): List<File> =
        RepoFiles.modules.flatMap { module ->
            val dir = File(module, if (sourceSet == null) "src" else "src/$sourceSet")
            dir.walkTopDown()
                .filter { it.isFile && it.extension in textExtensions }
                .filterNot { file -> file.invariantSeparatorsPath.contains("/assets/licenses/") }
                // This file names the forbidden patterns itself.
                .filterNot { it.name == "SourceRulesTest.kt" }
                .toList()
        }

    private fun relative(file: File): String = file.relativeTo(RepoFiles.root).invariantSeparatorsPath

    private fun hostAllowed(host: String): Boolean =
        host in allowedHosts || host.endsWith(".example.org") || host == "invalid" || host.endsWith(".invalid")

    @Test
    fun `the scan finds the modules and sources`() {
        val names = RepoFiles.modules.map { it.name }
        assertTrue(names.containsAll(listOf("app", "core", "ical", "model", "platform", "remote", "store", "viewlogic")), "modules: $names")
        assertTrue(sourceFiles("main").isNotEmpty(), "no main sources found")
    }

    @Test
    fun `main sources do not log or print`() {
        val violations = sourceFiles("main")
            .filter { it.extension == "kt" || it.extension == "java" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    if (loggingPattern.containsMatchIn(line)) "${relative(file)}:${index + 1}: ${line.trim()}" else null
                }
            }
        assertTrue(violations.isEmpty(), "Logging or printing in main sources (SE-02):\n" + violations.joinToString("\n"))
    }

    @Test
    fun `sources and test data contain no cleartext address and no foreign host`() {
        val violations = sourceFiles().flatMap { file ->
            file.readLines().flatMapIndexed { index, line ->
                urlPattern.findAll(line).mapNotNull { match ->
                    val scheme = match.groupValues[1]
                    val host = match.groupValues[2].trimEnd('.').lowercase()
                    val ok = if (host in xmlNamespaceHosts) true else scheme == "https" && hostAllowed(host)
                    if (ok) null else "${relative(file)}:${index + 1}: ${match.value}"
                }.toList()
            }
        }
        assertTrue(violations.isEmpty(), "Forbidden address (only https to example.org, invalid, github.com):\n" + violations.joinToString("\n"))
    }
}
