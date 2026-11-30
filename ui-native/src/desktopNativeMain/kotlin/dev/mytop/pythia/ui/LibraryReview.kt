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
import kotlinx.serialization.json.*

@Composable
internal fun LibraryReview(connection: PythiaConnection, onActivity: () -> Unit) {
    val events by connection.events.collectAsState()
    var snapshot by remember(connection) { mutableStateOf<Answer?>(null) }
    var refresh by remember(connection) { mutableIntStateOf(0) }
    LaunchedEffect(connection, refresh, events.firstOrNull { it.name == "lookChanged" }?.number) {
        snapshot = connection.call { getLook() }
    }
    val fields = (snapshot as? Answer.Ok)?.fields
    when {
        snapshot == null -> LoadingStatus("Loading folder review…")
        snapshot !is Answer.Ok -> {
            AnswerMessage(snapshot)
            TextButton(onClick = { refresh++ }) { Text("Retry loading review") }
        }
        fields?.get("state")?.text() == "looking" -> {
            val counts = fields["counts"] as? JsonObject
            val folders = counts?.get("folders")?.text() ?: "0"
            val games = counts?.get("games")?.text() ?: "0"
            LoadingStatus("Looking for games… $folders folders checked, $games games found.")
        }
        fields?.get("state")?.text() != "none" -> {
            val job = fields?.get("job")?.text()
            key(job) {
                ReviewProposals(connection, job, snapshot.rows("proposals"), fields?.get("summary")?.text(), onActivity)
            }
        }
    }
}

@Composable
private fun ReviewProposals(
    connection: PythiaConnection,
    reviewJob: String?,
    proposals: List<JsonObject>,
    summary: String?,
    onActivity: () -> Unit,
) {
    var excluded by remember { mutableStateOf(emptySet<Int>()) }
    var linked by remember { mutableStateOf(emptySet<Int>()) }
    var submitting by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Answer?>(null) }
    val scope = rememberCoroutineScope()
    Text("Review games", style = MaterialTheme.typography.titleMedium)
    summary?.let { Text(it) }
    if (proposals.isEmpty()) {
        Text("No games to add. Check Activity for scan details.")
        TextButton(onClick = onActivity) { Text("View Activity") }
        return
    }
    LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(proposals.indices.toList(), key = { it }) { index ->
            val proposal = proposals[index]
            val match = proposal["match"] as? JsonObject
            Column {
                ToggleRow(proposal["name"]?.text().orEmpty(), index !in excluded, enabled = !submitting) {
                    excluded = if (index in excluded) excluded - index else excluded + index
                }
                (proposal["folders"] as? JsonArray).orEmpty().forEach { folder ->
                    (folder as? JsonObject)?.get("path")?.text()?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                if (!match?.get("game_id")?.text().isNullOrBlank()) {
                    ToggleRow("Link to ${match?.get("name")?.text() ?: "the existing game"}", index in linked,
                        enabled = !submitting && index !in excluded) {
                        linked = if (index in linked) linked - index else linked + index
                    }
                }
            }
        }
    }
    Button(enabled = !submitting && !reviewJob.isNullOrBlank() && excluded.size < proposals.size, onClick = add@{
        if (submitting || reviewJob.isNullOrBlank()) return@add
        val rows = JsonArray(proposals.mapIndexedNotNull { index, proposal ->
            if (index in excluded) return@mapIndexedNotNull null
            val match = proposal["match"] as? JsonObject
            JsonObject(if (index in linked && match != null) proposal + ("link_to" to match.getValue("game_id")) else proposal)
        })
        result = null
        submitting = true
        scope.launch {
            try {
                val request = buildJsonObject {
                    put("review_job", reviewJob)
                    put("rows", rows)
                }
                val response = connection.call { addFromLook(request) }
                if (response is Answer.Ok) onActivity() else result = response
            } finally {
                submitting = false
            }
        }
    }) { Text("Add selected games") }
    if (submitting) LoadingStatus("Starting import…")
    result?.let { AnswerMessage(it) }
}
