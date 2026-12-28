package dev.mytop.pythia.ui

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * Presentation of the backend's observed credential copies, not an account
 * authentication verdict or a Login facet permission grant. Only a known
 * local copy can offer the existing explicit remove-local action.
 */
data class AccountCopyPresentation(
    val description: String,
    val canRemoveLocalCopy: Boolean,
    val identityConflict: Boolean,
)

fun accountCopyPresentation(record: JsonObject): AccountCopyPresentation {
    val conflict = (record["identity_conflict"] as? JsonPrimitive)?.booleanOrNull == true
    if (conflict) return AccountCopyPresentation(
        "More than one provider uses this account identity. Account actions are unavailable.",
        false,
        true,
    )
    val copies = record["credential_copies"] as? JsonObject
    val local = (copies?.get("local_copy") as? JsonPrimitive)?.booleanOrNull
    val inherited = (copies?.get("inherited_copy") as? JsonPrimitive)?.booleanOrNull
    val source = (copies?.get("source") as? JsonPrimitive)?.contentOrNull
    val storage = (record["credential_storage"] as? JsonPrimitive)?.contentOrNull
    val copyText = when (source) {
        "local" -> if (inherited == true) "A saved copy is on this computer; synced copies also exist."
            else "A saved copy is on this computer."
        "inherited" -> "A saved copy is synced from another device."
        "mixed" -> "Declared sign-in details are present in both local and synced copies."
        "none" -> "No declared saved sign-in details were found."
        else -> "Could not establish where the declared sign-in details are stored."
    }
    val details = when (storage) {
        "provider-managed" -> "This provider manages its own sign-in. Pythia does not offer provider sign-out or revocation here."
        "pythia-synced" -> "$copyText These copies are in the synced library folder and are not encrypted by Pythia."
        else -> "$copyText This provider's own credential storage is not described."
    }
    return AccountCopyPresentation(
        details,
        local == true,
        false,
    )
}
