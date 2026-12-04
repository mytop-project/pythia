package dev.mytop.pythia.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LibraryReturnFocusTest {
    @Test
    fun backWaitsForTheMissingCardAndUsesItsNewPositionAfterRefresh() {
        val target = "game-b"
        val before = mapOf("game-a" to 0, target to 1)
        val during = mapOf("game-a" to 0)
        val after = mapOf(target to 0, "game-a" to 1)

        assertEquals(1, libraryReturnFocusIndex(before[target], refreshing = false))
        assertNull(libraryReturnFocusIndex(during[target], refreshing = true))
        assertEquals(0, libraryReturnFocusIndex(after[target], refreshing = false))
        assertEquals(-1, libraryReturnFocusIndex(during[target], refreshing = false))
    }
}
