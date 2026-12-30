package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopWatchAccessTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val available = DesktopWatchCapability.AVAILABLE
    private fun answer(json: String) = Answer.Ok(Json.parseToJsonElement(json).jsonObject)
    private fun record(id: String, marker: String = "false", launch: String = "true",
                       trusted: String = "true", sharing: String = "all", epoch: Long = 100) =
        """{"id":"$id","name":"Fixture","paired_ms":$epoch,"desktop_watch":$marker,"launch":$launch,"trusted":$trusted,"stream_sharing":"$sharing"}"""
    private fun devices(vararg records: String, capability: DesktopWatchCapability = available) =
        desktopWatchDevices(answer("""{"devices":[${records.joinToString(",")}]}"""), capability)!!

    @Test fun actualServingCapabilityIsRequired() {
        assertEquals(available, desktopWatchCapability(answer("""{"serving":{"state":"serving"},"desktop_watch":true}""")))
        assertEquals(DesktopWatchCapability.UNSUPPORTED, desktopWatchCapability(answer("""{"serving":{"state":"serving"},"desktop_watch":false}""")))
        assertEquals(DesktopWatchCapability.NOT_SERVING, desktopWatchCapability(answer("""{"serving":{"state":"off"},"desktop_watch":true}""")))
        assertEquals(DesktopWatchCapability.UNKNOWN, desktopWatchCapability(answer("""{"serving":{"state":"serving"},"desktop_watch":"true"}""")))
    }

    @Test fun explicitSeparateConsentNeverFollowsLegacyAll() {
        val peers = devices(record(a, marker = "true"), record(b))
        assertTrue(peers[0].effective)
        assertTrue(peers[0].canRevoke)
        assertFalse(peers[1].effective)
        assertFalse(peers[1].canRevoke)
        assertFalse(peers[0].canGrant)
        assertTrue(peers[1].canGrant)
        assertTrue(peers[1].explanation.contains("audio where supported"))
    }

    @Test fun gamesOnlyMissingLaunchAndUntrustedDenyEffectiveAccess() {
        for (peer in devices(record(a, sharing = "games"), record(b, launch = "false")) +
            devices(record(a, trusted = "false"), record(b, sharing = "future"))) {
            assertFalse(peer.effective)
            assertFalse(peer.canGrant)
        }
    }

    @Test fun disabledCapabilityDoesNotExposeGrantButSavedMarkerCanBeRemoved() {
        val peers = devices(record(a, marker = "true"), record(b), capability = DesktopWatchCapability.UNSUPPORTED)
        assertFalse(peers[0].effective)
        assertTrue(peers[0].canRevoke)
        assertFalse(peers[1].canRevoke)
        assertFalse(peers[1].canGrant)
    }

    @Test fun malformedMarkerAndDuplicateOrRepairedIdentityNeverAuthorize() {
        assertNull(devices(record(a, marker = "\"false\"")).single().marker)
        assertFalse(devices(record(a, marker = "\"false\"")).single().canGrant)
        val duplicate = devices(record(a), record(a)).single()
        assertFalse(duplicate.validPair)
        assertFalse(duplicate.canRevoke)
        assertFalse(duplicate.canGrant)
        val old = devices(record(a)).single()
        assertFalse(old.samePair(devices(record(a, epoch = 101)).single()))
        assertTrue(old.samePair(devices(record(a)).single()))
    }

    @Test fun missingInventoryIsNotAnEmptyPairingList() {
        assertNull(desktopWatchDevices(answer("""{}"""), available))
        assertNull(desktopWatchDevices(answer("""{"devices":[{"id":"short"}]}"""), available))
        assertEquals(emptyList(), devices())
    }
}
