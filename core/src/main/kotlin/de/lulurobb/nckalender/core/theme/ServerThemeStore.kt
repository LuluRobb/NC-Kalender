package de.lulurobb.nckalender.core.theme

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Port for the cached accent color of the server of the account this process is bound to (DA-01, DA-07, architektur 9.5).
 * The cache lets the first frame use the right color without a request and keeps it while the device is offline.
 * `:platform` implements it on the entry of the account in the account registry (`RegistryServerThemeStore`), so the color
 * is read synchronously at construction and disappears with the account (logout, remote wipe).
 *
 * The value is one opaque ARGB color, or null for "none" (never read, no theming block, invalid color). What a null
 * means for the display (the standard blue, decision D2) is decided by the UI, not here.
 */
interface ServerThemeStore {
    /** The cached color; null = none. Changes only after a write succeeded. */
    val color: StateFlow<Int?>

    /**
     * Stores [color] durably, null deletes it. Returns true when the account has its place and holds [color] afterwards (also
     * when it held it before). Returns false and changes nothing while the account has no place for it (it is not in the
     * registry yet, or its teardown runs): the caller must not treat that as stored. Throws when the write fails; the cached
     * color stays as it was then.
     */
    suspend fun write(color: Int?): Boolean
}

/** Keeps the color in memory only. For tests and the UI-only phase. */
class InMemoryServerThemeStore(initial: Int? = null) : ServerThemeStore {
    private val current = MutableStateFlow(initial)

    /** How many writes were made. */
    @Volatile
    var writeCount: Int = 0
        private set

    /** When set, the next writes throw it and change nothing, like a failed durable write. */
    @Volatile
    var writeFailure: Throwable? = null

    /** When false, writes do nothing and report false, like an account that has no entry yet or is in teardown. */
    @Volatile
    var hasPlace: Boolean = true

    override val color: StateFlow<Int?> = current.asStateFlow()

    override suspend fun write(color: Int?): Boolean {
        writeFailure?.let { throw it }
        if (!hasPlace) return false
        if (current.value != color) {
            current.value = color
            writeCount++
        }
        return true
    }
}
