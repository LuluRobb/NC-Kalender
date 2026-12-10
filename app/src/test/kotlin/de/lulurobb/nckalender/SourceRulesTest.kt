package de.lulurobb.nckalender

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Rules for the sources of all modules, checked on the JVM (SE-02, no server address in the repository).
 *
 * - No logging or printing in src/main of any module (SE-02).
 * - No address with any scheme except https to example.org (and subdomains), anything.invalid, github.com,
 *   api.github.com and the two OpenStreetMap services of the map (tiles.openfreemap.org, nominatim.openstreetmap.org, exact
 *   host names, no subdomains, TE-03); XML namespace URIs of schemas.android.com and www.w3.org are exempt. No IP literals
 *   (IPv4 in private ranges or with a port, IPv6) and no host names of private networks (.lan, .local,
 *   .internal, .home, .fritz.box).
 * - Scanned: all modules (sources, test data, module build files), the root build files, the version
 *   catalog, tools/ and .github/. Not scanned: build output, the wrapper properties, and the local recordings of
 *   the live check suite ([SourceRules.ignoredDirectories]): they are gitignored, never part of the repository, and
 *   by nature hold the real server's answers. A test makes sure every skipped folder stays in .gitignore.
 *
 * In test sources (src/test, src/androidTest) the loopback address 127.0.0.1 and localhost are allowed, and
 * the allowed hosts (example.org and subdomains, *.invalid, github.com, api.github.com, tiles.openfreemap.org, nominatim.openstreetmap.org) are allowed with any scheme, so negative test
 * inputs (an http or ftp address) are possible. Production sources stay strict.
 *
 * Exempt are exactly the paths in [SourceRules.exemptFiles] (this file, which names the forbidden patterns,
 * and the license texts) and [SourceRules.hostExemptFiles] (the project addresses of the licenses page).
 * Addresses built at run time (for example from a mock web server) are not visible to the scan.
 */
class SourceRulesTest {

    private val root = RepoFiles.root

    private fun relative(file: File): String = file.relativeTo(root).invariantSeparatorsPath

    /** All text files the rules apply to, without the exact exempt paths. */
    private fun scannedFiles(): List<File> {
        val files = mutableListOf<File>()
        SourceRules.rootFiles.map { File(root, it) }.filter { it.isFile }.forEach { files += it }
        val dirs = RepoFiles.modules + listOf(File(root, "tools"), File(root, ".github"))
        dirs.filter { it.isDirectory }.forEach { dir ->
            dir.walkTopDown()
                .onEnter { it.name !in SourceRules.skippedDirectories && relative(it) !in SourceRules.ignoredDirectories }
                .filter { it.isFile }
                .forEach { files += it }
        }
        return files
            .filter { it.extension in SourceRules.textExtensions }
            .filterNot { relative(it) in SourceRules.exemptFiles }
    }

    private fun violationsOf(check: (File, Int, String) -> List<String>): List<String> =
        scannedFiles().flatMap { file ->
            file.readLines().flatMapIndexed { index, line ->
                check(file, index, line).map { "${relative(file)}:${index + 1}: $it" }
            }
        }

    @Test
    fun `the scan covers modules, root build files, catalog and tools`() {
        val names = RepoFiles.modules.map { it.name }
        assertTrue(names.containsAll(listOf("app", "core", "ical", "model", "platform", "remote", "store", "viewlogic")), "modules: $names")
        val scanned = scannedFiles().map { relative(it) }
        for (expected in listOf("build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradle/libs.versions.toml", "tools/gradle-locked.sh", "app/build.gradle.kts", "app/src/main/AndroidManifest.xml")) {
            assertTrue(expected in scanned, "$expected is not scanned")
        }
        assertTrue(SourceRules.exemptFiles.all { File(root, it).isFile }, "an exempt path does not exist (typo?)")
    }

    @Test
    fun `skipped local folders are gitignored and so never committed`() {
        val ignore = File(root, ".gitignore").readLines().map { it.trim() }
        for (dir in SourceRules.ignoredDirectories) {
            assertTrue("$dir/" in ignore || "/$dir/" in ignore, "$dir is skipped by the scan but not listed in .gitignore")
            assertTrue(scannedFiles().none { relative(it).startsWith("$dir/") }, "$dir is scanned")
        }
    }

    @Test
    fun `no recorded servercheck answer is tracked by git`() {
        // Recordings come from a real server and are reviewed by hand before anything of them is kept: none may be committed.
        val tracked = try {
            val process = ProcessBuilder("git", "ls-files", "servercheck/recorded").directory(root).redirectErrorStream(true).start()
            val out = process.inputStream.bufferedReader().readText()
            if (process.waitFor() != 0) null else out
        } catch (_: java.io.IOException) {
            null
        }
        org.junit.jupiter.api.Assumptions.assumeTrue(tracked != null, "git is not available here")
        assertEquals("", tracked!!.trim(), "recorded servercheck files are tracked by git")
    }

    @Test
    fun `main sources do not log or print`() {
        val violations = scannedFiles()
            .filter { (it.extension == "kt" || it.extension == "java") && relative(it).contains("/src/main/") }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    SourceRules.loggingViolation(line)?.let { "${relative(file)}:${index + 1}: $it" }
                }
            }
        assertTrue(violations.isEmpty(), "Logging or printing in main sources (SE-02):\n" + violations.joinToString("\n"))
    }

    @Test
    fun `ui sources hold no user-visible text literal (DA-03)`() {
        val violations = scannedFiles()
            .filter { it.extension == "kt" && relative(it).startsWith("app/src/main/kotlin/") && relative(it).contains("/ui/") }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    SourceRules.visibleTextViolation(line)?.let { "${relative(file)}:${index + 1}: $it" }
                }
            }
        assertTrue(violations.isEmpty(), "Text literal in UI code, move it to strings_*.xml (DA-03):\n" + violations.joinToString("\n"))
    }

    @Test
    fun `the text literal rule finds texts and lets symbols and labels pass`() {
        val bad = listOf(
            """Text("Speichern")""", """Text(text = "Abbrechen", color = c)""", """Icon(x, contentDescription = "Zurück")""",
            """title = "Termin"""", """placeholder = "Titel"""", """Text("Heute: ${'$'}count Termine")""", """label = "Beginn"""",
        )
        bad.forEach { assertTrue(SourceRules.visibleTextViolation(it) != null, "not found: $it") }
        val ok = listOf(
            """Text("-")""", """Text("+")""", """Text("·")""", """Text("${'$'}{a}:${'$'}b")""", """Icon(x, contentDescription = null)""",
            """val t = animateFloat(label = "calendar-page")""", """Text(stringResource(R.string.save))""", """Text("")""",
            """// Text("Beispiel")""", """ * Text("Beispiel")""",
        )
        ok.forEach { assertEquals(null, SourceRules.visibleTextViolation(it), it) }
    }

    @Test
    fun `sources and test data contain no foreign address`() {
        val violations = violationsOf { file, _, line ->
            SourceRules.urlViolations(line, hostCheck = relative(file) !in SourceRules.hostExemptFiles, testSource = SourceRules.isTestSource(relative(file)))
        }
        assertTrue(violations.isEmpty(), "Forbidden address (only https to example.org, invalid, github.com):\n" + violations.joinToString("\n"))
    }

    @Test
    fun `sources and test data contain no IP literal`() {
        val violations = violationsOf { file, _, line -> SourceRules.ipViolations(line, testSource = SourceRules.isTestSource(relative(file))) }
        assertTrue(violations.isEmpty(), "IP literal found:\n" + violations.joinToString("\n"))
    }

    @Test
    fun `sources and test data contain no private network host name`() {
        val violations = violationsOf { file, _, line -> SourceRules.privateHostViolations(line, quotedOnly = file.extension in SourceRules.codeExtensions) }
        assertTrue(violations.isEmpty(), "Private network host name found:\n" + violations.joinToString("\n"))
    }

    // The rules themselves, on sample lines.

    @Test
    fun `urls with the planned hosts pass`() {
        val ok = listOf(
            """val a = "https://nextcloud.example.org/remote.php/dav""",
            """url = "HTTPS://Nextcloud.Example.ORG/"; """,
            """see https://api.github.com/repos/x/y/releases/latest.""",
            """const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"""",
            """val api = "https://nominatim.openstreetmap.org/".toHttpUrl()""",
            """xmlns:android="http://schemas.android.com/apk/res/android"""",
            """xmlns="HTTP://www.w3.org/2000/svg"""",
            """"https://anything.invalid/path"""",
            """startsWith("https://")""",
            """val u = "https://${'$'}host/x"""",
            """val u = "http://${'$'}{server.hostName}:${'$'}{server.port}/"""",
            """file:///C:/temp/x.ics""",
            """server.url = https\://nextcloud.example.org/""",
            """val u = "${'$'}plain://cloud.example.org"""",
        )
        ok.forEach { assertEquals(emptyList(), SourceRules.urlViolations(it), it) }
    }

    @Test
    fun `a host followed by a string template is judged by the host`() {
        val ok = listOf(
            """val u = "https://cloud.example.org${'$'}href"""",
            """val u = "https://cloud.example.org${'$'}{base}"""",
            """val u = "https://cloud.example.org${'$'}{base}/remote.php/dav/"""",
            """val u = "https://${'$'}{host}.example.org/x"""",
            """val u = "https://cloud.example.org:8443${'$'}path"""",
        )
        ok.forEach { assertEquals(emptyList(), SourceRules.urlViolations(it), it) }
        val bad = listOf(
            """val u = "https://cloud.mydomain.de${'$'}href"""",
            """val u = "https://cloud.mydomain.de${'$'}{base}"""",
            """val u = "http://cloud.example.org${'$'}href"""",
        )
        bad.forEach { assertTrue(SourceRules.urlViolations(it).isNotEmpty(), "not found: $it") }
    }

    @Test
    fun `the DAV namespace identifiers pass over http`() {
        val ok = listOf(
            """const val CS = "http://calendarserver.org/ns/"""",
            """<d:x xmlns:cs="http://calendarserver.org/ns/"/>""",
            """<d:x xmlns:oc="http://owncloud.org/ns">""",
            """"http://nextcloud.com/ns"""",
            """"http://apple.com/ns/ical/"""",
            """"http://sabredav.org/ns"""",
            """>http://owncloud.org/ns</""",
            """The namespace is http://owncloud.org/ns.""",
            """const val SYNC = "http://sabre.io/ns/sync/"""",
            """"http://sabre.io/ns/sync/1234"""",
            """"http://sabre.io/ns/sync/${'$'}n"""",
            """"http://sabre.io/ns/sync/${'$'}{token}"""",
            """"HTTP://OwnCloud.org/ns"""",
            """const val RELAXED = "http://xmlpull.org/v1/doc/features.html#relaxed"""",
            """"http://xmlpull.org/v1/doc/features.html#process-namespaces"""",
        )
        ok.forEach { assertEquals(emptyList(), SourceRules.urlViolations(it), it) }
        ok.forEach { assertEquals(emptyList(), SourceRules.urlViolations(it, testSource = true), it) }
    }

    @Test
    fun `other forms of the DAV namespaces and other hosts are still found`() {
        val bad = listOf(
            """"http://owncloud.org/ns/extra"""",
            """"http://owncloud.org/nsx"""",
            """"http://owncloud.org/ns/"""",
            """"http://owncloud.org/"""",
            """"https://owncloud.org/ns"""",
            """"http://calendarserver.org/ns"""",
            """"http://calendarserver.org/ns/x"""",
            """"http://calendarserver.org/other"""",
            """"http://nextcloud.com/ns/"""",
            """"http://nextcloud.com/"""",
            """"http://apple.com/ns/ical"""",
            """"http://apple.com/ns/ical/x"""",
            """"http://sabredav.org/ns/x"""",
            """"http://sabre.io/ns/other"""",
            """"http://sabre.io/ns/sync"""",
            """"http://sabre.io/ns/syncx"""",
            """"http://evil.org/ns"""",
            """"http://owncloud.org.evil.com/ns"""",
            """"http://user@owncloud.org/ns"""",
            """"http://xmlpull.org/v1/doc/features.html"""",
            """"http://xmlpull.org/v1/doc/features.html#"""",
            """"http://xmlpull.org/v1/doc/features.html#a/b"""",
            """"http://xmlpull.org/v1/doc/features.html#relaxed_x"""",
            """"http://xmlpull.org/v1/doc/properties.html#relaxed"""",
            """"http://xmlpull.org/"""",
            """"https://xmlpull.org/v1/doc/features.html#relaxed"""",
            """"http://evil.org/v1/doc/features.html#relaxed"""",
        )
        bad.forEach { assertTrue(SourceRules.urlViolations(it).isNotEmpty(), "not found: $it") }
    }

    @Test
    fun `urls with other schemes or hosts are found`() {
        val bad = listOf(
            """"http://nextcloud.example.org/"""",
            """"HTTP://nextcloud.example.org/"""",
            """"https://cloud.mydomain.de/"""",
            """"https://example.org.evil.com/"""",
            """"http://tiles.openfreemap.org/"""",
            """"https://evil.openfreemap.org/"""",
            """"https://tiles.openfreemap.org.evil.com/"""",
            """"https://openstreetmap.org/"""",
            """"https://tile.openstreetmap.org/"""",
            """"http://nominatim.openstreetmap.org/"""",
            """"ws://nextcloud.example.org/socket"""",
            """"ftp://files.example.org/x"""",
            """"smb://nas.example.org/share"""",
            """"https://user:secret@nextcloud.example.org@evil.com/"""",
            """"https://[::1]:8443/"""",
            """base=https\://cloud.mydomain.de/""",
            """"https:\/\/cloud.mydomain.de\/dav"""",
        )
        bad.forEach { assertTrue(SourceRules.urlViolations(it).isNotEmpty(), "not found: $it") }
    }

    @Test
    fun `license project addresses only need https`() {
        assertEquals(emptyList(), SourceRules.urlViolations("x\thttps://square.github.io/okhttp/", hostCheck = false))
        assertTrue(SourceRules.urlViolations("x\thttp://square.github.io/okhttp/", hostCheck = false).isNotEmpty())
    }

    @Test
    fun `ip literals are found but version numbers pass`() {
        val bad = listOf(
            """"192.168.1.20"""", """host=10.0.0.5""", """"127.0.0.1"""", """172.16.4.4""", """169.254.1.1""",
            """"93.184.216.34:8443"""", """[fe80::1]""", """[::1]""", """2001:0db8:85a3:0000:0000:8a2e:0370:7334""",
        )
        bad.forEach { assertTrue(SourceRules.ipViolations(it).isNotEmpty(), "not found: $it") }
        val ok = listOf(
            """sqlite-jdbc 3.53.4.0""", """sqliteJdbc = "3.53.4.0"""", """composeBom = "2026.09.00"""", """PRODID:-//Example//Cal 1.2.3.4//EN""",
            """at 10:30:00 and 12:00:00""", """val ref = String::length""", """1.2.3.4.5""", """version 300.1.1.1""",
        )
        ok.forEach { assertEquals(emptyList(), SourceRules.ipViolations(it), it) }
    }

    @Test
    fun `private network host names are found but packages and coordinates pass`() {
        val bad = listOf(
            """"nas.lan"""", """host = "cloud.home"""", """ORGANIZER:mailto:me@server.local""", """"box.fritz.box"""", """"fritz.box"""", """"db.internal:5432"""",
        )
        bad.forEach { assertTrue(SourceRules.privateHostViolations(it, quotedOnly = false).isNotEmpty(), "not found: $it") }
        val ok = listOf(
            """System.getProperty("user.home")""", """import okhttp3.internal.publicsuffix.PublicSuffix""",
            """package de.lulurobb.nckalender.home""", """implementation("org.dmfs:lib-recur:0.17.1")""", """ui.home.Screen""",
            """@kotlin.internal.InlineOnly""",
        )
        ok.forEach { assertEquals(emptyList(), SourceRules.privateHostViolations(it, quotedOnly = false), it) }
        // In code, only text inside a string literal counts.
        assertEquals(emptyList(), SourceRules.privateHostViolations("val x = state.internal", quotedOnly = true))
        assertTrue(SourceRules.privateHostViolations("val x = \"state.internal\"", quotedOnly = true).isNotEmpty())
    }

    @Test
    fun `test sources may use loopback, localhost and example hosts with any scheme`() {
        val lines = listOf(
            """"ftp://cloud.example.org"""", """"http://cloud.example.org/x"""", """"ws://a.invalid/"""",
            """"http://localhost:8080/"""", """url(host = "127.0.0.1")""", """SAN=dns:localhost,ip:127.0.0.1""",
        )
        lines.forEach {
            assertEquals(emptyList(), SourceRules.urlViolations(it, testSource = true), it)
            assertEquals(emptyList(), SourceRules.ipViolations(it, testSource = true), it)
        }
        // The same lines are not allowed in production sources.
        assertTrue(SourceRules.urlViolations(""""ftp://cloud.example.org"""").isNotEmpty())
        assertTrue(SourceRules.urlViolations(""""http://localhost:8080/"""").isNotEmpty())
        assertTrue(SourceRules.ipViolations("""url(host = "127.0.0.1")""").isNotEmpty())
        // Other hosts and other addresses stay forbidden in test sources.
        assertTrue(SourceRules.urlViolations(""""http://cloud.mydomain.de/"""", testSource = true).isNotEmpty())
        assertTrue(SourceRules.ipViolations(""""192.168.1.20"""", testSource = true).isNotEmpty())
    }

    @Test
    fun `test source paths are recognized`() {
        assertTrue(SourceRules.isTestSource("remote/src/test/kotlin/A.kt"))
        assertTrue(SourceRules.isTestSource("app/src/androidTest/kotlin/A.kt"))
        assertEquals(false, SourceRules.isTestSource("remote/src/main/kotlin/A.kt"))
        assertEquals(false, SourceRules.isTestSource("remote/build.gradle.kts"))
    }

    @Test
    fun `logging patterns are found`() {
        val bad = listOf(
            "import android.util.Log", "android.util.Log.d(\"x\", \"y\")", "println(value)", "print(value)", "System.out.println(x)", "System.err.print(x)",
            "e.printStackTrace()", "import java.util.logging.Logger", "Timber.d(\"x\")", "Log.w(TAG, \"x\")",
        )
        bad.forEach { assertTrue(SourceRules.loggingViolation(it) != null, "not found: $it") }
        val ok = listOf("val blueprint = 1", "fun footprint() = 2", "val login = 3", "catalog.size")
        ok.forEach { assertEquals(null, SourceRules.loggingViolation(it), it) }
    }
}

/** The patterns and lists behind [SourceRulesTest]. */
internal object SourceRules {

    val textExtensions = setOf(
        "kt", "kts", "java", "xml", "json", "ics", "tsv", "txt", "properties", "md", "pro",
        "yml", "yaml", "html", "sh", "toml", "gradle", "svg", "sql", "sq", "sqm", "csv",
    )

    /** Extensions where a host name only counts inside a string literal, because identifiers look like host names. */
    val codeExtensions = setOf("kt", "kts", "java", "gradle")

    /** Files of the repository root that are scanned (the wrapper properties hold the Gradle download address and are not). */
    val rootFiles = listOf("build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradle/libs.versions.toml")

    /** Folders that never hold sources. */
    val skippedDirectories = setOf("build", ".gradle", ".kotlin", ".idea", ".cxx")

    /** Local, gitignored folders (relative to the root) that are not scanned: the recordings of the live check suite. */
    val ignoredDirectories = setOf("servercheck/recorded")

    /** Fully exempt, exact paths: this file (it names the forbidden patterns) and the license texts (they hold addresses). */
    val exemptFiles = setOf(
        "app/src/test/kotlin/de/lulurobb/nckalender/SourceRulesTest.kt",
        "app/src/main/assets/licenses/GPL-3.0.txt",
        "app/src/main/assets/licenses/Apache-2.0.txt",
        "app/src/main/assets/licenses/MPL-2.0.txt",
        "app/src/main/assets/licenses/LicenseRef-MapLibre-Native.txt",
        "app/src/main/assets/licenses/LicenseRef-MapLibre-Gestures.txt",
    )

    /** Exempt from the host allow-list only (still https only): the project addresses of the licenses page. */
    val hostExemptFiles = setOf("app/src/main/assets/licenses/third_party.tsv")

    private val xmlNamespaceHosts = setOf("schemas.android.com", "www.w3.org")
    private val allowedHosts = setOf(
        "github.com", "api.github.com", "example.org",
        // The map of the event form (TE-03): exact host names only, no subdomain rule.
        // www.openstreetmap.org is only the copyright page behind the attribution, opened in the browser.
        "tiles.openfreemap.org", "nominatim.openstreetmap.org", "www.openstreetmap.org",
    )

    /** Schemes that do not reach a network host. */
    private val localSchemes = setOf("file", "content", "intent", "android-app", "jar", "jrt", "resource", "classpath")

    private const val DOLLAR = "\$"

    /**
     * Scheme and authority. The host ends at a delimiter or at a string template (a dollar sign or a brace),
     * so cloud.example.org followed by a template is the host cloud.example.org.
     */
    private val urlPattern = Regex("""(?i)(?<![A-Za-z0-9+.$-])([a-z][a-z0-9+.-]*)://([^\s/"'<>)\\,;|?#`{%$DOLLAR]*)""")

    /**
     * Identifiers that look like addresses but are names: the XML namespaces of WebDAV and CalDAV servers and the
     * XmlPull parser feature names (http://xmlpull.org/v1/doc/features.html# plus a feature name). Nothing is
     * contacted, so they are allowed over http in all modules. Matched exactly: only the listed forms; the sync
     * token prefix may be followed by the token itself.
     */
    private val davNamespaceIdentifier = Regex(
        """(?i)http://(?:calendarserver\.org/ns/|owncloud\.org/ns|nextcloud\.com/ns|apple\.com/ns/ical/|sabredav\.org/ns|sabre\.io/ns/sync/[A-Za-z0-9._{}$DOLLAR-]*|xmlpull\.org/v1/doc/features\.html#[A-Za-z0-9-]+)(?![A-Za-z0-9_/-]|\.[A-Za-z0-9])""",
    )

    private const val OCTET = "(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)"

    /** Four octets, not part of a longer number, name or version (1.2.3.4.5), with an optional port. */
    private val ipv4Pattern = Regex("""(?<![\w.-])($OCTET(?:\.$OCTET){3})(?![\w-])(?!\.\d)(:\d{1,5})?""")

    private val ipv6BracketPattern = Regex("""\[[0-9A-Fa-f]{0,4}(?::[0-9A-Fa-f]{0,4}){2,7}]""")
    private val ipv6FullPattern = Regex("""(?<![\w:])(?:[0-9A-Fa-f]{1,4}:){7}[0-9A-Fa-f]{1,4}(?![\w:])""")

    private val privateHostPattern = Regex(
        """(?i)(?<![\w.-])((?:(?:[a-z0-9-]+\.)+(?:lan|local|internal|home)|(?:[a-z0-9-]+\.)*fritz\.box))(?![\w-])(?!\.[a-z])""",
    )

    /** System property names that end in .home. */
    private val notHostNames = setOf("user.home", "java.home", "gradle.user.home", "android.home", "org.gradle.java.home")

    private val loggingPatterns = listOf(
        Regex("""android\.util\.Log\b"""),
        Regex("""\bLog\.(?:v|d|i|w|e|wtf)\s*\("""),
        Regex("""\bprintln\b"""),
        Regex("""\bprint\s*\("""),
        Regex("""\bSystem\.(?:out|err)\b"""),
        Regex("""\bprintStackTrace\b"""),
        Regex("""java\.util\.logging"""),
        Regex("""\bTimber\b"""),
    )

    /** True for files under src/test or src/androidTest of a module. */
    fun isTestSource(relativePath: String): Boolean =
        relativePath.contains("/src/test/") || relativePath.contains("/src/androidTest/")

    private fun hostAllowed(host: String): Boolean =
        host in allowedHosts || host.endsWith(".example.org") || host == "invalid" || host.endsWith(".invalid")

    /** Undo the escaping of .properties files and JSON so that https\:// and https:\/\/ are seen as addresses. */
    private fun unescape(line: String): String = line.replace("\\:", ":").replace("\\/", "/")

    /** Problems of all addresses with a scheme in [rawLine]. With [hostCheck] false only the scheme is checked. */
    fun urlViolations(rawLine: String, hostCheck: Boolean = true, testSource: Boolean = false): List<String> =
        unescape(rawLine).let { line ->
            urlPattern.findAll(line).mapNotNull { match ->
                val scheme = match.groupValues[1].lowercase()
                val problem = when {
                    scheme in localSchemes -> null
                    davNamespaceIdentifier.matchAt(line, match.range.first) != null -> null
                    else -> urlProblem(scheme, match.groupValues[2], hostCheck, testSource)
                }
                problem?.let { "${match.value}: $it" }
            }.toList()
        }

    private fun urlProblem(scheme: String, authority: String, hostCheck: Boolean, testSource: Boolean): String? {
        // Nothing yet, or a placeholder filled in at run time (for example a mock web server address).
        if (authority.isEmpty() || authority.first() in charArrayOf('$', '{', '%', '<')) return null
        if (authority.startsWith("[")) return "IPv6 literal"
        val host = authority.substringAfterLast('@').substringBefore(':').trimEnd('.').lowercase()
        if (testSource && (host == "localhost" || hostAllowed(host))) return null
        if (hostCheck && host in xmlNamespaceHosts) {
            return if (scheme == "http" || scheme == "https") null else "scheme $scheme"
        }
        if (scheme != "https") return "only https is allowed, found $scheme"
        if (hostCheck && !hostAllowed(host)) return "host $host is not allowed"
        return null
    }

    private fun isPrivateOrLocal(ip: String): Boolean {
        val parts = ip.split('.').map { it.toInt() }
        return parts[0] == 10 || parts[0] == 127 || ip == "0.0.0.0" ||
            (parts[0] == 169 && parts[1] == 254) ||
            (parts[0] == 192 && parts[1] == 168) ||
            (parts[0] == 172 && parts[1] in 16..31) ||
            (parts[0] == 100 && parts[1] in 64..127)
    }

    /**
     * IPv4 addresses in private or local ranges or with a port, and IPv6 literals. A public IPv4 address
     * without a port is not reported: four-part version numbers look the same.
     */
    fun ipViolations(rawLine: String, testSource: Boolean = false): List<String> {
        val line = unescape(rawLine)
        val v4 = ipv4Pattern.findAll(line)
            .filter { !(testSource && it.groupValues[1] == "127.0.0.1") }
            .filter { it.groupValues[2].isNotEmpty() || isPrivateOrLocal(it.groupValues[1]) }
            .map { "IPv4 address ${it.value}" }
        val v6 = (ipv6BracketPattern.findAll(line) + ipv6FullPattern.findAll(line)).map { "IPv6 literal ${it.value}" }
        return (v4 + v6).toList()
    }

    /**
     * Host names of private networks. With [quotedOnly] (source code) only text inside a string literal counts,
     * because identifiers such as state.internal look the same.
     */
    fun privateHostViolations(rawLine: String, quotedOnly: Boolean): List<String> {
        val trimmed = rawLine.trimStart()
        if (trimmed.startsWith("package ") || trimmed.startsWith("import ")) return emptyList()
        return privateHostPattern.findAll(rawLine)
            .filter { it.groupValues[1].lowercase() !in notHostNames }
            .filter { !quotedOnly || rawLine.substring(0, it.range.first).count { c -> c == '"' } % 2 == 1 }
            .map { "private host name ${it.value}" }
            .toList()
    }

    /** A string literal handed to a call or argument that prints it: `Text("..")`, `contentDescription = ".."`, `title = ".."` and alike. */
    private val visibleTextPattern = Regex(
        """(?:\bText\(\s*(?:text\s*=\s*)?|\b(contentDescription|label|title|text|placeholder|description|hint|subtitle|supportingText)\s*=\s*)"((?:[^"\\]|\\.)*)"""",
    )

    private val templatePart = Regex("""\$\{[^}]*}|\$[A-Za-z_]\w*""")

    /** Texts that may stay in code although they contain letters (format-only strings); none needed so far. */
    val allowedLiterals = emptySet<String>()

    /**
     * A user-visible text literal in [line] of UI code (DA-03), or null. Symbols, templates without words and the
     * lower-case technical names of animation labels (`label = "calendar-page"`) pass; comments are skipped.
     */
    fun visibleTextViolation(line: String): String? {
        val trimmed = line.trimStart()
        if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) return null
        for (match in visibleTextPattern.findAll(line)) {
            val literal = match.groupValues[2]
            val words = literal.replace(templatePart, "")
            if (words.none { it.isLetter() } || literal in allowedLiterals) continue
            if (match.groupValues[1] == "label" && Regex("[a-z][A-Za-z-]*").matches(literal)) continue
            return "text literal \"$literal\""
        }
        return null
    }

    /** The first logging or printing pattern found in [line], or null. */
    fun loggingViolation(line: String): String? =
        loggingPatterns.firstOrNull { it.containsMatchIn(line) }?.let { "logging or printing (${line.trim()})" }
}
