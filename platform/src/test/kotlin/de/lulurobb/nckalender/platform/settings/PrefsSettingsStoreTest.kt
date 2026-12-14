package de.lulurobb.nckalender.platform.settings

import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.platform.FakeKeyValueStore
import org.junit.jupiter.api.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrefsSettingsStoreTest {

    private val custom = AppSettings(
        weekStart = WeekStart.SUNDAY,
        showWeekNumbers = false,
        defaultDurationMinutes = 90,
        defaultTimedReminder = DefaultTimedReminder.HOUR_1,
        defaultAllDayReminder = DefaultAllDayReminder.SAME_DAY_9,
        themeMode = ThemeMode.DARK,
        accentSource = AccentSource.WALLPAPER,
        syncInterval = SyncInterval.MIN_15,
        lastView = CalendarView.MONTH,
        hourHeightDp = 80,
        lastUpdateCheckAt = 1_765_000_000_000L,
        wipeNoticePending = true,
        teardownPending = true,
        revokeFailedNoticePending = true,
        placePausedUntil = 1_765_000_600_000L,
        placePauseMillis = 1_200_000L,
    )

    @Test
    fun `an empty file gives the defaults`() {
        assertEquals(AppSettings(), PrefsSettingsStore(FakeKeyValueStore()).settings.value)
    }

    @Test
    fun `ES-01 every setting is stored and read back by a new store`() {
        val values = FakeKeyValueStore()
        PrefsSettingsStore(values).update { custom }

        assertEquals(custom, PrefsSettingsStore(values).settings.value)
    }

    @Test
    fun `an update changes the state flow at once`() {
        val store = PrefsSettingsStore(FakeKeyValueStore())
        store.update { it.copy(weekStart = WeekStart.SATURDAY) }

        assertEquals(WeekStart.SATURDAY, store.settings.value.weekStart)
    }

    @Test
    fun `an update that changes nothing does not write`() {
        val values = FakeKeyValueStore()
        val store = PrefsSettingsStore(values)
        store.update { it }
        store.update { it.copy(showWeekNumbers = true) }

        assertEquals(0, values.writeCount)
    }

    @Test
    fun `a removed optional value is removed from the file`() {
        val values = FakeKeyValueStore()
        val store = PrefsSettingsStore(values)
        store.update { it.copy(lastUpdateCheckAt = 5L) }
        assertTrue(SettingsMapping.KEY_LAST_UPDATE_CHECK in values.values)

        store.update { it.copy(lastUpdateCheckAt = null) }

        assertFalse(SettingsMapping.KEY_LAST_UPDATE_CHECK in values.values)
        assertNull(PrefsSettingsStore(values).settings.value.lastUpdateCheckAt)
    }

    @Test
    fun `unknown enum names fall back to the default of that setting only`() {
        val values = FakeKeyValueStore(
            mapOf(
                SettingsMapping.KEY_WEEK_START to "TUESDAY",
                SettingsMapping.KEY_THEME_MODE to "PURPLE",
                SettingsMapping.KEY_SYNC_INTERVAL to "MIN_15",
                SettingsMapping.KEY_LAST_VIEW to 7,
            ),
        )
        val settings = PrefsSettingsStore(values).settings.value

        assertEquals(AppSettings().weekStart, settings.weekStart)
        assertEquals(AppSettings().themeMode, settings.themeMode)
        assertEquals(SyncInterval.MIN_15, settings.syncInterval)
        assertEquals(AppSettings().lastView, settings.lastView)
    }

    @Test
    fun `DA-07 the accent source defaults to Nextcloud and unknown or damaged values read as Nextcloud`() {
        assertEquals(AccentSource.NEXTCLOUD, PrefsSettingsStore(FakeKeyValueStore()).settings.value.accentSource)
        for (bad in listOf<Any?>("PURPLE", "nextcloud", "", 3, true, null)) {
            val settings = SettingsMapping.read(mapOf(SettingsMapping.KEY_ACCENT_SOURCE to bad))
            assertEquals(AccentSource.NEXTCLOUD, settings.accentSource, "value $bad")
        }
    }

    @Test
    fun `DA-07 every accent source is stored under accent_source by name and read back`() {
        assertEquals("accent_source", SettingsMapping.KEY_ACCENT_SOURCE)
        for (source in AccentSource.entries) {
            val values = FakeKeyValueStore()
            val store = PrefsSettingsStore(values)
            // The default is not written by an update that changes nothing, so go through another value first.
            store.update { it.copy(accentSource = AccentSource.entries.first { other -> other != source }) }
            store.update { it.copy(accentSource = source) }

            assertEquals(source.name, values.values["accent_source"])
            assertEquals(source, PrefsSettingsStore(values).settings.value.accentSource)
            assertEquals(source, SettingsMapping.read(mapOf(SettingsMapping.KEY_ACCENT_SOURCE to source.name)).accentSource)
        }
    }

    @Test
    fun `DA-07 a bad accent source does not disturb the other settings`() {
        val settings = SettingsMapping.read(
            mapOf(SettingsMapping.KEY_ACCENT_SOURCE to "PURPLE", SettingsMapping.KEY_THEME_MODE to "DARK", SettingsMapping.KEY_SYNC_INTERVAL to "MIN_15"),
        )

        assertEquals(AccentSource.NEXTCLOUD, settings.accentSource)
        assertEquals(ThemeMode.DARK, settings.themeMode)
        assertEquals(SyncInterval.MIN_15, settings.syncInterval)
    }

    @Test
    fun `ES-04 a default duration outside the offered values falls back to the default`() {
        for (bad in listOf(0, 10, 61, 999, -15)) {
            val settings = SettingsMapping.read(mapOf(SettingsMapping.KEY_DEFAULT_DURATION to bad))
            assertEquals(AppSettings().defaultDurationMinutes, settings.defaultDurationMinutes, "duration $bad")
        }
        for (good in listOf(15, 30, 45, 60, 90, 120)) {
            assertEquals(good, SettingsMapping.read(mapOf(SettingsMapping.KEY_DEFAULT_DURATION to good)).defaultDurationMinutes)
        }
    }

    @Test
    fun `AN-08 the hour height is limited to the allowed range`() {
        assertEquals(14, SettingsMapping.read(mapOf(SettingsMapping.KEY_HOUR_HEIGHT to 1)).hourHeightDp)
        assertEquals(160, SettingsMapping.read(mapOf(SettingsMapping.KEY_HOUR_HEIGHT to 5000)).hourHeightDp)
        assertEquals(100, SettingsMapping.read(mapOf(SettingsMapping.KEY_HOUR_HEIGHT to 100)).hourHeightDp)
    }

    @Test
    fun `values of the wrong type fall back to the defaults`() {
        val settings = SettingsMapping.read(
            mapOf(
                SettingsMapping.KEY_SHOW_WEEK_NUMBERS to "yes",
                SettingsMapping.KEY_DEFAULT_DURATION to "60",
                SettingsMapping.KEY_HOUR_HEIGHT to "tall",
                SettingsMapping.KEY_LAST_UPDATE_CHECK to "never",
                SettingsMapping.KEY_WIPE_NOTICE_PENDING to 1,
            ),
        )

        assertEquals(AppSettings(), settings)
    }

    @Test
    fun `an update time stored as an int is still read`() {
        assertEquals(42L, SettingsMapping.read(mapOf(SettingsMapping.KEY_LAST_UPDATE_CHECK to 42)).lastUpdateCheckAt)
    }

    @Test
    fun `the theme is stored under the file and key that the app reads before the first frame`() {
        val values = FakeKeyValueStore()
        PrefsSettingsStore(values).update { it.copy(themeMode = ThemeMode.LIGHT) }

        // ThemeBootstrap in :app reads PREFS_NAME "nck_settings", key "theme_mode", value = enum name.
        assertEquals("nck_settings", PrefsSettingsStore.FILE_NAME)
        assertEquals("theme_mode", SettingsMapping.KEY_THEME_MODE)
        assertEquals("LIGHT", values.values["theme_mode"])
    }

    @Test
    fun `all keys of a write are distinct and a version is stored`() {
        val written = SettingsMapping.toValues(custom)

        assertEquals(1, written[SettingsMapping.VERSION_KEY])
        assertEquals(17, written.size)
    }

    @Test
    fun `TE-03 the pause of the place services is stored, read back and cleared`() {
        val values = FakeKeyValueStore()
        PrefsSettingsStore(values).update { it.copy(placePausedUntil = 1_765_000_600_000L, placePauseMillis = 600_000L) }

        assertEquals(1_765_000_600_000L, values.values["place_paused_until"])
        assertEquals(600_000L, values.values["place_pause_millis"])
        val reread = PrefsSettingsStore(values).settings.value
        assertEquals(1_765_000_600_000L, reread.placePausedUntil)
        assertEquals(600_000L, reread.placePauseMillis)

        PrefsSettingsStore(values).update { it.copy(placePausedUntil = null, placePauseMillis = 0L) }
        assertEquals(null, PrefsSettingsStore(values).settings.value.placePausedUntil)
        assertEquals(0L, PrefsSettingsStore(values).settings.value.placePauseMillis)
    }

    @Test
    fun `a negative stored pause length is read as zero`() {
        val values = FakeKeyValueStore()
        values.values["place_pause_millis"] = -5L
        assertEquals(0L, PrefsSettingsStore(values).settings.value.placePauseMillis)
    }

    @Test
    fun `KO-06 the teardown marker and the notice flags are stored and read back`() {
        val values = FakeKeyValueStore()
        PrefsSettingsStore(values).update { it.copy(teardownPending = true, revokeFailedNoticePending = true) }

        assertEquals(true, values.values["teardown_pending"])
        assertEquals(true, values.values["revoke_failed_notice_pending"])
        val reread = PrefsSettingsStore(values).settings.value
        assertTrue(reread.teardownPending)
        assertTrue(reread.revokeFailedNoticePending)

        PrefsSettingsStore(values).update { it.copy(teardownPending = false) }
        assertFalse(PrefsSettingsStore(values).settings.value.teardownPending)
    }

    @Test
    fun `a failed write throws and leaves the state unchanged`() {
        val values = FakeKeyValueStore()
        val store = PrefsSettingsStore(values)
        values.writeFailure = IOException("disk full")

        assertFailsWith<IOException> { store.update { it.copy(teardownPending = true) } }

        assertFalse(store.settings.value.teardownPending)
        values.writeFailure = null
        store.update { it.copy(teardownPending = true) }
        assertTrue(store.settings.value.teardownPending)
    }
}
