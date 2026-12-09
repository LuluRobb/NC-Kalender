package de.lulurobb.nckalender.remote.github

import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.HostPolicy
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.okValue
import de.lulurobb.nckalender.remote.testFactory
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Update check against a local mock that stands in for api.github.com (UP-01, UP-04, SE-03, architektur 10.3, 7.12). */
class GitHubReleasesApiTest {

    private val userAgent = "NC Kalender/0.1.0 (Android 15; Test)"
    private val downloadBase = "https://github.com/example-owner/example-repo/releases/download/v0.2.0"

    /** The host name `localhost` and the GitHub hosts are allowed; the loopback IP of the same mock counts as a foreign host. */
    private val localOnly = HostPolicy { it == "localhost" || GitHubHostPolicy.allows(it) }

    private fun asset(name: String, url: String = "$downloadBase/$name") =
        """{"name":"$name","size":12345678,"browser_download_url":"$url","content_type":"application/vnd.android.package-archive"}"""

    private fun release(vararg assets: String, extra: String = "") =
        """{"tag_name":"v0.2.0","name":"0.2.0","draft":false,"prerelease":false$extra,""" +
            """"html_url":"https://github.com/example-owner/example-repo/releases/tag/v0.2.0",""" +
            """"published_at":"2026-12-01T10:00:00Z","assets":[${assets.joinToString(",")}]}"""

    private fun api(server: TestServer, host: String = "localhost", now: () -> java.time.Instant = java.time.Instant::now) =
        testFactory(userAgent = userAgent, githubApi = server.url("/", host), githubHosts = localOnly, now = now).gitHubReleasesApi()

    private fun failed(issue: String) = DavResult.Failed(RemoteFailure.Protocol(issue))

    @Test
    fun `a release with one apk gives the tag and the apk asset`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, release(asset("nc-kalender-0.2.0.apk"), asset("checksums.txt")))

            val latest = api(server).latest("example-owner/example-repo").okValue()!!

            assertEquals("v0.2.0", latest.tagName)
            assertEquals("2026-12-01T10:00:00Z", latest.publishedAt)
            assertEquals("https://github.com/example-owner/example-repo/releases/tag/v0.2.0", latest.htmlUrl)
            assertEquals(2, latest.assets.size)
            assertEquals(ReleaseAsset("nc-kalender-0.2.0.apk", 12_345_678, "$downloadBase/nc-kalender-0.2.0.apk"), latest.apkAsset)
        }
    }

    @Test
    fun `the request is a plain GET with the GitHub headers and no credentials`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, release(asset("a.apk")))
            api(server).latest("example-owner/example-repo")

            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/repos/example-owner/example-repo/releases/latest", request.url.encodedPath)
            assertEquals("application/vnd.github+json", request.headers["Accept"])
            assertEquals("2022-11-28", request.headers["X-GitHub-Api-Version"])
            assertEquals("NC Kalender/0.1.0", request.headers["User-Agent"])
            assertNull(request.headers["Authorization"])
        }
    }

    @Test
    fun `a release without an apk has no apk asset`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, release(asset("source.zip"), asset("checksums.txt")))
            assertNull(api(server).latest("example-owner/example-repo").okValue()!!.apkAsset)
            server.enqueue(200, release())
            assertNull(api(server).latest("example-owner/example-repo").okValue()!!.apkAsset)
        }
    }

    @Test
    fun `two apk files are not unique`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, release(asset("a.apk"), asset("B.APK")))
            val latest = api(server).latest("example-owner/example-repo").okValue()!!
            assertEquals(2, latest.assets.size)
            assertNull(latest.apkAsset)
        }
    }

    @Test
    fun `404 means no release`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(404, """{"message":"Not Found"}""")
            assertEquals(DavResult.Ok(null), api(server).latest("example-owner/example-repo"))
        }
    }

    @Test
    fun `drafts and pre-releases are never offered (UP-04)`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, release(asset("a.apk")).replace("\"draft\":false", "\"draft\":true"))
            assertNull(api(server).latest("example-owner/example-repo").okValue())
            server.enqueue(200, release(asset("a.apk")).replace("\"prerelease\":false", "\"prerelease\":true"))
            assertNull(api(server).latest("example-owner/example-repo").okValue())
        }
    }

    @Test
    fun `an asset with an http download address is dropped`() = runBlocking {
        TestServer().use { server ->
            val plainUrl = "ht" + "tp://downloads.example.org/example-owner/example-repo/a.apk"
            server.enqueue(200, release(asset("a.apk", plainUrl), asset("b.apk")))
            val latest = api(server).latest("example-owner/example-repo").okValue()!!
            assertEquals(listOf("b.apk"), latest.assets.map { it.name })
        }
    }

    @Test
    fun `unreadable and incomplete answers are classified`() = runBlocking {
        val cases = listOf(
            200 to "<html></html>" to failed(ProtocolIssue.UNREADABLE),
            200 to """{"name":"no tag"}""" to failed(ProtocolIssue.MISSING_FIELD),
            500 to "" to DavResult.Failed(RemoteFailure.ServerError(500)),
            401 to "" to DavResult.Failed(RemoteFailure.AuthInvalid),
            429 to "" to DavResult.Failed(RemoteFailure.Throttled(null)),
        )
        for ((input, expected) in cases) {
            val (code, body) = input
            TestServer().use { server ->
                server.enqueue(code, body)
                assertEquals(expected, api(server).latest("example-owner/example-repo"), "status $code body $body")
            }
        }
    }

    @Test
    fun `an exhausted rate limit is throttling and a plain 403 is forbidden`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(403, "", "X-RateLimit-Remaining" to "0", "Retry-After" to "60")
            assertEquals(DavResult.Failed(RemoteFailure.Throttled(60)), api(server).latest("example-owner/example-repo"))
            server.enqueue(403, "", "X-RateLimit-Remaining" to "0")
            val withoutReset = api(server).latest("example-owner/example-repo")
            assertEquals(DavResult.Failed(RemoteFailure.Throttled(null)), withoutReset)
            server.enqueue(403, "", "X-RateLimit-Remaining" to "12")
            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), api(server).latest("example-owner/example-repo"))
        }
    }

    @Test
    fun `repository names that are not owner slash repo are refused without a request`() = runBlocking {
        TestServer().use { server ->
            val bad = listOf("", "owner", "a/b/c", "../repo", "owner/..", "own er/repo", "owner/repo?x=1", "owner/re po", "/repo", "owner/")
            for (name in bad) {
                assertEquals(failed(ProtocolIssue.INVALID_REQUEST), api(server).latest(name), "name: $name")
            }
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `a redirect to an allowed host is followed`() = runBlocking {
        TestServer().use { first ->
            TestServer().use { second ->
                first.enqueue(301, "", "Location" to second.url("/repositories/1/releases/latest").toString())
                second.enqueue(200, release(asset("a.apk")))

                val latest = api(first).latest("example-owner/example-repo").okValue()!!

                assertEquals("v0.2.0", latest.tagName)
                assertEquals("/repositories/1/releases/latest", second.takeRequest().url.encodedPath)
            }
        }
    }

    @Test
    fun `a redirect to a foreign host is refused before any connection`() = runBlocking {
        TestServer().use { first ->
            TestServer().use { foreign ->
                first.enqueue(302, "", "Location" to foreign.url("/x", host = "127.0.0.1").toString())
                assertEquals(failed(ProtocolIssue.FOREIGN_HOST), api(first).latest("example-owner/example-repo"))
                assertEquals(0, foreign.requestCount)
            }
        }
    }

    @Test
    fun `a redirect to http is refused`() = runBlocking {
        TestServer().use { first ->
            TestServer(tls = false).use { plain ->
                first.enqueue(302, "", "Location" to plain.url("/x").toString())
                assertEquals(failed(ProtocolIssue.INSECURE_URL), api(first).latest("example-owner/example-repo"))
                assertEquals(0, plain.requestCount)
            }
        }
    }

    @Test
    fun `an endless redirect chain stops`() = runBlocking {
        TestServer().use { server ->
            repeat(10) { server.enqueue(302, "", "Location" to server.url("/hop$it").toString()) }
            assertEquals(failed(ProtocolIssue.TOO_MANY_REDIRECTS), api(server).latest("example-owner/example-repo"))
            assertEquals(OkHttpGitHubReleasesApi.MAX_REDIRECTS + 1, server.requestCount)
        }
    }

    @Test
    fun `the first request is checked against the host list too`() = runBlocking {
        TestServer().use { server ->
            val result = api(server, host = "127.0.0.1").latest("example-owner/example-repo")
            assertEquals(failed(ProtocolIssue.FOREIGN_HOST), result)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun `the host list names GitHub and its download hosts only (SE-03)`() {
        val allowed = listOf(
            "api.github.com", "github.com", "GitHub.com",
            "objects.githubusercontent.com", "release-assets.githubusercontent.com", "raw.githubusercontent.com",
        )
        val refused = listOf(
            "example.org", "github.com.example.org", "xgithub.com", "api.github.com.evil.example.org",
            "githubusercontent.com", "notgithubusercontent.com", "127.0.0.1", "localhost", "",
        )
        allowed.forEach { assertTrue(GitHubHostPolicy.allows(it), it) }
        refused.forEach { assertFalse(GitHubHostPolicy.allows(it), it) }
    }

    @Test
    fun `addresses outside the host policy are dropped from the release`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                200,
                release(
                    asset("good.apk"),
                    asset("evil.apk", "https://downloads.example.org/evil.apk"),
                    asset("creds.apk", "https://user:pw@github.com/x/creds.apk"),
                ).replace(""""html_url":"https://github.com/example-owner/example-repo/releases/tag/v0.2.0"""", """"html_url":"https://other.example.org/release""""),
            )
            val latest = api(server).latest("example-owner/example-repo").okValue()!!
            assertNull(latest.htmlUrl)
            assertEquals(listOf("good.apk"), latest.assets.map { it.name })
        }
    }

    @Test
    fun `assets with unusable names or sizes are dropped`() = runBlocking {
        TestServer().use { server ->
            fun sized(name: String, size: String) =
                """{"name":${kotlinx.serialization.json.JsonPrimitive(name)},"size":$size,"browser_download_url":"$downloadBase/x.apk"}"""
            server.enqueue(
                200,
                release(
                    sized("ok.apk", "100"),
                    sized("..\\evil.apk", "100"),
                    sized("dir/evil.apk", "100"),
                    sized("a..b.apk", "100"),
                    sized("tab\tname.apk", "100"),
                    sized("zero.apk", "0"),
                    sized("negative.apk", "-5"),
                    sized("text.apk", "\"12\""),
                    sized("big-name-${"x".repeat(300)}.apk", "100"),
                    """{"name":"nosize.apk","browser_download_url":"$downloadBase/x.apk"}""",
                ),
            )
            val latest = api(server).latest("example-owner/example-repo").okValue()!!
            assertEquals(listOf("ok.apk"), latest.assets.map { it.name })
            assertEquals(100L, latest.assets.single().sizeBytes)
        }
    }

    @Test
    fun `a 403 with Retry-After is throttling and a huge wait is capped at one hour`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(403, "", "Retry-After" to "45")
            assertEquals(DavResult.Failed(RemoteFailure.Throttled(45)), api(server).latest("example-owner/example-repo"))
            server.enqueue(429, "", "Retry-After" to "999999")
            assertEquals(DavResult.Failed(RemoteFailure.Throttled(3600)), api(server).latest("example-owner/example-repo"))
        }
    }

    @Test
    fun `the reset time of the rate limit is read against the injected clock and capped`() = runBlocking {
        TestServer().use { server ->
            val now = java.time.Instant.parse("2026-12-09T10:00:00Z")
            val clock = { now }
            server.enqueue(403, "", "X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to (now.epochSecond + 120).toString())
            assertEquals(DavResult.Failed(RemoteFailure.Throttled(120)), api(server, now = clock).latest("example-owner/example-repo"))
            server.enqueue(403, "", "X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to (now.epochSecond - 50).toString())
            assertEquals(DavResult.Failed(RemoteFailure.Throttled(0)), api(server, now = clock).latest("example-owner/example-repo"))
            server.enqueue(403, "", "X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to (now.epochSecond + 86_400).toString())
            assertEquals(DavResult.Failed(RemoteFailure.Throttled(3600)), api(server, now = clock).latest("example-owner/example-repo"))
        }
    }

    @Test
    fun `the GitHub client sends only the app name and version, no device data`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, release(asset("a.apk")))
            api(server).latest("example-owner/example-repo")
            val agent = server.takeRequest().headers["User-Agent"]!!
            assertEquals("NC Kalender/0.1.0", agent)
            assertFalse(agent.contains("Android"))
            assertFalse(agent.contains("Test"))
        }
    }
}
