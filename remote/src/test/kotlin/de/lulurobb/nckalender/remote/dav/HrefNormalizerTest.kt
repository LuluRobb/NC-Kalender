package de.lulurobb.nckalender.remote.dav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The canonical href form (architektur 7.1, m3). */
class HrefNormalizerTest {

    private val base = "/remote.php/dav/calendars/alice/personal/"

    @Test
    fun `different encodings of the same address give one form`() {
        val forms = listOf(
            "${base}lunch%20with%20bob.ics",
            "${base}lunch with bob.ics",
            "${base}lunch%20with%20bob.ics?x=1",
            "https://cloud.example.org${base}lunch%20with%20bob.ics",
            "https://cloud.example.org:8443${base}lunch%20with%20bob.ics#top",
            "HTTPS://Cloud.Example.org${base}lunch%20with%20bob.ics",
        )
        val expected = "${base}lunch%20with%20bob.ics"
        forms.forEach { assertEquals(expected, HrefNormalizer.normalize(it), it) }
    }

    @Test
    fun `hex digits are upper case and non ASCII characters are encoded as UTF-8`() {
        val expected = "${base}Gr%C3%BC%C3%9Fe.ics"
        assertEquals(expected, HrefNormalizer.normalize("${base}Gr%c3%bc%c3%9fe.ics"))
        assertEquals(expected, HrefNormalizer.normalize("${base}Gr%C3%BC%C3%9Fe.ics"))
        assertEquals(expected, HrefNormalizer.normalize("${base}Gr\u00fc\u00dfe.ics"))
    }

    @Test
    fun `at signs and other reserved characters are encoded the same way`() {
        assertEquals("/p/alice%40example.org/", HrefNormalizer.normalize("/p/alice@example.org/"))
        assertEquals("/p/alice%40example.org/", HrefNormalizer.normalize("/p/alice%40example.org/"))
        assertEquals("/p/alice%40example.org/", HrefNormalizer.normalize("/p/alice%40example.org/"))
        assertEquals("/p/a%2Bb.ics", HrefNormalizer.normalize("/p/a+b.ics"))
        assertEquals("/p/a%2Bb.ics", HrefNormalizer.normalize("/p/a%2bb.ics"))
        assertEquals("/p/(x).ics".replace("(", "%28").replace(")", "%29"), HrefNormalizer.normalize("/p/(x).ics"))
    }

    @Test
    fun `an encoded slash stays inside its segment`() {
        assertEquals("/p/a%2Fb.ics", HrefNormalizer.normalize("/p/a%2fb.ics"))
        assertEquals("/p/a%2Fb.ics", HrefNormalizer.normalize("/p/a%2Fb.ics"))
    }

    @Test
    fun `unreserved characters are decoded`() {
        assertEquals("/p/A-b_c.d~e.ics", HrefNormalizer.normalize("/p/%41%2D%62%5F%63%2E%64%7E%65.ics"))
    }

    @Test
    fun `invalid percent sequences are kept as data`() {
        assertEquals("/p/100%25.ics", HrefNormalizer.normalize("/p/100%.ics"))
        assertEquals("/p/a%25zzb.ics", HrefNormalizer.normalize("/p/a%zzb.ics"))
        assertEquals("/p/a%25", HrefNormalizer.normalize("/p/a%"))
        assertEquals("/p/a%25%41"
            .replace("%41", "A"), HrefNormalizer.normalize("/p/a%25%41"))
    }

    @Test
    fun `a trailing slash stays and a relative path gets a leading slash`() {
        assertEquals("/a/b/", HrefNormalizer.normalize("/a/b/"))
        assertEquals("/a/b", HrefNormalizer.normalize("a/b"))
        assertEquals("/", HrefNormalizer.normalize("https://cloud.example.org"))
        assertEquals("/", HrefNormalizer.normalize("/"))
    }

    @Test
    fun `normalizing twice changes nothing`() {
        val inputs = listOf("${base}lunch with bob.ics", "/p/a%2fb+c%c3%bc.ics", "/p/100%.ics", "https://x.example.org/a%40b/")
        inputs.forEach { assertEquals(HrefNormalizer.normalize(it), HrefNormalizer.normalize(HrefNormalizer.normalize(it)), it) }
    }

    @Test
    fun `the collection form without trailing slash is used for comparing`() {
        assertEquals("/a/b", HrefNormalizer.withoutTrailingSlash("/a/b/"))
        assertEquals("/a/b", HrefNormalizer.withoutTrailingSlash("/a/b"))
        assertEquals("/", HrefNormalizer.withoutTrailingSlash("/"))
    }

    @Test
    fun `dot segments are refused in every spelling`() {
        val bad = listOf("/a/../b.ics", "/a/./b.ics", "/a/%2E%2E/b.ics", "/a/%2e%2e/b.ics", "/a/%2E/b.ics", "https://x.example.org/a/../b", "/..", "/a/..")
        for (href in bad) {
            assertNull(HrefNormalizer.normalizeOrNull(href), href)
            assertFailsWith<IllegalArgumentException>(href) { HrefNormalizer.normalize(href) }
        }
        // Names that merely contain dots are fine.
        assertEquals("/a/..b/.c/d..e.ics", HrefNormalizer.normalizeOrNull("/a/..b/.c/d..e.ics"))
        assertEquals("/a/..%2F", HrefNormalizer.normalizeOrNull("/a/%2E%2E%2F"))
    }

    @Test
    fun `a collection href gets a trailing slash`() {
        assertEquals("/a/b/", HrefNormalizer.asCollection("/a/b"))
        assertEquals("/a/b/", HrefNormalizer.asCollection("/a/b/"))
    }

    @Test
    fun `principal hrefs in different forms are the same principal`() {
        val own = "/remote.php/dav/principals/users/alice/"
        for (form in listOf(own, "principals/users/alice", "/principals/users/alice/", "/nextcloud/remote.php/dav/principals/users/alice", "https://cloud.example.org$own")) {
            assertTrue(Principals.sameAs(form, own), form)
        }
        assertFalse(Principals.sameAs("/remote.php/dav/principals/users/bob/", own))
        assertFalse(Principals.sameAs("/remote.php/dav/principals/users/alice2/", own))
        assertFalse(Principals.sameAs(null, own))
        assertFalse(Principals.sameAs(own, null))
        assertFalse(Principals.sameAs(null, null))
        assertFalse(Principals.sameAs("", ""))
        assertFalse(Principals.sameAs("/a/../principals/users/alice", own))
        assertTrue(Principals.sameAs("/principals/users/al%69ce", own))
    }
}
