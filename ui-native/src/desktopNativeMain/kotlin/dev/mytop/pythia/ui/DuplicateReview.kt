package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Composable
internal fun DuplicateReviewDialog(
    connection: PythiaConnection,
    backendGeneration: Long?,
    onClose: () -> Unit,
    onActivity: () -> Unit,
) {
    var answer by remember(connection) { mutableStateOf<Answer?>(null) }
    var retry by remember(connection) { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<List<JsonObject>?>(null) }
    var survivor by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var keepingSeparate by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<Answer?>(null) }
    val scope = rememberCoroutineScope()
    val reviewingGroup = selected != null
    LaunchedEffect(connection, backendGeneration, retry, reviewingGroup) {
        if (!reviewingGroup) {
            connection.libraryRevision.collect {
                answer = null
                answer = connection.callForGeneration(backendGeneration) { getMergeCandidates(timeoutMs = 120_000) }
            }
        }
    }
    val groups = answer.rows("groups").mapNotNull { row ->
        val records = (row["members"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { !it["game_id"]?.text().isNullOrBlank() }.distinctBy { it["game_id"]?.text() }
        records.takeIf { it.size > 1 }?.let { it to (row["reason"]?.text() == "name") }
    }
    val group = selected
    AlertDialog(
        onDismissRequest = { if (!submitting) onClose() },
        title = { Text(if (group == null) "Possible duplicates" else "Choose the record to keep") },
        text = {
            val listModifier = Modifier.heightIn(max = 360.dp)
            LazyColumn(
                if (group == null) listModifier else listModifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (group == null) {
                    item {
                        when {
                            answer == null -> LoadingStatus("Looking for similar game records…")
                            answer !is Answer.Ok -> AnswerMessage(answer)
                            groups.isEmpty() -> Text("No possible duplicates found.")
                            else -> Text("Review the names and paths before combining records.")
                        }
                        if ((answer as? Answer.Ok)?.fields?.get("has_dismissed_groups")?.text() == "true") {
                            TextButton(enabled = !submitting, onClick = restore@{
                                if (submitting) return@restore
                                submitting = true
                                submitError = null
                                scope.launch {
                                    try {
                                        val outcome = connection.callForGeneration(backendGeneration) { restoreDismissedMergeGroups() }
                                        if (outcome is Answer.Ok) {
                                            answer = null
                                            retry++
                                        } else submitError = outcome
                                    } finally {
                                        submitting = false
                                    }
                                }
                            }) { Text("Restore dismissed suggestions") }
                        }
                        if (submitting) LoadingStatus("Restoring suggestions…")
                        submitError?.let { AnswerMessage(it) }
                    }
                    items(groups) { (records, similarNames) ->
                        Column {
                            TextButton(enabled = !submitting, onClick = { submitError = null; selected = records }) {
                                Text(records.map(::recordName).distinct().joinToString(" / "))
                            }
                            Text(if (similarNames) "Similar names. Compare both records." else "${records.size} matching records")
                            records.forEach { record ->
                                record["path"]?.text()?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                } else {
                    item { Text("Versions, store links, and notes move into the record you keep. The newest favourite setting is kept. The other library records are removed.") }
                    items(group) { record ->
                        val id = record["game_id"]?.text()
                        Row(
                            modifier = Modifier.fillMaxWidth().selectable(
                                selected = survivor == id,
                                enabled = !submitting,
                                role = Role.RadioButton,
                                onClick = { survivor = id },
                            ).padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = survivor == id, enabled = !submitting, onClick = null)
                            Column {
                                Text(recordName(record))
                                Text(
                                    record["path"]?.text().orEmpty().ifBlank { "No local path recorded" },
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                val versions = (record["versions"] as? JsonArray).orEmpty()
                                    .map { it.text() }.filter(String::isNotBlank)
                                if (versions.isNotEmpty()) {
                                    Text("Versions: ${versions.joinToString()}", style = MaterialTheme.typography.bodySmall)
                                }
                                val stores = (record["stores"] as? JsonArray).orEmpty()
                                    .map { it.text() }.filter(String::isNotBlank)
                                if (stores.isNotEmpty()) {
                                    Text("Stores: ${stores.joinToString()}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    item {
                        TextButton(enabled = !submitting, onClick = separate@{
                            if (submitting) return@separate
                            submitting = true
                            keepingSeparate = true
                            submitError = null
                            scope.launch {
                                try {
                                    val ids = group.mapNotNull { it["game_id"]?.text() }
                                    val outcome = connection.callForGeneration(backendGeneration) { dismissMergeGroup(JsonArray(ids.map(::JsonPrimitive))) }
                                    if (outcome is Answer.Ok) {
                                        answer = null
                                        selected = null
                                        survivor = null
                                        retry++
                                    } else submitError = outcome
                                } finally {
                                    keepingSeparate = false
                                    submitting = false
                                }
                            }
                        }) { Text("Keep records separate") }
                        if (submitting) LoadingStatus(if (keepingSeparate) "Saving review…" else "Starting merge…")
                        submitError?.let { AnswerMessage(it) }
                    }
                }
            }
        },
        confirmButton = {
            if (group == null) {
                TextButton(enabled = answer != null && !submitting, onClick = { submitError = null; retry++ }) { Text("Search again") }
            } else {
                TextButton(enabled = survivor != null && !submitting, onClick = merge@{
                    val keep = survivor ?: return@merge
                    if (submitting) return@merge
                    val remove = group.mapNotNull { it["game_id"]?.text() }.filter { it != keep }
                    if (remove.isEmpty()) return@merge
                    submitting = true
                    submitError = null
                    scope.launch {
                        try {
                            val outcome = connection.callForGeneration(backendGeneration) {
                                if (remove.size == 1) mergeGames(keep, remove.single())
                                else mergeCluster(keep, JsonArray(remove.map(::JsonPrimitive)))
                            }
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
                if (group == null) onClose() else {
                    selected = null
                    survivor = null
                    submitError = null
                }
            }) { Text(if (group == null) "Close" else "Back") }
        },
    )
}

private fun recordName(record: JsonObject): String = record["name"]?.text().orEmpty().ifBlank { "Unnamed game" }
