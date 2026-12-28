package dev.mytop.pythia.ui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** Registry enablement is not an effective permission decision or a running-process status. */
data class PluginInventoryEntry(
    val id: String,
    val name: String,
    val enabled: Boolean?,
    val identityConflict: Boolean,
    val categories: List<String>,
    val version: String?,
    val author: String?,
    val origin: String?,
) {
    val status: String get() = when {
        identityConflict -> "Identity conflict"
        enabled == true -> "Enabled"
        enabled == false -> "Disabled"
        else -> "Enablement unknown"
    }
    val canChangeEnablement: Boolean get() = !identityConflict && enabled != null
}

private fun JsonObject.string(name: String): String? =
    (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(String::isNotBlank)
private fun JsonObject.flag(name: String): Boolean? =
    (get(name) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull

fun pluginInventory(records: List<JsonObject>): List<PluginInventoryEntry> = records
    .mapNotNull { record -> record.string("id")?.let { it to record } }
    .groupBy({ it.first }, { it.second })
    .map { (id, matches) ->
        val record = matches.singleOrNull()
        if (record == null || record.flag("identity_conflict") == true) {
            PluginInventoryEntry(id, id, null, true, emptyList(), null, null, null)
        } else {
            PluginInventoryEntry(
                id, record.string("display_name") ?: id, record.flag("enabled"), false,
                (record["categories"] as? JsonArray).orEmpty().mapNotNull {
                    (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content?.takeIf(String::isNotBlank)
                }.distinct(),
                record.string("version"), record.string("author"), record.string("origin"),
            )
        }
    }
    .sortedWith(compareBy({ it.name.lowercase() }, { it.id }))
