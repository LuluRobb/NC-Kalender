package de.lulurobb.nckalender.model.account

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** KO-07, KO-08, KO-10, SE-02: the values of the account list and of account actions. */
class AccountModelTest {

    @Test
    fun `SE-02 the account list item hides server, login name and display name in toString`() {
        val item = AccountListItem(2, "https://cloud.example.org", "alice-login", "Alice Example", active = true, authInvalid = false, userId = "alice-id")
        val text = item.toString()
        for (secret in listOf("example.org", "alice", "Alice", "alice-id")) assertFalse(secret in text, secret)
        assertEquals("AccountListItem(key=2, active=true, authInvalid=false)", text)
    }

    @Test
    fun `KO-07 the account list item compares all fields and the display name may be missing`() {
        val item = AccountListItem(1, "https://cloud.example.org", "login", null, active = false, authInvalid = true, userId = "user")
        assertEquals(item, item.copy())
        assertNotEquals(item, item.copy(key = 2))
        assertNotEquals(item, item.copy(active = true))
        assertNotEquals(item, item.copy(authInvalid = false))
        assertNotEquals(item, item.copy(displayName = "Name"))
        assertNotEquals(item, item.copy(userId = "other"))
        assertTrue(item.authInvalid)
    }

    @Test
    fun `KO-12 the avatar hides its path in toString and compares all fields`() {
        val avatar = AccountAvatar(3, "/data/no_backup/a3_avatar.png", 42L)

        assertEquals("AccountAvatar(key=3, version=42)", avatar.toString())
        assertFalse("avatar.png" in avatar.toString())
        assertEquals(avatar, avatar.copy())
        assertNotEquals(avatar, avatar.copy(key = 4))
        assertNotEquals(avatar, avatar.copy(path = "/other.png"))
        assertNotEquals(avatar, avatar.copy(version = 43L))
    }

    @Test
    fun `KO-10 the results of an account action are the four planned ones`() {
        assertEquals(listOf("RESTARTING", "DONE", "BUSY", "FAILED"), AccountActionResult.entries.map { it.name })
    }

    @Test
    fun `KO-08 the duplicate error exists as an own setup error`() {
        assertTrue(SetupError.ACCOUNT_EXISTS in SetupError.entries)
        assertEquals(SetupError.ACCOUNT_EXISTS, SetupError.valueOf("ACCOUNT_EXISTS"))
    }
}
