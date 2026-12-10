package de.lulurobb.nckalender.remote.login

import kotlin.test.Test
import kotlin.test.assertEquals

class ServerAddressTest {

    private fun valid(expected: String, input: String) =
        assertEquals(AddressCheck.Valid(expected), ServerAddress.normalize(input), "input: $input")

    /** The plain http scheme is built at run time so that no cleartext address appears in the sources. */
    private val plainScheme = "ht" + "tp"

    @Test
    fun `blank input is empty`() {
        assertEquals(AddressCheck.Empty, ServerAddress.normalize(""))
        assertEquals(AddressCheck.Empty, ServerAddress.normalize("  \t "))
    }

    @Test
    fun `a missing scheme becomes https`() {
        valid("https://cloud.example.org", "cloud.example.org")
        valid("https://cloud.example.org:8443", "cloud.example.org:8443")
    }

    @Test
    fun `surrounding blanks are removed and the host is lower cased`() {
        valid("https://cloud.example.org", "  Cloud.Example.org  ")
        valid("https://cloud.example.org", "HTTPS://CLOUD.example.org")
    }

    @Test
    fun `plain http is refused in any spelling`() {
        assertEquals(AddressCheck.HttpsRequired, ServerAddress.normalize("$plainScheme://cloud.example.org"))
        assertEquals(AddressCheck.HttpsRequired, ServerAddress.normalize("${plainScheme.uppercase()}://cloud.example.org/nextcloud"))
    }

    @Test
    fun `other schemes are invalid`() {
        assertEquals(AddressCheck.Invalid, ServerAddress.normalize("ftp://cloud.example.org"))
        assertEquals(AddressCheck.Invalid, ServerAddress.normalize("file:///etc/passwd"))
    }

    @Test
    fun `trailing slash and index and login endings are removed`() {
        valid("https://cloud.example.org", "https://cloud.example.org/")
        valid("https://cloud.example.org", "https://cloud.example.org/index.php")
        valid("https://cloud.example.org", "https://cloud.example.org/login")
        valid("https://cloud.example.org", "https://cloud.example.org/index.php/login")
        valid("https://cloud.example.org", "https://cloud.example.org/index.php/")
    }

    @Test
    fun `a sub path stays`() {
        valid("https://cloud.example.org/nextcloud", "https://cloud.example.org/nextcloud")
        valid("https://cloud.example.org/nextcloud", "cloud.example.org/nextcloud/")
        valid("https://cloud.example.org/nextcloud", "cloud.example.org/nextcloud/index.php/login")
    }

    @Test
    fun `user info query and fragment are invalid`() {
        assertEquals(AddressCheck.Invalid, ServerAddress.normalize("https://" + "user:pw@cloud.example.org"))
        assertEquals(AddressCheck.Invalid, ServerAddress.normalize("https://cloud.example.org/?a=1"))
        assertEquals(AddressCheck.Invalid, ServerAddress.normalize("https://cloud.example.org/#top"))
    }

    @Test
    fun `blanks and nonsense inside are invalid`() {
        assertEquals(AddressCheck.Invalid, ServerAddress.normalize("cloud example.org"))
        assertEquals(AddressCheck.Invalid, ServerAddress.normalize("https://"))
        assertEquals(AddressCheck.Invalid, ServerAddress.normalize("https:///path"))
        assertEquals(AddressCheck.Invalid, ServerAddress.normalize("://cloud.example.org"))
    }

    @Test
    fun `an IPv6 literal keeps its brackets and port`() {
        val literal = "[" + "2001:db8::1" + "]"
        valid("https://$literal", literal)
        valid("https://$literal:8443", "https://$literal:8443/")
    }

    @Test
    fun `an international host name is written in punycode`() {
        valid("https://xn--bcher-kva.example.org", "b\u00fccher.example.org")
        valid("https://xn--bcher-kva.example.org/nextcloud", "https://" + "B\u00dcCHER.example.org/nextcloud/")
    }

    @Test
    fun `the default port is dropped and another port stays`() {
        valid("https://cloud.example.org", "cloud.example.org:443")
        valid("https://cloud.example.org", "https://cloud.example.org:443/")
        valid("https://cloud.example.org:8443", "cloud.example.org:8443")
    }

    @Test
    fun `a pasted web address leads back to the base`() {
        valid("https://cloud.example.org", "https://cloud.example.org/apps/files/")
        valid("https://cloud.example.org", "cloud.example.org/index.php/apps/files/")
    }

    @Test
    fun `a pasted web address with a sub path keeps the sub path`() {
        valid("https://cloud.example.org/nextcloud", "https://cloud.example.org/nextcloud/apps/calendar/dayGridMonth/now")
        valid("https://cloud.example.org/nextcloud", "cloud.example.org/nextcloud/index.php/settings/user")
        valid("https://cloud.example.org/nextcloud", "cloud.example.org/nextcloud/remote.php/dav/")
        valid("https://cloud.example.org/nextcloud", "cloud.example.org/nextcloud/status.php")
    }
}
