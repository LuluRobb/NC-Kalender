package de.lulurobb.nckalender

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Smoke test of the whole wiring (AP-21, AP-26): the real `NcApplication`, `NcPlatform` and `MainActivity` start, the
 * database opens and a fresh install shows the server entry (KO-02). Run it on a fresh install (`adb shell pm clear
 * de.lulurobb.nckalender` first): with an account the main view shows instead. No network access is needed.
 */
@RunWith(AndroidJUnit4::class)
class StartupSmokeInstrumentedTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun text(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Test
    fun aFreshInstallStartsOnTheServerEntry() {
        val login = text(R.string.setup_button_login)
        rule.waitUntil(timeoutMillis = START_TIMEOUT_MILLIS) {
            rule.onAllNodes(hasText(login)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(login).assertExists()
    }

    private companion object {
        /** The start-up opens (and on a fresh install creates) the database first. */
        const val START_TIMEOUT_MILLIS = 15_000L
    }
}
