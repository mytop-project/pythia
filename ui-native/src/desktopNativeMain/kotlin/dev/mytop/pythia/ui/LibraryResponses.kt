package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.droidtop.lib.ui.contract.Answer
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.*

@Composable
internal fun AnswerMessage(answer: Answer?, success: String? = null) {
    when (answer) {
        null -> LoadingStatus("Loading…")
        is Answer.Ok -> if (success != null) Text(success, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        is Answer.Error -> Text(answer.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
        is Answer.Unavailable -> Text(answer.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        is Answer.Pending -> LoadingStatus()
    }
}

internal fun JsonElement?.catalogText(): String = when (this) {
    is JsonPrimitive -> contentOrNull.orEmpty().trim()
    is JsonArray -> map { it.text().trim() }.filter { it.isNotEmpty() }.joinToString(", ")
    else -> ""
}

internal fun JsonElement.text(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()
