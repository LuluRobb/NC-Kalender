package de.lulurobb.nckalender.platform.avatar

import de.lulurobb.nckalender.core.account.AccountKey
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.core.avatar.AvatarMeta
import de.lulurobb.nckalender.core.avatar.AvatarStore
import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.platform.account.AccountSlotNames
import de.lulurobb.nckalender.platform.keystore.EncryptedFile
import de.lulurobb.nckalender.platform.keystore.JsonCodecs
import de.lulurobb.nckalender.remote.avatar.AvatarAnswer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * [AvatarStore] on the files of the account slots (KO-12, architektur 16.16): `a<k>_avatar.png` (the normalized picture, only for
 * a custom one) and `a<k>_avatar.json` (`{"etag": "...", "custom": true|false}`) in [directory], which is `noBackupFilesDir`, the
 * folder of the other slot files. Every file is written through a `.tmp` file and an atomic rename (the same routine as the
 * encrypted files), so a reader never sees half a file. The files go with the account: `AndroidLocalDataWiper.forSlot` deletes
 * them, and the orphan sweep is the second net.
 *
 * Writing: the answer is applied under a mutex (one write at a time), and after it the registry entry of the slot is checked once
 * more; when it is gone or in teardown (a logout ran meanwhile) both files are deleted again and [write] returns false.
 * - [AvatarAnswer.Image]: [normalize] makes the stored picture; null (refused or undecodable) stores nothing and keeps the old
 *   picture. The picture file is written first, then the metadata, so metadata never describes a picture that is not there.
 * - [AvatarAnswer.Generated] and [AvatarAnswer.NotFound]: metadata with `custom = false` (NotFound has no ETag) first, then the
 *   old picture is deleted.
 * - [AvatarAnswer.NotModified]: only the modification time of the metadata file is touched; its content stays.
 *
 * [avatars] holds the pictures that are stored and usable, by slot key. It is built synchronously at construction from the files
 * of the ready registry entries (no empty first frame) and kept current by [write] and by the registry: an entry that disappears
 * or goes into teardown leaves the map. A picture counts only when its metadata says `custom = true`; a picture file without
 * readable metadata (a crash between the two writes) is ignored until the next answer. The `version` of an entry grows with
 * every write of its slot, so an image cache keyed by path and version never shows an old picture.
 *
 * The ETag, the bytes and the path never appear in a message or a log (SE-02).
 *
 * @param scope keeps [avatars] in line with the registry.
 * @param normalize [AvatarImageNormalizer.normalize]; a fake in the tests.
 */
internal class SlotAvatarStore(
    private val directory: File,
    private val registry: AccountRegistryStore,
    scope: CoroutineScope,
    private val normalize: (ByteArray) -> ByteArray?,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) : AvatarStore {

    private val writeLock = Mutex()

    private val current = MutableStateFlow(scanReady(registry.state.value))

    /** The stored, usable pictures by slot key. */
    val avatars: StateFlow<Map<AccountKey, AccountAvatar>> = current.asStateFlow()

    init {
        scope.launch {
            registry.state.collect { state ->
                val ready = readyKeys(state)
                current.update { map -> if (map.keys.all { it in ready }) map else map.filterKeys { it in ready } }
            }
        }
    }

    override fun meta(key: AccountKey): AvatarMeta? {
        val file = File(directory, AccountSlotNames.of(key).avatarMetaName)
        return try {
            if (!file.isFile || file.length() > MAX_META_BYTES) return null
            val json = JsonCodecs.parseObject(file.readBytes()) ?: return null
            val custom = JsonCodecs.boolean(json, "custom") ?: return null
            AvatarMeta(JsonCodecs.string(json, "etag"), custom)
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun write(key: AccountKey, answer: AvatarAnswer): Boolean =
        withContext(ioDispatcher) {
            writeLock.withLock {
                if (!isReady(key)) return@withLock false
                val names = AccountSlotNames.of(key)
                val image = File(directory, names.avatarImageName)
                val metaFile = File(directory, names.avatarMetaName)
                when (answer) {
                    is AvatarAnswer.Image -> {
                        if (answer.custom) {
                            val png = normalize(answer.bytes) ?: return@withLock false
                            EncryptedFile.writeAtomically(image, png)
                            EncryptedFile.writeAtomically(metaFile, metaBytes(answer.etag, custom = true))
                        } else {
                            storeWithoutImage(image, metaFile, answer.etag)
                        }
                    }
                    is AvatarAnswer.Generated -> storeWithoutImage(image, metaFile, answer.etag)
                    AvatarAnswer.NotFound -> storeWithoutImage(image, metaFile, null)
                    AvatarAnswer.NotModified -> {
                        if (meta(key) == null) return@withLock false
                        metaFile.setLastModified(clock())
                    }
                }
                if (!isReady(key)) {
                    // A logout or teardown ran while the files were written: nothing of this slot may stay.
                    deleteAll(names.avatarImageName, names.avatarMetaName)
                    current.update { it - key }
                    return@withLock false
                }
                // A 304 changes nothing a screen shows: no new version, so the image cache keeps its decoded picture.
                if (answer !== AvatarAnswer.NotModified) publish(key, image, meta(key))
                true
            }
        }

    /** Metadata with `custom = false`, then the picture of an earlier answer is deleted. */
    private fun storeWithoutImage(image: File, metaFile: File, etag: String?) {
        EncryptedFile.writeAtomically(metaFile, metaBytes(etag, custom = false))
        EncryptedFile.deleteFile(image)
    }

    /** Puts the picture of [key] into [avatars] when it is stored and custom, else removes it. */
    private fun publish(key: AccountKey, image: File, meta: AvatarMeta?) {
        if (meta?.custom == true && image.isFile) {
            val modified = image.lastModified()
            current.update { map ->
                val version = maxOf(modified, (map[key]?.version ?: 0L) + 1)
                map + (key to AccountAvatar(key, image.absolutePath, version))
            }
        } else {
            current.update { it - key }
        }
    }

    private fun deleteAll(vararg names: String) {
        for (name in names) {
            for (file in listOf(File(directory, name), File(directory, name + TEMP_SUFFIX))) {
                try {
                    EncryptedFile.deleteFile(file)
                } catch (_: Exception) {
                    // The wipe of the slot and the orphan sweep remove what is left.
                }
            }
        }
    }

    private fun isReady(key: AccountKey): Boolean = key in readyKeys(registry.state.value)

    private fun scanReady(state: AccountRegistryState?): Map<AccountKey, AccountAvatar> {
        val result = mutableMapOf<AccountKey, AccountAvatar>()
        for (key in readyKeys(state)) {
            val image = File(directory, AccountSlotNames.of(key).avatarImageName)
            if (image.isFile && meta(key)?.custom == true) {
                result[key] = AccountAvatar(key, image.absolutePath, image.lastModified())
            }
        }
        return result
    }

    private fun readyKeys(state: AccountRegistryState?): Set<AccountKey> =
        state?.accounts?.filter { it.ready }?.map { it.key }?.toSet().orEmpty()

    private fun metaBytes(etag: String?, custom: Boolean): ByteArray =
        buildJsonObject {
            put("etag", etag)
            put("custom", custom)
        }.toString().toByteArray(Charsets.UTF_8)

    private companion object {
        const val MAX_META_BYTES = 16L * 1024
        const val TEMP_SUFFIX = ".tmp"
    }
}
