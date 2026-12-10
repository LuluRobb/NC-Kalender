package de.lulurobb.nckalender.model.account

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SE-02 for the setup views and the additive values for the account fixes (KO-02, KO-04, KO-05). */
class SetupViewTest {

    @Test
    fun `the address input hides the prefilled server address in toString`() {
        val view = SetupView.EnterServer("https://cloud.example.org", SetupError.HOST_CHANGED, relogin = true)
        assertFalse("example.org" in view.toString())
        assertTrue("HOST_CHANGED" in view.toString())
    }

    @Test
    fun `the waiting view hides the login address and shows the unreachable flag`() {
        val view = SetupView.WaitingForBrowser("https://cloud.example.org/login/flow/secret", Instant.EPOCH, relogin = false)
        assertFalse("secret" in view.toString() || "example.org" in view.toString())
        assertFalse(view.serverUnreachable, "the flag defaults to false")
        assertTrue(view.copy(serverUnreachable = true).serverUnreachable)
        assertTrue("serverUnreachable=true" in view.copy(serverUnreachable = true).toString())
    }

    @Test
    fun `the new setup errors exist next to the old ones`() {
        val names = SetupError.entries.map { it.name }
        assertTrue(names.containsAll(listOf("OTHER_ACCOUNT", "LOGIN_ANSWER_LOST", "LOCAL_STORAGE_FAILED", "HOST_CHANGED", "LOGIN_NOT_ACCEPTED")))
        assertEquals(names.size, names.toSet().size)
    }
}
