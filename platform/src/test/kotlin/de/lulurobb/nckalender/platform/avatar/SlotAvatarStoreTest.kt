package de.lulurobb.nckalender.platform.avatar

import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.core.avatar.AvatarMeta
import de.lulurobb.nckalender.remote.avatar.AvatarAnswer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** KO-12, architektur 16.16: the files of the profile pictures per slot, written atomically, with the map the screens read. */
@OptIn(ExperimentalCoroutinesApi::class)
class SlotAvatarStoreTest {

    @TempDir
    lateinit var dir: File

    /** A registry whose state a test sets directly (also from inside the normalizer, to race a logout against a write). */
    private class FakeRegistry(initial: AccountRegistryState?) : AccountRegistryStore {
        val flow = MutableStateFlow(initial)
        override val state: StateFlow<AccountRegistryState?> = flow

        override suspend fun update(transform: (AccountRegistryState) -> AccountRegistryState) {
            flow.value = transform(checkNotNull(flow.value))
        }

        override suspend fun initialise(state: AccountRegistryState) {
            if (flow.value == null) flow.value = state
        }
    }

    private fun entry(key: Int, teardown: TeardownKind? = null) =
        RegisteredAccount(key, "https://nextcloud.example.org", "user$key", "user$key", null, false, Instant.ofEpochMilli(key * 1000L), teardown)

    private fun stateOf(vararg entries: RegisteredAccount) = AccountRegistryState(entries.toList(), entries.firstOrNull()?.key, null, 20)

    private var normalized = 0

    /** Normalizer fake: the "picture" is the input with a prefix; a body that starts with "bad" is refused. */
    private val fakeNormalize: (ByteArray) -> ByteArray? = { bytes ->
        normalized++
        if (String(bytes).startsWith("bad")) null else "PNG:".toByteArray() + bytes
    }

    private var now = 5_000_000L

    private fun TestScope.store(registry: AccountRegistryStore, normalize: (ByteArray) -> ByteArray? = fakeNormalize): SlotAvatarStore =
        SlotAvatarStore(dir, registry, backgroundScope, normalize, Dispatchers.Unconfined) { now }.also { runCurrent() }

    private fun image(text: String, etag: String? = "\"e-$text\"") = AvatarAnswer.Image(text.toByteArray(), "image/png", etag, custom = true)

    private fun file(name: String) = File(dir, name)

    private fun metaText(key: Int) = file("a${key}_avatar.json").readText()

    @Test
    fun `an image is normalized, stored with its metadata and published`() = runTest {
        val registry = FakeRegistry(stateOf(entry(1)))
        val store = store(registry)

        val stored = store.write(1, image("one"))

        assertTrue(stored)
        assertEquals("PNG:one", file("a1_avatar.png").readText())
        assertEquals(AvatarMeta("\"e-one\"", true), store.meta(1))
        val avatar = store.avatars.value.getValue(1)
        assertEquals(file("a1_avatar.png").absolutePath, avatar.path)
        assertEquals(1, avatar.key)
        assertEquals(emptyList(), dir.list()!!.filter { it.endsWith(".tmp") }, "a temporary file is left")
    }

    @Test
    fun `the ETag is stored exactly as received, with quotes and the weak marker`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))

        store.write(1, image("one", etag = "W/\"abc\\def\""))

        assertEquals("W/\"abc\\def\"", store.meta(1)!!.etag)
    }

    @Test
    fun `the version grows with every picture written for the slot`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        store.write(1, image("one"))
        val first = store.avatars.value.getValue(1).version

        store.write(1, image("two"))
        val second = store.avatars.value.getValue(1).version
        store.write(1, image("three"))
        val third = store.avatars.value.getValue(1).version

        assertTrue(second > first && third > second, "$first $second $third")
        assertEquals("PNG:three", file("a1_avatar.png").readText())
    }

    @Test
    fun `a picture that cannot be normalized stores nothing and keeps the old one`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        store.write(1, image("one"))
        val before = store.avatars.value

        val stored = store.write(1, image("bad picture", etag = "\"new\""))

        assertFalse(stored)
        assertEquals("PNG:one", file("a1_avatar.png").readText())
        assertEquals("\"e-one\"", store.meta(1)!!.etag)
        assertEquals(before, store.avatars.value)
    }

    @Test
    fun `a picture that cannot be normalized for a slot without data leaves nothing behind`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))

        assertFalse(store.write(1, image("bad")))

        assertEquals(emptyList(), dir.list()!!.toList())
        assertNull(store.meta(1))
    }

    @Test
    fun `a generated picture stores metadata only and deletes the old picture`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        store.write(1, image("one"))

        assertTrue(store.write(1, AvatarAnswer.Generated("\"gen\"")))

        assertFalse(file("a1_avatar.png").exists())
        assertEquals(AvatarMeta("\"gen\"", false), store.meta(1))
        assertTrue(store.avatars.value.isEmpty())
    }

    @Test
    fun `an Image answer that is not custom is stored like a generated one`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        normalized = 0

        assertTrue(store.write(1, AvatarAnswer.Image("x".toByteArray(), "image/png", "\"e\"", custom = false)))

        assertEquals(0, normalized)
        assertFalse(file("a1_avatar.png").exists())
        assertEquals(AvatarMeta("\"e\"", false), store.meta(1))
    }

    @Test
    fun `a missing picture stores metadata without an ETag and deletes the old picture`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        store.write(1, image("one"))

        assertTrue(store.write(1, AvatarAnswer.NotFound))

        assertFalse(file("a1_avatar.png").exists())
        assertEquals(AvatarMeta(null, false), store.meta(1))
        assertTrue(store.avatars.value.isEmpty())
    }

    @Test
    fun `NotModified keeps the content, touches the metadata and does not change the version`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        store.write(1, image("one"))
        val metaBefore = metaText(1)
        val avatarBefore = store.avatars.value
        file("a1_avatar.json").setLastModified(1_000L)
        now = 9_000_000L

        assertTrue(store.write(1, AvatarAnswer.NotModified))

        assertEquals(metaBefore, metaText(1))
        assertEquals(9_000_000L, file("a1_avatar.json").lastModified())
        assertEquals("PNG:one", file("a1_avatar.png").readText())
        assertEquals(avatarBefore, store.avatars.value)
    }

    @Test
    fun `NotModified without stored metadata stores nothing`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))

        assertFalse(store.write(1, AvatarAnswer.NotModified))

        assertEquals(emptyList(), dir.list()!!.toList())
    }

    @Test
    fun `an entry that is not ready or does not exist is refused and nothing is written`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1), entry(2, TeardownKind.LOGOUT))))
        normalized = 0

        assertFalse(store.write(2, image("two")))
        assertFalse(store.write(3, image("three")))
        assertFalse(store.write(2, AvatarAnswer.NotFound))

        assertEquals(0, normalized)
        assertEquals(emptyList(), dir.list()!!.toList())
    }

    @Test
    fun `an entry that disappears while the picture is written leaves nothing behind`() = runTest {
        val registry = FakeRegistry(stateOf(entry(1), entry(2)))
        val store = store(registry) { bytes ->
            // The logout of slot 1 finishes while the picture is being processed.
            registry.flow.value = stateOf(entry(2))
            "PNG:".toByteArray() + bytes
        }

        val stored = store.write(1, image("one"))

        assertFalse(stored)
        assertEquals(emptyList(), dir.list()!!.toList())
        assertNull(store.meta(1))
        assertTrue(store.avatars.value.isEmpty())
    }

    @Test
    fun `an entry that goes into teardown while the picture is written leaves nothing behind, also an older picture`() = runTest {
        val registry = FakeRegistry(stateOf(entry(1)))
        var tearDown = false
        val store = store(registry) { bytes ->
            if (tearDown) registry.flow.value = stateOf(entry(1, TeardownKind.LOGOUT))
            bytes
        }
        assertTrue(store.write(1, image("first")))
        tearDown = true

        assertFalse(store.write(1, image("second")))

        assertEquals(emptyList(), dir.list()!!.toList())
        assertTrue(store.avatars.value.isEmpty())
    }

    @Test
    fun `damaged metadata reads as nothing stored`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        val meta = file("a1_avatar.json")

        for (content in listOf("", "not json", "[1,2]", "\"text\"", "{}", "{\"etag\":\"x\"}", "{\"etag\":\"x\",\"custom\":\"true\"}", "{\"etag\":\"x\",\"custom\":1}", "{\"etag\":")) {
            meta.writeText(content)
            assertNull(store.meta(1), content)
        }
        meta.writeBytes(ByteArray(100_000) { 'a'.code.toByte() })
        assertNull(store.meta(1), "oversized")
        meta.delete()
        assertNull(store.meta(1), "missing")
    }

    @Test
    fun `metadata with a null or missing ETag is valid`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))

        file("a1_avatar.json").writeText("{\"etag\":null,\"custom\":false}")
        assertEquals(AvatarMeta(null, false), store.meta(1))

        file("a1_avatar.json").writeText("{\"custom\":true}")
        assertEquals(AvatarMeta(null, true), store.meta(1))
    }

    @Test
    fun `a damaged metadata file is replaced by the next answer`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        file("a1_avatar.json").writeText("garbage")

        assertTrue(store.write(1, image("one")))

        assertEquals(AvatarMeta("\"e-one\"", true), store.meta(1))
    }

    @Test
    fun `the map is built from the files of the ready entries by the first scan`() = runTest {
        val registry = FakeRegistry(stateOf(entry(1), entry(2), entry(3), entry(4, TeardownKind.LOGOUT), entry(5)))
        // 1: picture and custom metadata. 2: metadata says generated, a stale picture is left. 3: picture without metadata.
        // 4: in teardown. 6: no entry. 5: damaged metadata.
        file("a1_avatar.png").writeText("p1")
        file("a1_avatar.json").writeText("{\"etag\":\"x\",\"custom\":true}")
        file("a2_avatar.png").writeText("p2")
        file("a2_avatar.json").writeText("{\"etag\":null,\"custom\":false}")
        file("a3_avatar.png").writeText("p3")
        file("a4_avatar.png").writeText("p4")
        file("a4_avatar.json").writeText("{\"etag\":\"x\",\"custom\":true}")
        file("a6_avatar.png").writeText("p6")
        file("a6_avatar.json").writeText("{\"etag\":\"x\",\"custom\":true}")
        file("a5_avatar.png").writeText("p5")
        file("a5_avatar.json").writeText("###")
        file("a1_avatar.png").setLastModified(1_234_000L)

        val store = store(registry)

        // The helper let the first scan run on the (test) IO dispatcher.
        assertEquals(setOf(1), store.avatars.value.keys)
        val avatar = store.avatars.value.getValue(1)
        assertEquals(file("a1_avatar.png").absolutePath, avatar.path)
        assertEquals(1_234_000L, avatar.version)
    }

    @Test
    fun `the map is empty without a registry and without files`() = runTest {
        assertTrue(store(FakeRegistry(null)).avatars.value.isEmpty())
        assertTrue(store(FakeRegistry(stateOf(entry(1)))).avatars.value.isEmpty())
    }

    @Test
    fun `an entry that disappears or goes into teardown leaves the map`() = runTest {
        val registry = FakeRegistry(stateOf(entry(1), entry(2), entry(3)))
        val store = store(registry)
        for (key in 1..3) store.write(key, image("p$key"))
        runCurrent()
        assertEquals(setOf(1, 2, 3), store.avatars.value.keys)

        registry.flow.value = stateOf(entry(1), entry(2, TeardownKind.REMOTE_WIPE))
        runCurrent()

        assertEquals(setOf(1), store.avatars.value.keys)
    }

    @Test
    fun `construction reads no file, the map is empty until the scan ran on the IO dispatcher`() = runTest {
        val registry = FakeRegistry(stateOf(entry(1)))
        file("a1_avatar.png").writeText("p1")
        file("a1_avatar.json").writeText("{\"etag\":\"x\",\"custom\":true}")

        val store = SlotAvatarStore(dir, registry, backgroundScope, fakeNormalize, Dispatchers.Unconfined) { now }
        assertTrue(store.avatars.value.isEmpty(), "initials first, no disk scan in the constructor")

        runCurrent()

        assertEquals(setOf(1), store.avatars.value.keys)
    }

    @Test
    fun `the first scan does not undo what a write published or deleted before it ran`() = runTest {
        val registry = FakeRegistry(stateOf(entry(1), entry(2)))
        file("a1_avatar.png").writeText("old1")
        file("a1_avatar.json").writeText("{\"etag\":\"x\",\"custom\":true}")
        val store = SlotAvatarStore(dir, registry, backgroundScope, fakeNormalize, Dispatchers.Unconfined) { now }

        assertTrue(store.write(1, AvatarAnswer.NotFound))
        assertTrue(store.write(2, image("two")))
        val published = store.avatars.value.getValue(2)
        runCurrent()

        assertEquals(mapOf(2 to published), store.avatars.value, "slot 1 stays deleted, slot 2 keeps its published version")
    }

    @Test
    fun `the first scan leaves out an entry that left the registry meanwhile`() = runTest {
        val registry = FakeRegistry(stateOf(entry(1), entry(2)))
        for (k in 1..2) {
            file("a${k}_avatar.png").writeText("p$k")
            file("a${k}_avatar.json").writeText("{\"etag\":\"x\",\"custom\":true}")
        }
        val store = SlotAvatarStore(dir, registry, backgroundScope, fakeNormalize, Dispatchers.Unconfined) { now }
        registry.flow.value = stateOf(entry(2))

        runCurrent()

        assertEquals(setOf(2), store.avatars.value.keys)
    }

    @Test
    fun `hasImage tells whether the picture file exists`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        assertFalse(store.hasImage(1))

        store.write(1, image("one"))
        assertTrue(store.hasImage(1))

        store.write(1, AvatarAnswer.NotFound)
        assertFalse(store.hasImage(1))
    }

    @Test
    fun `NotModified cannot repair a custom picture whose file is gone`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        store.write(1, image("one"))
        file("a1_avatar.png").delete()
        file("a1_avatar.json").setLastModified(1_000L)

        assertFalse(store.write(1, AvatarAnswer.NotModified))

        assertEquals(1_000L, file("a1_avatar.json").lastModified(), "nothing was touched")
    }

    @Test
    fun `NotModified is stored for metadata without a picture`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        store.write(1, AvatarAnswer.Generated("\"g\""))

        assertTrue(store.write(1, AvatarAnswer.NotModified))
    }

    /** A registry that switches its state after a number of reads of `state.value`, to race a logout against the publish of a write. */
    @OptIn(ExperimentalForInheritanceCoroutinesApi::class)
    private class HookedRegistry(initial: AccountRegistryState?) : AccountRegistryStore {
        val flow = MutableStateFlow(initial)
        var readsLeft = -1
        var flip: (() -> Unit)? = null

        override val state: StateFlow<AccountRegistryState?> = object : StateFlow<AccountRegistryState?> by flow {
            override val value: AccountRegistryState?
                get() {
                    val seen = flow.value
                    if (readsLeft > 0 && --readsLeft == 0) flip?.invoke()
                    return seen
                }
        }

        override suspend fun update(transform: (AccountRegistryState) -> AccountRegistryState) {
            flow.value = transform(checkNotNull(flow.value))
        }

        override suspend fun initialise(state: AccountRegistryState) {
            if (flow.value == null) flow.value = state
        }
    }

    @Test
    fun `a slot that goes into teardown between the final check and the publish does not stay in the map`() = runTest {
        val registry = HookedRegistry(stateOf(entry(1)))
        val store = store(registry)
        registry.flip = { registry.flow.value = stateOf(entry(1, TeardownKind.LOGOUT)) }
        // Reads of a write: the check at the start, the final check (the flip comes right after it), then the publish.
        registry.readsLeft = 2

        val stored = store.write(1, image("one"))

        // The registry collector has not run (no runCurrent): only the publish itself can keep the slot out of the map.
        assertFalse(stored)
        assertTrue(store.avatars.value.isEmpty())
        assertEquals(emptyList(), dir.list()!!.toList())
    }

    @Test
    fun `the avatar types never show path or ETag in toString`() = runTest {
        val store = store(FakeRegistry(stateOf(entry(1))))
        store.write(1, image("one", etag = "\"secret-etag\""))

        val text = store.avatars.value.getValue(1).toString() + store.meta(1).toString()

        assertFalse(text.contains("secret"))
        assertFalse(text.contains(dir.name))
    }
}
