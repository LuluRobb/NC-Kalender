package de.lulurobb.nckalender.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.theme.NcShapes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import de.lulurobb.nckalender.model.account.AccountAvatar
import kotlinx.coroutines.Dispatchers
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.withContext

/**
 * The decoded profile pictures (KO-12), a small cache keyed by file path and version: the platform replaces the file and raises the
 * version for every new picture, so an old picture is never shown for a new file. The pictures are 256 x 256 (about 256 KB each), so
 * eight entries stay far below any memory limit. A file that cannot be read or decoded gives null (the screens then show the initials).
 */
internal object AvatarImageCache {

    private const val MAX_ENTRIES = 8

    private val cache = PathVersionCache<ImageBitmap>(MAX_ENTRIES)

    /** The cached picture, or null when it was not decoded yet (or is evicted). Safe on any thread. */
    fun cached(avatar: AccountAvatar): ImageBitmap? = cache.get(avatar.path, avatar.version)

    /**
     * Drops the pictures of files that are no longer in [avatars] (the slot was removed or its picture deleted), so a decoded picture of
     * a removed account does not stay in memory. Entries of old versions of a path that is still listed stay until the LRU limit drops them.
     */
    fun retain(avatars: Collection<AccountAvatar>) = cache.retainPaths(avatars.mapTo(HashSet()) { it.path })

    /** The picture of [avatar]: from the cache, else decoded from the file. Blocking; call it off the main thread. Null on any failure. */
    fun load(avatar: AccountAvatar): ImageBitmap? {
        cached(avatar)?.let { return it }
        val decoded = try {
            BitmapFactory.decodeFile(avatar.path)?.asImageBitmap()
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } ?: return null
        cache.put(avatar.path, avatar.version, decoded)
        return decoded
    }

    /** Empties the cache (tests). */
    fun clear() = cache.clear()
}

/**
 * A small LRU cache keyed by file path and version, without Android classes so it can be tested on the JVM. All calls are
 * synchronized. [retainPaths] removes every entry whose path is not in the given set.
 */
internal class PathVersionCache<V : Any>(private val maxEntries: Int) {

    private class Key(val path: String, val version: Long) {
        override fun equals(other: Any?): Boolean = other is Key && path == other.path && version == other.version

        override fun hashCode(): Int = path.hashCode() * 31 + version.hashCode()
    }

    private val entries = object : LinkedHashMap<Key, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, V>): Boolean = size > maxEntries
    }

    @Synchronized
    fun get(path: String, version: Long): V? = entries[Key(path, version)]

    @Synchronized
    fun put(path: String, version: Long, value: V) {
        entries[Key(path, version)] = value
    }

    @Synchronized
    fun retainPaths(paths: Set<String>) {
        entries.keys.retainAll { it.path in paths }
    }

    @Synchronized
    fun clear() = entries.clear()

    @get:Synchronized
    val size: Int get() = entries.size
}

/**
 * The profile picture of an account as an [ImageBitmap] for [NcAvatar], or null while it is read, when there is none or when the file is
 * unusable; then the avatar shows initials. The file is decoded on [Dispatchers.IO] with [BitmapFactory]; a picture that was shown before
 * (same path and version) is taken from the cache in the same frame, so a list that scrolls or a sheet that opens shows no flicker.
 */
@Composable
fun rememberAvatarImage(avatar: AccountAvatar?): ImageBitmap? {
    var image by remember(avatar) { mutableStateOf(avatar?.let(AvatarImageCache::cached)) }
    LaunchedEffect(avatar) {
        image = if (avatar == null) {
            null
        } else {
            AvatarImageCache.cached(avatar) ?: withContext(Dispatchers.IO) { AvatarImageCache.load(avatar) }
        }
    }
    return image
}

/**
 * [NcAvatar] of an account: the stored profile picture [avatar] when there is one (read through [rememberAvatarImage]), else the initials on
 * the palette colour of [seed] (the display name, else the user id, KO-12).
 */
@Composable
fun NcAccountAvatar(
    initials: String,
    seed: String,
    avatar: AccountAvatar?,
    modifier: Modifier = Modifier,
    size: Dp = NcTheme.dimens.avatar,
    badge: Boolean = false,
    badgeRing: Color = NcTheme.colors.group,
) {
    NcAvatar(initials, modifier, image = rememberAvatarImage(avatar), seed = seed, size = size, badge = badge, badgeRing = badgeRing)
}

/**
 * The profile picture button at the right end of the top bar of the calendar (KO-07, DESIGN 6.2): the avatar 32 in a 48 x 48 touch target
 * without a frame. The avatar is decoration, [description] ("Konto <Name>. Konten wechseln und verwalten") is what screen readers say.
 */
@Composable
fun NcAccountButton(
    initials: String,
    seed: String,
    avatar: AccountAvatar?,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(NcTheme.dimens.touchTarget)
            .clip(NcShapes.circle)
            .ncFocusRing(NcShapes.circle)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.clearAndSetSemantics {}) { NcAccountAvatar(initials, seed, avatar, size = 32.dp) }
    }
}
