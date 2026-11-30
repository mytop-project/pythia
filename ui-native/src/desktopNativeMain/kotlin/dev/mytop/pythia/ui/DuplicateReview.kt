package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

@Composable
internal fun DuplicateReviewDialog(connection: PythiaConnection, onClose: () -> Unit, onActivity: () -> Unit) {
    var answer by remember(connection) { mutableStateOf<Answer?>(null) }
    var retry by remember(connection) { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Pair<JsonObject, JsonObject>?>(null) }
    var survivor by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<Answer?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, retry) {
        answer = null
        answer = connection.call { getMergeCandidates(timeoutMs = 120_000) }
    }
    val pairs = answer.rows("candidates").mapNotNull { row ->
        val a = row["a"] as? JsonObject ?: return@mapNotNull null
        val b = row["b"] as? JsonObject ?: return@mapNotNull null
        if (a["game_id"]?.text().isNullOrBlank() || b["game_id"]?.text().isNullOrBlank()) null else a to b
    }
    val pair = selected
    AlertDialog(
        onDismissRequest = { if (!submitting) onClose() },
        title = { Text(if (pair == null) "Possible duplicates" else "Choose the record to keep") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (pair == null) {
                    item {
                        when {
                            answer == null -> LoadingStatus("Looking for similar game records…")
                            answer !is Answer.Ok -> AnswerMessage(answer)
                            pairs.isEmpty() -> Text("No possible duplicates found.")
                            else -> Text("Review the names and paths before combining records.")
                        }
                    }
                    items(pairs) { (a, b) ->
                        Column {
                            TextButton(onClick = { selected = a to b }) { Text("${recordName(a)} / ${recordName(b)}") }
                            listOf(a, b).forEach { record ->
                                record["path"]?.text()?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                } else {
                    item { Text("Versions and store links move into the record you keep. The other library record is removed.") }
                    items(listOf(pair.first, pair.second)) { record ->
                        val id = record["game_id"]?.text()
                        Column {
                            ToggleRow(recordName(record), survivor == id, enabled = !submitting) { survivor = id }
                            record["path"]?.text()?.takeIf(String::isNotBlank)?.let { Text(it) }
                        }
                    }
                    item {
                        if (submitting) LoadingStatus("Starting merge…")
                        submitError?.let { AnswerMessage(it) }
                    }
                }
            }
        },
        confirmButton = {
            if (pair == null) {
                TextButton(enabled = answer != null, onClick = { retry++ }) { Text("Search again") }
            } else {
                TextButton(enabled = survivor != null && !submitting, onClick = merge@{
                    val keep = survivor ?: return@merge
                    if (submitting) return@merge
                    val remove = listOf(pair.first, pair.second).mapNotNull { it["game_id"]?.text() }
                        .firstOrNull { it != keep } ?: return@merge
                    submitting = true
                    submitError = null
                    scope.launch {
                        try {
                            val outcome = connection.call { mergeGames(keep, remove) }
                            if (outcome is Answer.Ok) {
                                onClose()
                                onActivity()
                            } else submitError = outcome
                        } finally {
                            submitting = false
                        }
                    }
                }) { Text("Combine records") }
            }
        },
        dismissButton = {
            TextButton(enabled = !submitting, onClick = {
                if (pair == null) onClose() else {
                    selected = null
                    survivor = null
                    submitError = null
                }
            }) { Text(if (pair == null) "Close" else "Back") }
        },
    )
}

private fun recordName(record: JsonObject): String = record["name"]?.text().orEmpty().ifBlank { "Unnamed game" }
