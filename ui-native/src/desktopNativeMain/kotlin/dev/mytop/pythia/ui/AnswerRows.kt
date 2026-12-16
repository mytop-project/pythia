package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** The objects an answer lists under [name]; empty when the answer is not ok or has none. */
internal fun Answer?.rows(name: String): List<JsonObject> =
    ((this as? Answer.Ok)?.fields?.get(name) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
