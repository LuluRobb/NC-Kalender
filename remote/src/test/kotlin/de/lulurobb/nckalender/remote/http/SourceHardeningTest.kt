package de.lulurobb.nckalender.remote.http

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * SE-01 must not rest on one interceptor: nothing in the production sources of this module may weaken the platform's
 * TLS checks. The test-only client that trusts the test certificates lives in `src/test`, outside these paths.
 */
class SourceHardeningTest {

    private val forbidden = listOf("TrustManager", "hostnameVerifier", "sslSocketFactory", "CLEARTEXT", "HostnameVerifier", "SSLContext")

    private fun mainSources(): List<File> {
        // Gradle runs the tests with the module directory as working directory.
        val dir = listOf(File("src/main"), File("remote/src/main")).firstOrNull { it.isDirectory }
            ?: error("src/main of the module not found from ${File(".").absolutePath}")
        return dir.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "java") }.toList()
    }

    @Test
    fun `the scan sees the production sources`() {
        assertTrue(mainSources().any { it.name == "OkHttpFactory.kt" })
    }

    @Test
    fun `production sources contain no way to weaken TLS`() {
        val hits = mainSources().flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                forbidden.firstOrNull { line.contains(it) }?.let { "${file.name}:${index + 1}: $it" }
            }
        }
        assertTrue(hits.isEmpty(), "TLS weakening found in production sources:\n" + hits.joinToString("\n"))
    }
}
