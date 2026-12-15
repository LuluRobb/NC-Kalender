package de.lulurobb.nckalender.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.ui.theme.NcTheme
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Instrumented test of the avatar (DESIGN 5, KO-12), written for a device or emulator: a readable picture file is shown as a picture, removing it brings the initials back,
 * a missing or broken file leaves the initials, and the cache is keyed by path and version.
 */
class AvatarInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var dir: File

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        dir = File(context.cacheDir, "avatar-test").apply { mkdirs() }
        AvatarImageCache.clear()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
        AvatarImageCache.clear()
    }

    private fun png(name: String, color: Int): File {
        val file = File(dir, name)
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }

    private fun show(avatar: AccountAvatar?, badge: Boolean = false) {
        rule.setContent {
            NcTheme(dark = false) { NcAccountAvatar("AM", "Anna Muster", avatar, badge = badge) }
        }
    }

    @Test
    fun a_readable_file_shows_the_picture_and_no_initials() {
        val file = png("a1.png", AndroidColor.RED)
        show(AccountAvatar(1, file.absolutePath, 1))
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(AVATAR_IMAGE_TAG).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(AVATAR_IMAGE_TAG).assertIsDisplayed()
        rule.onAllNodesWithTag(AVATAR_INITIALS_TAG).assertCountEquals(0)
    }

    @Test
    fun without_a_picture_the_initials_stand_on_the_palette_colour() {
        show(null)
        rule.onNodeWithTag(AVATAR_INITIALS_TAG).assertIsDisplayed()
        rule.onAllNodesWithTag(AVATAR_IMAGE_TAG).assertCountEquals(0)
    }

    @Test
    fun a_missing_or_broken_file_leaves_the_initials() {
        val broken = File(dir, "broken.png").apply { writeText("not an image") }
        show(AccountAvatar(1, broken.absolutePath, 1))
        rule.waitForIdle()
        rule.onNodeWithTag(AVATAR_INITIALS_TAG).assertIsDisplayed()
        rule.onAllNodesWithTag(AVATAR_IMAGE_TAG).assertCountEquals(0)
        assertNull(AvatarImageCache.load(AccountAvatar(1, File(dir, "missing.png").absolutePath, 1)))
    }

    @Test
    fun the_badge_does_not_change_the_picture_or_the_initials() {
        val file = png("a1.png", AndroidColor.BLUE)
        show(AccountAvatar(1, file.absolutePath, 1), badge = true)
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(AVATAR_IMAGE_TAG).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(AVATAR_IMAGE_TAG).assertIsDisplayed()
    }

    @Test
    fun the_cache_is_keyed_by_path_and_version() {
        val file = png("a1.png", AndroidColor.GREEN)
        val first = AccountAvatar(1, file.absolutePath, 1)
        val image = AvatarImageCache.load(first)
        assertNotNull(image)
        // Same path and version: the cached picture, even when the file is gone.
        file.delete()
        assertSame(image, AvatarImageCache.load(first))
        // A new version reads the file again: now it is missing.
        assertNull(AvatarImageCache.load(first.copy(version = 2)))
    }

    @Test
    fun retain_evicts_the_decoded_pictures_of_paths_that_left_the_map() {
        val kept = AccountAvatar(1, png("a1.png", AndroidColor.GREEN).absolutePath, 1)
        val gone = AccountAvatar(2, png("a2.png", AndroidColor.BLUE).absolutePath, 1)
        assertNotNull(AvatarImageCache.load(kept))
        assertNotNull(AvatarImageCache.load(gone))

        AvatarImageCache.retain(listOf(kept))

        assertNotNull(AvatarImageCache.cached(kept))
        assertNull(AvatarImageCache.cached(gone))
    }

    @Test
    fun removing_the_picture_brings_the_initials_back() {
        val file = png("a1.png", AndroidColor.RED)
        var avatar by mutableStateOf<AccountAvatar?>(AccountAvatar(1, file.absolutePath, 1))
        rule.setContent { NcTheme(dark = false) { NcAccountAvatar("AM", "Anna Muster", avatar) } }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(AVATAR_IMAGE_TAG).fetchSemanticsNodes().isNotEmpty() }
        // The picture is removed (the account has no custom picture any more): the initials come back.
        avatar = null
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(AVATAR_INITIALS_TAG).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithTag(AVATAR_IMAGE_TAG).assertCountEquals(0)
    }
}
