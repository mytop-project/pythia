package dev.mytop.pythia.ui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ControllerDirectionTest {
    @Test
    fun dpadWinsOverOpposingStickAndOpposingDpadButtonsAreNeutral() {
        assertTrue(controllerDirectionDown(dpad = true, oppositeDpad = false, signedStick = -30_000, held = false))
        assertFalse(controllerDirectionDown(dpad = false, oppositeDpad = true, signedStick = 30_000, held = true))
        assertFalse(controllerDirectionDown(dpad = true, oppositeDpad = true, signedStick = 30_000, held = false))
    }

    @Test
    fun stickKeepsSeparatePressAndReleaseThresholds() {
        assertFalse(controllerDirectionDown(dpad = false, oppositeDpad = false, signedStick = 15_000, held = false))
        assertTrue(controllerDirectionDown(dpad = false, oppositeDpad = false, signedStick = 15_000, held = true))
    }
}
