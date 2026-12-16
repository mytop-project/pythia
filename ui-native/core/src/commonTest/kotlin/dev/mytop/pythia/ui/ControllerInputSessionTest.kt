package dev.mytop.pythia.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ControllerInputSessionTest {
    @Test
    fun queuedMovementAndConfirmCannotCrossAReconnect() {
        var connected = true
        val first = ControllerInputSession { connected }
        first.finishSample()
        var selected = "first game"
        var launched: String? = null
        val pending = listOf<() -> Unit>({ selected = "second game" }, { launched = selected })
        assertTrue(first.acceptsInput(sameWindow = true))

        connected = false
        assertFalse(first.canDeliver())
        first.detach()
        connected = true
        val replacement = ControllerInputSession { connected }
        assertFalse(replacement.acceptsInput(sameWindow = true))
        pending.forEach { action -> if (first.canDeliver()) action() }

        assertEquals("first game", selected)
        assertEquals(null, launched)

        replacement.finishSample()
        assertTrue(replacement.acceptsInput(sameWindow = true))
        launched = selected
        assertEquals("first game", launched)
    }
}
