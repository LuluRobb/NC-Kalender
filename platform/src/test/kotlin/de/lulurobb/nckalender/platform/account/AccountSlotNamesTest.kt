package de.lulurobb.nckalender.platform.account

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountSlotNamesTest {

    @Test
    fun `KO-01 the names of a slot follow the documented scheme`() {
        val names = AccountSlotNames.of(3)

        assertEquals("nckalender_a3.db", names.databaseName)
        assertEquals("a3_objects", names.objectsDirectoryName)
        assertEquals("a3_credentials.bin", names.credentialsFileName)
        assertEquals("nck_a3_credentials", names.credentialsAlias)
        assertEquals("a3_pending_login.bin", names.pendingLoginFileName)
        assertEquals("nck_a3_pending_login", names.pendingLoginAlias)
        assertEquals("a3_event_color_backfill.done", names.backfillMarkerName)
        assertEquals("nck_sync_state_a3", names.syncStateFileName)
    }

    @Test
    fun `no two names are equal, neither inside a slot nor between slots`() {
        val all = (1..60).flatMap { AccountSlotNames.of(it).fileNames + AccountSlotNames.of(it).aliases }

        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun `no slot name clashes with a name of the single-account version`() {
        val legacy = (AccountSlotNames.LEGACY_FILES + AccountSlotNames.LEGACY_ALIASES).toSet()
        for (key in 1..60) {
            val names = AccountSlotNames.of(key)
            val slotNames = names.fileNames + names.aliases + names.aliases.map { it + "_b" }
            assertTrue(slotNames.none { it in legacy }, "slot $key clashes with an old name")
        }
    }

    @Test
    fun `no name of the single-account version reads as a slot`() {
        for (name in AccountSlotNames.LEGACY_FILES) assertNull(AccountSlotNames.keyOfFile(name), name)
        for (alias in AccountSlotNames.LEGACY_ALIASES) assertNull(AccountSlotNames.keyOfAlias(alias), alias)
    }

    @Test
    fun `keyOfFile reads the key of every file of the slot, with its side files`() {
        for (key in listOf(1, 2, 9, 10, 11, 123, 99999)) {
            val names = AccountSlotNames.of(key)
            val files = names.fileNames +
                listOf("-wal", "-shm", "-journal").map { names.databaseName + it } +
                listOf(names.credentialsFileName + ".tmp", names.pendingLoginFileName + ".tmp") +
                listOf(names.syncStateFileName + ".xml", names.syncStateFileName + ".xml.bak")
            for (file in files) assertEquals(key, AccountSlotNames.keyOfFile(file), file)
        }
    }

    @Test
    fun `keyOfAlias reads the key of both Keystore key slots`() {
        for (key in listOf(1, 7, 10, 120)) {
            val names = AccountSlotNames.of(key)
            for (alias in names.aliases) {
                assertEquals(key, AccountSlotNames.keyOfAlias(alias), alias)
                assertEquals(key, AccountSlotNames.keyOfAlias(alias + "_b"), alias + "_b")
            }
        }
    }

    @Test
    fun `a key is never taken from a longer or shorter number`() {
        assertEquals(1, AccountSlotNames.keyOfFile("nckalender_a1.db"))
        assertEquals(11, AccountSlotNames.keyOfFile("nckalender_a11.db"))
        assertNull(AccountSlotNames.keyOfFile("nckalender_a.db"))
        assertNull(AccountSlotNames.keyOfFile("a1_objects_x"))
        assertNull(AccountSlotNames.keyOfFile("xa1_objects"))
    }

    @Test
    fun `names that are not canonical or that belong to something else read as no slot`() {
        val strange = listOf(
            "a0_objects", "a01_objects", "a-1_objects", "a1x_credentials.bin", "a1_credentials.bin.bak", "a99999999999_objects",
            "nckalender_a1.db-other", "nck_sync_state_a1.txt", "nck_settings", "nck_accounts.xml", "mbgl-offline.db", "updates", "",
        )
        for (name in strange) assertNull(AccountSlotNames.keyOfFile(name), name)
        for (alias in listOf("nck_a0_credentials", "nck_a01_credentials", "nck_a1_credentials_c", "nck_a1_other", "nck_credentials_a1", "")) {
            assertNull(AccountSlotNames.keyOfAlias(alias), alias)
        }
    }

    @Test
    fun `a key below one is refused`() {
        assertFailsWith<IllegalArgumentException> { AccountSlotNames.of(0) }
        assertFailsWith<IllegalArgumentException> { AccountSlotNames.of(-1) }
    }
}
