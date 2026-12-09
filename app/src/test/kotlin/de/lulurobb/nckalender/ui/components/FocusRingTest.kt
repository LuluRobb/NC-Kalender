package de.lulurobb.nckalender.ui.components

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FocusRingTest {

    @Test
    fun `the ring shows for focus with keyboard input`() {
        assertTrue(showsFocusRing(focused = true, keyboardInput = true))
    }

    @Test
    fun `focus without keyboard input shows no ring`() {
        assertFalse(showsFocusRing(focused = true, keyboardInput = false))
    }

    @Test
    fun `no focus shows no ring`() {
        assertFalse(showsFocusRing(focused = false, keyboardInput = true))
        assertFalse(showsFocusRing(focused = false, keyboardInput = false))
    }
}
