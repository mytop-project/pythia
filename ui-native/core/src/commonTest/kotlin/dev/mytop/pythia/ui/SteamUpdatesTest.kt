package dev.mytop.pythia.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SteamUpdatesTest {
    private fun card(id: String, appid: String? = "440", version: String? = "123", installed: Boolean = true) =
        SteamUpdateEvidence(id, "Game $id", installed, appid, version)

    @Test fun installedExactCardIsOffered() {
        val update = steamUpdateCandidates(listOf(card("a"))).single()
        assertEquals("a", update.gameId)
        assertEquals("440", update.appid)
        assertEquals("123", update.version)
    }

    @Test fun unknownTargetStaysNull() {
        assertNull(steamUpdateCandidates(listOf(card("a", version = null))).single().version)
    }

    @Test fun cardsWithoutPendingEvidenceOrInstallAreNotOffered() {
        assertTrue(steamUpdateCandidates(listOf(card("a", appid = null), card("b", installed = false))).isEmpty())
    }

    @Test fun malformedAppidOrVersionIsNotOffered() {
        val cards = listOf(card("a", appid = "0"), card("b", appid = "04"), card("c", appid = "4x"), card("d", version = " "), card("e", version = "0"), card("f", version = "not-a-build"))
        assertTrue(steamUpdateCandidates(cards).isEmpty())
    }

    @Test fun repeatedGameIdDropsEveryCopy() {
        val offered = steamUpdateCandidates(listOf(card("a"), card("a"), card("b")))
        assertEquals(listOf("b"), offered.map { it.gameId })
    }

    @Test fun unavailableOrRefreshingSnapshotDoesNotExposeStaleActions() {
        val cards = listOf(card("a"))
        assertEquals(cards, currentSteamEvidence(cards, refreshing = false, failed = false))
        assertNull(currentSteamEvidence(cards, refreshing = true, failed = false))
        assertNull(currentSteamEvidence(cards, refreshing = false, failed = true))
        assertNull(currentSteamEvidence(null, refreshing = false, failed = false))
    }
}
