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

    // ---- sanitizer: address forms, escapes, short values, namespaces (review of 58aa547) ----

    @Test
    fun `sanitizer handles an upper case scheme, a port and user info of the server address`() {
        val (config, reason) = Config.load(file(complete.replace("https://cloud.example.org/nc", "HTTPS://uinfo-name:uinfo-pass99@Cloud.Example.org:8443/nc")))
        assertNull(reason)
        val sanitizer = Sanitizer().also { it.register(config!!) }
        val text = "GET https://cloud.example.org:8443/nc/status.php and host cloud.example.org and CLOUD.EXAMPLE.ORG:8443 and " +
            "https://uinfo-name:uinfo-pass99@cloud.example.org/x"
        val clean = sanitizer.clean(text)
        for (secret in listOf("example.org", "8443", "uinfo-name", "uinfo-pass99")) assertFalse(clean.contains(secret), "leaked $secret in: $clean")
        assertFalse(sanitizer.leaks(clean), clean)
        assertTrue(sanitizer.leaks(text))
    }

    @Test
    fun `sanitizer masks a subscription address whose slashes are JSON escaped`() {
        val sanitizer = sanitizerFor("\nsubscriptionUrl=https://feeds.example.org/c/abcd1234/feed.ics?key=tok-98765\n")
        val json = """{"source":"https:\/\/feeds.example.org\/c\/abcd1234\/feed.ics?key=tok-98765","path":"\/c\/abcd1234\/feed.ics"}"""
        val clean = sanitizer.clean(Scrub.json(json))
        for (secret in listOf("feeds.example.org", "abcd1234", "tok-98765")) assertFalse(clean.contains(secret), "leaked $secret in: $clean")
        assertFalse(sanitizer.leaks(clean), clean)
    }

    @Test
    fun `sanitizer masks a display name that is written with backslash u escapes`() {
        val sanitizer = sanitizerFor()
        sanitizer.add("Hans Müller", "user1 display")
        val json = "{\"displayname\":\"Hans M\u00fcller\",\"other\":\"M\u00FCller\"}"
        val clean = sanitizer.clean(json)
        assertFalse(clean.contains("u00fc", ignoreCase = true), clean)
        assertTrue(clean.contains("user1 display"), clean)
        // A form that no variant covers is still found by the leak check on the decoded text and is not recorded.
        assertTrue(sanitizer.leaks("{\"displayname\":\"\u0048ans M\u00fcller\"}"))
        assertTrue(sanitizer.leaks("{\"a\":\"ali\u0063e-login\"}"))
        assertTrue(sanitizer.leaks("<a href=\"x?u=alice-login&amp;v=1\">")) // plain form
        assertFalse(sanitizer.leaks(clean), clean)
    }

    @Test
    fun `an XML escaped value is masked`() {
        val sanitizer = Sanitizer()
        sanitizer.add("Tom & Jerry", "user2 display")
        val clean = sanitizer.clean("<d:displayname>Tom &amp; Jerry</d:displayname>")
        assertEquals("<d:displayname>user2 display</d:displayname>", clean)
        assertTrue(sanitizer.leaks("<d:displayname>Tom &#38; Jerry</d:displayname>"))
    }

    @Test
    fun `a short login is only found by the leak check as a plain substring and the recorder refuses the file`() {
        val short = complete.replace("bob-login", "bob")
        val (config, _) = Config.load(file(short))
        val sanitizer = Sanitizer().also { it.register(config!!) }
        // clean masks it only as a whole word, so it stays inside the word below ...
        assertEquals("id=abobb and user2", sanitizer.clean("id=abobb and bob"))
        // ... which is why the leak check looks without boundaries.
        assertTrue(sanitizer.leaks("id=abobb"))
        assertFalse(sanitizer.leaks("id=user2"))

        val old = System.getProperty("nck.servercheck.recorded")
        System.setProperty("nck.servercheck.recorded", File(dir, "rec").path)
        try {
            val recorder = Recorder(sanitizer)
            recorder.record("short", "GET", "/x", null, Resp(200, emptyMap(), "owner=abobb"))
            recorder.record("fine", "GET", "/x", null, Resp(200, emptyMap(), "owner=nobody"))
            assertTrue(File(dir, "rec/short.txt").readText().startsWith("(not recorded"))
            assertTrue(File(dir, "rec/fine.txt").readText().contains("owner=nobody"))
        } finally {
            if (old == null) System.clearProperty("nck.servercheck.recorded") else System.setProperty("nck.servercheck.recorded", old)
        }
    }

    @Test
    fun `a short value does not mask a base64 token that merely decodes to text holding it`() {
        val (config, _) = Config.load(file(complete.replace("bob-login", "bob")))
        val sanitizer = Sanitizer().also { it.register(config!!) }
        val token = java.util.Base64.getEncoder().encodeToString("some-bob-text-long".toByteArray())
        assertEquals("t=$token", sanitizer.clean("t=$token"))
        // A value of 4 and more characters is still found inside a token.
        val hidden = java.util.Base64.getEncoder().encodeToString("x alice-login y".toByteArray())
        assertFalse(sanitizer.clean("t=$hidden").contains(hidden))
    }

    @Test
    fun `well known namespace addresses stay intact even when the instance is named like one of their words`() {
        val namespaces = listOf(Ns.DAV, Ns.CALDAV, Ns.CS, Ns.OC, Ns.NC, Ns.IC, Ns.SABRE)
        val text = namespaces.joinToString(" ") { "xmlns:x=\"$it\"" }
        for (word in listOf("nextcloud", "owncloud", "calendarserver", "sabredav", "apple", "caldav")) {
            val (config, reason) = Config.load(file(complete.replace("cloud.example.org/nc", "files.$word.invalid")))
            assertNull(reason)
            val sanitizer = Sanitizer().also { it.register(config!!) }
            assertEquals(text, sanitizer.clean(text), "namespaces damaged for an instance named $word")
            assertFalse(sanitizer.leaks(text), "namespaces count as a leak for an instance named $word")
        }
    }

    @Test
    fun `a login that is literally a placeholder word still records cleanly and a longer word holding it is still a leak`() {
        val (config, reason) = Config.load(file(complete.replace("alice-login", "user1")))
        assertNull(reason)
        val sanitizer = Sanitizer().also { it.register(config!!) }
        val text = "GET /remote.php/dav/calendars/user1/work/ owner=user1 other=bob-login host cloud.example.org"
        val clean = sanitizer.clean(text)
        assertEquals("GET /remote.php/dav/calendars/user1/work/ owner=user1 other=user2 host server.invalid", clean)
        assertFalse(sanitizer.leaks(clean), clean)
        // Without a word boundary the value is no placeholder: it is a leak, as for every other short value.
        assertTrue(sanitizer.leaks("owner=xuser1y"))
        assertTrue(sanitizer.leaks("owner=bob-login"))

        val old = System.getProperty("nck.servercheck.recorded")
        System.setProperty("nck.servercheck.recorded", File(dir, "rec").path)
        try {
            Recorder(sanitizer).record("alias", "GET", "/remote.php/dav/calendars/user1/work/", null, Resp(200, emptyMap(), "owner=user1 other=bob-login"))
            val recorded = File(dir, "rec/alias.txt").readText()
            assertFalse(recorded.startsWith("(not recorded"), recorded)
            assertTrue(recorded.contains("owner=user1 other=user2"), recorded)
        } finally {
            if (old == null) System.clearProperty("nck.servercheck.recorded") else System.setProperty("nck.servercheck.recorded", old)
        }
    }

    @Test
    fun `a value with a quote or a backslash is masked in its JSON escaped form`() {
        val sanitizer = Sanitizer()
        sanitizer.add("Hans \"Hansi\" Meyer", "user1 display")
        sanitizer.add("DOM\\carol", "user2 display")
        val json = "{\"displayname\":\"Hans \\\"Hansi\\\" Meyer\",\"account\":\"DOM\\\\carol\"}"
        val clean = sanitizer.clean(json)
        assertEquals("{\"displayname\":\"user1 display\",\"account\":\"user2 display\"}", clean)
        assertFalse(sanitizer.leaks(clean), clean)
        // Forms that no variant covers are found on the decoded text: quote and backslash written with backslash-u.
        assertTrue(sanitizer.leaks("{\"displayname\":\"Hans \\u0022Hansi\\u0022 Meyer\"}"))
        assertTrue(sanitizer.leaks("{\"account\":\"DOM\\u005ccarol\"}"))
        assertTrue(sanitizer.leaks(json))
        assertEquals("a\\\"b\\\\c\\/d", Scrub.jsonEscape("a\"b\\c/d"))
        assertEquals("a\"b\\c/d", Scrub.unescape("a\\\"b\\\\c\\/d"))
    }

    @Test
    fun `the pieces of a subscription address with a scheme the URL parser refuses are masked`() {
        val address = "webcal://feeds-user:feeds-pass99@feeds.example.org/c/abcd1234.ics?key=tok-98765"
        val sanitizer = sanitizerFor("\nsubscriptionUrl=$address\n")
        val text = "src $address https host feeds.example.org path /c/abcd1234.ics query key=tok-98765 " +
            "as https https://feeds.example.org/c/abcd1234.ics?key=tok-98765 login feeds-user pw feeds-pass99"
        val clean = sanitizer.clean(text)
        for (secret in listOf("feeds.example.org", "abcd1234", "tok-98765", "feeds-user", "feeds-pass99")) {
            assertFalse(clean.contains(secret), "leaked $secret in: $clean")
        }
        assertFalse(sanitizer.leaks(clean), clean)
        assertTrue(sanitizer.leaks(text))
    }

    @Test
    fun `scrub drops the instance id`() {
        val out = Scrub.json("""{"installed":true,"instanceid":"oc1234abcd","version":"31.0.1"}""")
        assertFalse(out.contains("oc1234abcd"), out)
        assertTrue(out.contains("\"version\":\"31.0.1\""), out)
    }
}
