package dev.mytop.pythia.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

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
    @Test fun sameVersionOffersKeepTheirExactSourceAndRecord() {
        val steam = SteamUpdate("game", "Game", "620", "101")
        assertTrue(steam.matchesOffer("steam", "620", "101", "local_manifest"))
        assertFalse(steam.matchesOffer("f95checker", "620", "101", "local_manifest"))
        assertFalse(steam.matchesOffer("steam", "621", "101", "local_manifest"))
        assertFalse(steam.matchesOffer("steam", "620", "102", "local_manifest"))
        assertFalse(steam.matchesOffer("steam", "620", "101", "remote_guess"))
        assertTrue(steam.copy(version = null).matchesOffer("steam", "620", null, "local_manifest"))
        val ids = listOf(
            versionOfferIdentity("steam", "620", "101", null),
            versionOfferIdentity("f95checker", "620", "101", null),
            versionOfferIdentity("f95checker", "621", "101", "/copy/a"),
            versionOfferIdentity("f95checker", "621", "101", "/copy/b"),
        )
        assertEquals(ids.size, ids.distinct().size)
    }
}
