package de.lulurobb.nckalender.servercheck

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.opentest4j.TestAbortedException
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Offline tests (part of `gradlew test`): configuration loading, skip logic and masking. No network, no real file. */
class ConfigTest {

    @TempDir
    lateinit var dir: File

    private fun file(text: String): File = File(dir, "server-check.properties").also { it.writeText(text) }

    private val complete = """
        server=https://cloud.example.org/nc
        user1=alice-login
        password1=secret-one-1234
        user2=bob-login
        password2=secret-two-5678
    """.trimIndent()

    @Test
    fun `missing file gives no config and a clear reason`() {
        val (config, reason) = Config.load(File(dir, "does-not-exist.properties"))
        assertNull(config)
        assertTrue(reason!!.contains("fehlt"))
        assertThrows<TestAbortedException> { skipUnless(config, reason) }
    }

    @Test
    fun `incomplete file names the missing keys and no value`() {
        val (config, reason) = Config.load(file("server=https://cloud.example.org\nuser1=alice-login\npassword1=secret-one-1234\n"))
        assertNull(config)
        assertTrue(reason!!.contains("user2") && reason.contains("password2"))
        assertFalse(reason.contains("secret-one-1234") || reason.contains("alice-login"))
    }

    @Test
    fun `server must be https`() {
        val (config, reason) = Config.load(file(complete.replace("https://", "http://")))
        assertNull(config)
        assertTrue(reason!!.contains("https"))
    }

    @Test
    fun `complete file loads with all switches off and never prints secrets`() {
        val (config, reason) = Config.load(file(complete))
        assertNull(reason)
        assertNotNull(config)
        assertFalse(config.allowWrite)
        assertFalse(config.allowScheduling)
        assertNull(config.subscriptionUrl)
        assertFalse(config.toString().contains("secret"))
        assertFalse(config.user1.toString().contains("alice"))
        skipUnless(config, null)
    }

    @Test
    fun `switches and subscription url are read`() {
        val (config, _) = Config.load(file(complete + "\nallowWrite=true\nallowScheduling=TRUE\nsubscriptionUrl=https://feeds.example.org/c/abcd1234.ics?key=tok-98765\n"))
        assertNotNull(config)
        assertTrue(config.allowWrite)
        assertTrue(config.allowScheduling)
        assertEquals("https://feeds.example.org/c/abcd1234.ics?key=tok-98765", config.subscriptionUrl)
    }

    @Test
    fun `sanitizer masks host accounts passwords and the subscription address`() {
        val (config, _) = Config.load(file(complete + "\nsubscriptionUrl=https://feeds.example.org/c/abcd1234.ics?key=tok-98765\n"))
        val sanitizer = Sanitizer()
        sanitizer.register(config!!)
        val text = "GET https://cloud.example.org/nc/remote.php/dav/calendars/alice-login/ pw secret-one-1234 " +
            "src https://feeds.example.org/c/abcd1234.ics?key=tok-98765 xml https://feeds.example.org/c/abcd1234.ics?key=tok-98765 tok-98765"
        val clean = sanitizer.clean(text)
        for (secret in listOf("cloud.example.org", "alice-login", "secret-one-1234", "feeds.example.org", "abcd1234", "tok-98765")) {
            assertFalse(clean.contains(secret), "leaked $secret in: $clean")
        }
        assertTrue(clean.contains("server.invalid") && clean.contains("subscription.invalid"))
    }

    private fun sanitizerFor(extra: String = ""): Sanitizer {
        val (config, _) = Config.load(file(complete + extra))
        return Sanitizer().also { it.register(config!!) }
    }

    @Test
    fun `sanitizer masks base64 and percent encoded forms of the login`() {
        val sanitizer = sanitizerFor()
        val b64 = java.util.Base64.getEncoder().encodeToString("/remote.php/dav/calendars/alice-login/work/".toByteArray())
        val b64Url = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("user=alice-login&x=1".toByteArray())
        val pct = "a%2Falice-login%2Fb"
        val clean = sanitizer.clean("link=$b64 other=$b64Url enc=$pct plain-text-without-secret and a token QUJDREVGR0hJSktMTU5PUA==")
        for (leak in listOf(b64, b64Url, "alice-login", "%2Falice")) assertFalse(clean.contains(leak), "leaked $leak in: $clean")
        assertTrue(clean.contains("QUJDREVGR0hJSktMTU5PUA=="), "an unrelated base64 token stays: $clean")
        assertTrue(sanitizer.leaks("x alice-login y"))
        assertTrue(sanitizer.leaks("x $b64 y"))
        assertFalse(sanitizer.leaks(clean))
    }

    @Test
    fun `scrub drops the theming block and masks link fields`() {
        val json = """{"a":{"x":1},"theming":{"name":"Cloud","url":"https://cloud.example.org/","list":[1,{"q":"}"}]},"b":2,"link":"https://cloud.example.org/apps/x?u=1","c":{"link":"y"}}"""
        val out = Scrub.json(json)
        assertEquals("""{"a":{"x":1},"b":2,"link":"<masked>","c":{"link":"<masked>"}}""", out)
        assertEquals("""{"a":1}""", Scrub.json("""{"a":1,"theming":{"name":"N"}}"""))
    }
}
