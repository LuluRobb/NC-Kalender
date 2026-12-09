package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.RepoFiles
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertTrue

/** No release code path may create the fake platform (it lives in `src/main` only for tests and the gallery). */
class FakeAppPlatformUsageTest {

    @Test
    fun `no main source creates a FakeAppPlatform`() {
        val main = File(RepoFiles.root, "app/src/main/kotlin")
        val offenders = main.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "FakeAppPlatform.kt" }
            .filter { file -> file.readLines().any { Regex("""\bFakeAppPlatform\s*\(""").containsMatchIn(it) && !it.trimStart().startsWith("*") && !it.trimStart().startsWith("//") } }
            .map { it.relativeTo(RepoFiles.root).invariantSeparatorsPath }
            .toList()
        assertTrue(offenders.isEmpty(), "FakeAppPlatform is created in main sources: $offenders")
    }
}
