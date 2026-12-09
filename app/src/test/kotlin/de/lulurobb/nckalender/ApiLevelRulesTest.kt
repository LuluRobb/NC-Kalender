package de.lulurobb.nckalender

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertTrue

/**
 * minSdk is 33 and the app has no core library desugaring. Lint (NewApi) only covers the Android modules, but the pure
 * JVM modules (core, ical, ...) run inside the app as well, so this scan keeps Java members that Android only has
 * from API 34 or later out of the production sources of every module. The JVM modules also compile with
 * `-Xjdk-release=17` (their build files), which hides what JDK 18 and later added; this scan covers what is in JDK 17
 * but missing on Android 13 (java.time members of Java 9 that Android added in API 34, `Stream.toList()` of Java 16).
 *
 * Kotlin has extensions with the same names (`toList`, `reversed`, `removeFirst` on its own collections): they are not
 * flagged, only the Java spellings. Comment lines are skipped.
 */
class ApiLevelRulesTest {

    private class Rule(val regex: Regex, val hint: String)

    private val rules = listOf(
        Rule(Regex("""\bLocalDate\.ofInstant\b"""), "use instant.atZone(zone).toLocalDate()"),
        Rule(Regex("""\bLocalTime\.ofInstant\b"""), "use instant.atZone(zone).toLocalTime()"),
        Rule(Regex("""\bLocalDate\.EPOCH\b"""), "use LocalDate.ofEpochDay(0)"),
        Rule(Regex("""\.datesUntil\("""), "API 34; iterate with generateSequence or a loop"),
        Rule(Regex("""\.(toDaysPart|toHoursPart|toMinutesPart|toSecondsPart|toMillisPart|toNanosPart)\("""), "Duration part accessors are new on Android; compute from toMinutes() and the like"),
        Rule(Regex("""\.(parallelStream|stream)\(\).*\.toList\(\)"""), "Stream.toList() needs API 34; use collect(Collectors.toList()) or Kotlin sequences"),
        Rule(Regex("""\bStream\.of\(.*\.toList\(\)"""), "Stream.toList() needs API 34"),
        Rule(Regex("""\.(getFirst|getLast)\(\)"""), "SequencedCollection (API 35); use first() / last()"),
        Rule(Regex("""\bMath\.clamp\("""), "API 34; use coerceIn"),
    )

    private fun isComment(line: String): Boolean {
        val t = line.trimStart()
        return t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")
    }

    private fun offenders(source: String): List<String> = RepoFiles.modules.flatMap { module ->
        File(module, source).walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    if (isComment(line)) return@mapIndexedNotNull null
                    rules.firstOrNull { it.regex.containsMatchIn(line) }
                        ?.let { "${file.relativeTo(RepoFiles.root).invariantSeparatorsPath}:${index + 1}: ${line.trim()} (${it.hint})" }
                }
            }
            .toList()
    }

    @Test
    fun `production sources use no Java member newer than API 33`() {
        val found = offenders("src/main")
        assertTrue(found.isEmpty(), found.joinToString("\n"))
    }

    @Test
    fun `the rules would catch the known offenders`() {
        val samples = listOf(
            "val d = LocalDate.ofInstant(i, z)",
            "val t = LocalTime.ofInstant(i, z)",
            "val e = LocalDate.EPOCH",
            "start.datesUntil(end)",
            "d.toMinutesPart()",
            "list.stream().map { it }.toList()",
            "x.getFirst()",
        )
        for (sample in samples) assertTrue(rules.any { it.regex.containsMatchIn(sample) }, sample)
        assertTrue(rules.none { it.regex.containsMatchIn("val r = items.map { it }.toList().reversed()") })
        assertTrue(rules.none { it.regex.containsMatchIn("val q = ArrayDeque<Int>(); q.removeFirst(); q.addLast(1)") })
    }
}
