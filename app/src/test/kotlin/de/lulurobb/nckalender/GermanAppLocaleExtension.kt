package de.lulurobb.nckalender

import de.lulurobb.nckalender.ui.common.AppLocale
import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.ExtensionContext
import java.util.Locale

/**
 * Registered for all tests of the module (service file, JUnit auto-detection): the texts of the tests are German, so the
 * app locale is German whatever the language of the machine. Tests of English formatting set [AppLocale.provider] themselves
 * and put it back.
 */
class GermanAppLocaleExtension : BeforeAllCallback {
    override fun beforeAll(context: ExtensionContext) {
        AppLocale.provider = { Locale.GERMAN }
        AppLocale.systemIs24Hour = { true }
    }
}
