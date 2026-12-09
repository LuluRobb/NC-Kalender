package de.lulurobb.nckalender

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertTrue

/**
 * minSdk is 33 and the app has no core library desugaring. Lint (NewApi) only covers the Android modules, but the pure
 * JVM modules (core, ical, ...) run inside the app as well, so this scan keeps the API 34 java.time members out of the
 * production sources of every module.
 */
class ApiLevelRulesTest {

    private val forbidden = listOf(
        "LocalDate.ofInstant" to "use instant.atZone(zone).toLocalDate()",
        "LocalDate.EPOCH" to "use LocalDate.ofEpochDay(0)",
    )

    @Test
    fun `production sources use no java time member newer than API 33`() {
        val offenders = RepoFiles.modules.flatMap { module ->
            File(module, "src/main").walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .flatMap { file ->
                    file.readLines().mapIndexedNotNull { index, line ->
                        forbidden.firstOrNull { (name, _) -> name in line }
                            ?.let { (name, hint) -> "${file.relativeTo(RepoFiles.root).invariantSeparatorsPath}:${index + 1}: $name ($hint)" }
                    }
                }
                .toList()
        }
        assertTrue(offenders.isEmpty(), offenders.joinToString("\n"))
    }
}
