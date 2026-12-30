package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

/** A native profile is not active capability until the actual agent is serving. */
enum class DesktopWatchCapability(val label: String) {
    AVAILABLE("Available"),
    UNSUPPORTED("Not supported by this build"),
    NOT_SERVING("Host service is not running"),
    UNKNOWN("Unavailable"),
}

private fun JsonObject.string(name: String): String? =
    (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(String::isNotBlank)
private fun JsonObject.flag(name: String): Boolean? =
    (get(name) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
private fun JsonObject.positiveLong(name: String): Long? =
    (get(name) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it > 0L }
private val fullPeerId = Regex("[0-9a-f]{64}")

fun desktopWatchCapability(answer: Answer): DesktopWatchCapability {
    val fields = (answer as? Answer.Ok)?.fields ?: return DesktopWatchCapability.UNKNOWN
    val serving = (fields["serving"] as? JsonObject)?.string("state")
    if (serving in setOf("off", "stopped")) return DesktopWatchCapability.NOT_SERVING
    if (serving != "serving") return DesktopWatchCapability.UNKNOWN
    return when (fields.flag("desktop_watch")) {
        true -> DesktopWatchCapability.AVAILABLE
        false -> DesktopWatchCapability.UNSUPPORTED
        null -> DesktopWatchCapability.UNKNOWN
    }
}

/** Legacy stream_sharing=all is not consent. Desktop access has its own current-pairing marker. */
data class DesktopWatchDevice(
    val id: String,
    val name: String,
    val pairedAt: Long?,
    val trusted: Boolean?,
    val launch: Boolean?,
    val marker: Boolean?,
    val sharing: String?,
    val capability: DesktopWatchCapability,
    val identityConflict: Boolean = false,
) {
    val displayName get() = "$name · ${id.take(8)}"
    val validPair get() = !identityConflict && pairedAt != null
    val effective get() = validPair && capability == DesktopWatchCapability.AVAILABLE &&
        trusted == true && launch == true && marker == true && sharing == "all"
    val canGrant get() = validPair && capability == DesktopWatchCapability.AVAILABLE &&
        trusted == true && launch == true && marker == false && sharing == "all"
    // A saved permission can be withdrawn even when the host is not currently available to stream.
    val canRevoke get() = validPair && marker == true
    val status: String get() = when {
        !validPair -> "Pairing identity unavailable"
        effective -> "Desktop allowed"
        marker == true -> "Saved desktop consent, not active"
        marker == null -> "Desktop consent unknown"
        else -> "Desktop not allowed"
    }
    val explanation: String get() = when {
        !validPair -> "The current pairing could not be identified."
        marker == null -> "The backend did not report this device's explicit desktop consent."
        capability != DesktopWatchCapability.AVAILABLE -> capability.label
        trusted != true -> "A trusted pairing is required."
        launch != true -> "Game launch permission is required."
        sharing == "games" -> "Games-only sharing does not permit the desktop."
        sharing != "all" -> "The streaming policy is unknown."
        effective -> "This device has explicit permission to view and control the entire desktop."
        else -> "Allowing desktop access lets this paired device view and control the entire desktop, and audio where supported. Starting a game otherwise shares its game windows only."
    }
}

/** null is an unavailable or malformed inventory, not an empty pairing list. */
fun desktopWatchDevices(answer: Answer, capability: DesktopWatchCapability): List<DesktopWatchDevice>? {
    val fields = (answer as? Answer.Ok)?.fields ?: return null
    val rows = fields["devices"] as? JsonArray ?: return null
    val records = rows.map { it as? JsonObject ?: return null }
    if (records.any { it.string("id")?.matches(fullPeerId) != true }) return null
    return records.groupBy { requireNotNull(it.string("id")) }.map { (id, matches) ->
        val record = matches.singleOrNull()
        DesktopWatchDevice(
            id = id,
            name = record?.string("name") ?: "Paired device",
            pairedAt = record?.positiveLong("paired_ms"),
            trusted = record?.flag("trusted"),
            launch = record?.flag("launch"),
            marker = record?.flag("desktop_watch"),
            sharing = record?.string("stream_sharing"),
            capability = capability,
            identityConflict = record == null,
        )
    }.sortedWith(compareBy({ it.name.lowercase() }, { it.id }))
}

/** Never carry a consent action across a removed, re-paired, duplicate or changed device. */
fun DesktopWatchDevice.samePair(other: DesktopWatchDevice): Boolean =
    validPair && other.validPair && id == other.id && pairedAt == other.pairedAt
