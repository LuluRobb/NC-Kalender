package de.lulurobb.nckalender.ui.components

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** KO-12: the cache of the decoded profile pictures is keyed by path and version and drops entries of paths that left the map. */
class PathVersionCacheTest {

    @Test
    fun `an entry is found by path and version only`() {
        val cache = PathVersionCache<String>(8)
        cache.put("/a1.png", 1, "one")

        assertEquals("one", cache.get("/a1.png", 1))
        assertNull(cache.get("/a1.png", 2))
        assertNull(cache.get("/a2.png", 1))
    }

    @Test
    fun `retainPaths evicts the entries of paths that are no longer listed`() {
        val cache = PathVersionCache<String>(8)
        cache.put("/a1.png", 1, "one")
        cache.put("/a2.png", 1, "two")
        cache.put("/a3.png", 4, "three")

        cache.retainPaths(setOf("/a2.png"))

        assertNull(cache.get("/a1.png", 1))
        assertEquals("two", cache.get("/a2.png", 1))
        assertNull(cache.get("/a3.png", 4))
        assertEquals(1, cache.size)
    }

    @Test
    fun `retainPaths with an empty set empties the cache and keeps it usable`() {
        val cache = PathVersionCache<String>(8)
        cache.put("/a1.png", 1, "one")

        cache.retainPaths(emptySet())

        assertEquals(0, cache.size)
        cache.put("/a1.png", 2, "again")
        assertEquals("again", cache.get("/a1.png", 2))
    }

    @Test
    fun `all versions of a path that is still listed stay`() {
        val cache = PathVersionCache<String>(8)
        cache.put("/a1.png", 1, "old")
        cache.put("/a1.png", 2, "new")

        cache.retainPaths(setOf("/a1.png"))

        assertEquals(2, cache.size)
    }

    @Test
    fun `the least recently used entry goes first when the limit is reached`() {
        val cache = PathVersionCache<String>(2)
        cache.put("/a.png", 1, "a")
        cache.put("/b.png", 1, "b")
        cache.get("/a.png", 1)
        cache.put("/c.png", 1, "c")

        assertEquals("a", cache.get("/a.png", 1))
        assertNull(cache.get("/b.png", 1))
        assertEquals("c", cache.get("/c.png", 1))
        assertEquals(2, cache.size)
    }

    @Test
    fun `clear removes everything`() {
        val cache = PathVersionCache<String>(8)
        cache.put("/a.png", 1, "a")

        cache.clear()

        assertEquals(0, cache.size)
    }
}
