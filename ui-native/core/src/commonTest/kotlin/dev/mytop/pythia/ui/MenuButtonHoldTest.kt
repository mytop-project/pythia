package dev.mytop.pythia.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MenuButtonHoldTest {
    @Test
    fun shortPressTapsAndLongPressEmitsOnce() {
        val button = MenuButtonHold()
        assertNull(button.sample(down = true, acceptsInput = true, now = 0))
        assertEquals(MenuButtonHold.Edge.TAP, button.sample(down = false, acceptsInput = true, now = 100))
        assertNull(button.sample(down = true, acceptsInput = true, now = 200))
        assertEquals(MenuButtonHold.Edge.HOLD, button.sample(down = true, acceptsInput = true, now = 700))
        assertNull(button.sample(down = true, acceptsInput = true, now = 900))
        assertNull(button.sample(down = false, acceptsInput = true, now = 950))
    }

    @Test
    fun heldButtonDoesNotCrossAWindowChange() {
        val button = MenuButtonHold()
        assertNull(button.sample(down = true, acceptsInput = true, now = 0))
        assertNull(button.sample(down = true, acceptsInput = false, now = 100))
        assertNull(button.sample(down = true, acceptsInput = true, now = 900))
        assertNull(button.sample(down = false, acceptsInput = true, now = 950))
        assertNull(button.sample(down = true, acceptsInput = true, now = 1_000))
        assertEquals(MenuButtonHold.Edge.TAP, button.sample(down = false, acceptsInput = true, now = 1_100))
    }

    @Test
    fun releasingDuringFocusLossDoesNotTapOrHold() {
        val button = MenuButtonHold()
        assertNull(button.sample(down = true, acceptsInput = true, now = 0))
        assertNull(button.sample(down = false, acceptsInput = false, now = 600))
        assertNull(button.sample(down = false, acceptsInput = true, now = 650))
        assertNull(button.sample(down = true, acceptsInput = true, now = 700))
        assertEquals(MenuButtonHold.Edge.HOLD, button.sample(down = true, acceptsInput = true, now = 1_200))
    }
}
