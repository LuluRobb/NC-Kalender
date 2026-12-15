package de.lulurobb.nckalender.ui.setup

import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.RepoFiles
import de.lulurobb.nckalender.model.account.SetupError
import org.junit.jupiter.api.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The texts of the setup screens: every error has its own text, and the wordings of KO-05 and SE-01 are in the strings file. */
class SetupTextsTest {

    /** name to text of `strings_setup.xml`, with the Android escapes resolved. */
    private val strings: Map<String, String> = run {
        val file = File(RepoFiles.root, "app/src/main/res/values/strings_setup.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.getElementsByTagName("string")
        (0 until nodes.length).associate { index ->
            val node = nodes.item(index)
            node.attributes.getNamedItem("name").nodeValue to node.textContent.replace("\\\"", "\"")
        }
    }

    /** The resource name of an id of `R.string`, found by reflection (the ids are not constants in unit tests). */
    private val names: Map<Int, String> = R.string::class.java.fields.associate { it.getInt(null) to it.name }

    private fun text(res: Int): String {
        val name = names[res] ?: error("no resource name for $res")
        return strings[name] ?: error("$name is not in strings_setup.xml")
    }

    @Test
    fun `every setup error has a text in the strings file`() {
        for (relogin in listOf(false, true)) {
            for (error in SetupError.entries) {
                assertTrue(text(error.messageRes(relogin)).isNotBlank(), "$error relogin=$relogin")
            }
        }
    }

    @Test
    fun `every setup error has its own text`() {
        val texts = SetupError.entries.map { text(it.messageRes(relogin = false)) }
        assertEquals(texts.size, texts.toSet().size)
    }

    @Test
    fun `a host change reads differently at a re-login (KO-04)`() {
        val first = text(SetupError.HOST_CHANGED.messageRes(relogin = false))
        val relogin = text(SetupError.HOST_CHANGED.messageRes(relogin = true))
        assertNotEquals(first, relogin)
        assertTrue("melde dich erneut an" in first, "the first setup says how to confirm")
        assertTrue("Konten verwalten" in relogin, "a re-login says to remove the account under Manage accounts first")
    }

    @Test
    fun `the texts that tell to leave the account point to Manage accounts, not to a logout in the settings (KO-06)`() {
        for (error in listOf(SetupError.OTHER_ACCOUNT, SetupError.HOST_CHANGED)) {
            val text = text(error.messageRes(relogin = true))
            assertTrue("Konten verwalten" in text, text)
            assertTrue("abmelden" !in text.lowercase() && " ab " !in text, text)
        }
    }

    @Test
    fun `only the errors that differ by relogin have two texts`() {
        for (error in SetupError.entries.filter { it != SetupError.HOST_CHANGED }) {
            assertEquals(error.messageRes(false), error.messageRes(true), error.name)
        }
    }

    @Test
    fun `an unreachable server says the KO-05 sentence`() {
        val expected = "Server nicht erreichbar (Heimnetz oder VPN?)."
        assertEquals(expected, text(SetupError.UNREACHABLE.messageRes(false)))
        // The waiting variant is the same sentence plus the note that the app keeps polling.
        val waiting = text(R.string.setup_waiting_unreachable)
        assertTrue(waiting.startsWith(expected))
        assertTrue(waiting.length > expected.length && "versucht es weiter" in waiting, waiting)
    }

    @Test
    fun `an http address gets the HTTPS hint (SE-01)`() {
        assertEquals("Nur HTTPS-Verbindungen sind erlaubt.", text(SetupError.HTTPS_REQUIRED.messageRes(false)))
    }

    @Test
    fun `only a redirect to another host at the first setup is a confirmation`() {
        for (relogin in listOf(false, true)) {
            for (error in SetupError.entries) {
                assertEquals(error == SetupError.HOST_CHANGED && !relogin, error.isAddressConfirmation(relogin), "$error $relogin")
            }
        }
    }

    @Test
    fun `the one-time hints say what happened and what to do`() {
        assertTrue("Administrators" in text(SetupNotice.REMOTE_WIPE.textRes))
        assertTrue("Sicherheitseinstellungen" in text(SetupNotice.REVOKE_FAILED.textRes))
        assertTrue("Sicherheitseinstellungen" in text(R.string.setup_hint_device_entry))
    }

    @Test
    fun `the texts of the design are in the strings file with their umlauts (DESIGN 6-19)`() {
        assertEquals("Mit Nextcloud verbinden", text(R.string.setup_title))
        assertEquals("Serveradresse", text(R.string.setup_field_label))
        assertEquals("Im Browser anmelden", text(R.string.setup_button_login))
        assertEquals("Warte auf Bestätigung ...", text(R.string.setup_waiting_status))
        assertEquals("Abbrechen", text(R.string.setup_waiting_cancel))
        assertEquals("Fast geschafft", text(R.string.perm_title))
        assertEquals("Berechtigungen", text(R.string.perm_section))
        assertEquals("Erlauben", text(R.string.perm_open))
        assertEquals("Angemeldet als %1\$s.", text(R.string.perm_intro_user))
        assertEquals("Noch nicht erlaubt", text(R.string.perm_missing))
        assertEquals("Erlaubt", text(R.string.perm_allowed))
        assertEquals("Weiter zum Kalender", text(R.string.perm_continue))
    }

    @Test
    fun `a duplicate account says so in the words of the design (KO-08, DESIGN 6-19)`() {
        assertEquals("Konto bereits vorhanden.", text(SetupError.ACCOUNT_EXISTS.messageRes(relogin = false)))
        assertEquals(SetupError.ACCOUNT_EXISTS.messageRes(false), SetupError.ACCOUNT_EXISTS.messageRes(true))
    }

    @Test
    fun `the add mode has its back line and its browser hint in the words of the design (KO-08, DESIGN 6-19)`() {
        assertEquals("Zurück zu %1\$s", text(R.string.setup_add_back))
        assertEquals("Im Browser noch mit einem anderen Konto angemeldet? Dort zuerst abmelden.", text(R.string.setup_add_browser_hint))
    }

    @Test
    fun `the strings file has no unused texts`() {
        val used = names.filterValues { it in strings }.keys
        val sources = File(RepoFiles.root, "app/src").walkTopDown().filter { it.isFile && it.extension == "kt" }.joinToString("\n") { it.readText() }
        val unused = strings.keys.filter { name -> "R.string.$name" !in sources }
        assertTrue(unused.isEmpty(), "unused texts: $unused (resolved ${used.size})")
    }
}
