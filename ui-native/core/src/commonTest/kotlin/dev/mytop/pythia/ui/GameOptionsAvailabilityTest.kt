package dev.mytop.pythia.ui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GameOptionsAvailabilityTest {
    @Test fun confirmedRunningStateKeepsOptionsReachableWhileLaunchRefreshFinishes() {
        assertTrue(gameOptionsMayOpen(detailReady = true, busy = true, alreadyRunning = true))
        assertTrue(gameOptionsMayOpen(detailReady = true, busy = false, alreadyRunning = true))
    }

    @Test fun ordinaryBusyOrUnavailablePageDoesNotOpenOptions() {
        assertFalse(gameOptionsMayOpen(detailReady = true, busy = true, alreadyRunning = false))
        assertFalse(gameOptionsMayOpen(detailReady = false, busy = true, alreadyRunning = true))
        assertFalse(gameOptionsMayOpen(detailReady = false, busy = false, alreadyRunning = true))
        assertTrue(gameOptionsMayOpen(detailReady = true, busy = false, alreadyRunning = false))
    }
}
