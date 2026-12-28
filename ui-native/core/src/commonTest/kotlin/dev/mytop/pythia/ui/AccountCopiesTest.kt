package dev.mytop.pythia.ui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountCopiesTest {
    private fun record(text: String) = accountCopyPresentation(Json.parseToJsonElement(text).jsonObject)

    @Test
    fun localAndSyncedCopiesRemainDistinctAndLocalRemovalDoesNotImplyRevocation() {
        val local = record("""{"credential_storage":"pythia-synced","credential_copies":{"source":"local","local_copy":true,"inherited_copy":true}}""")
        assertTrue(local.canRemoveLocalCopy)
        assertTrue(local.description.contains("synced copies also exist"))
        assertTrue(local.description.contains("not encrypted by Pythia"))
        val inherited = record("""{"credential_storage":"pythia-synced","credential_copies":{"source":"inherited","local_copy":false,"inherited_copy":true}}""")
        assertFalse(inherited.canRemoveLocalCopy)
        assertTrue(inherited.description.contains("synced from another device"))
    }

    @Test
    fun malformedOrUnknownMetadataDoesNotOfferLocalRemoval() {
        val unknown = record("""{"credential_storage":"pythia-synced","credential_copies":{"source":"unknown","local_copy":null}}""")
        assertFalse(unknown.canRemoveLocalCopy)
        assertTrue(unknown.description.contains("Could not establish"))
        assertFalse(record("{}").canRemoveLocalCopy)
    }

    @Test
    fun providerManagedSessionAndConflictingIdentityHaveNoInventedSignOut() {
        val provider = record("""{"credential_storage":"provider-managed","credential_copies":{"source":"unknown","local_copy":false}}""")
        assertFalse(provider.canRemoveLocalCopy)
        assertTrue(provider.description.contains("does not offer provider sign-out or revocation"))
        val conflict = record("""{"identity_conflict":true,"credential_copies":{"source":"local","local_copy":true}}""")
        assertTrue(conflict.identityConflict)
        assertFalse(conflict.canRemoveLocalCopy)
    }
}
