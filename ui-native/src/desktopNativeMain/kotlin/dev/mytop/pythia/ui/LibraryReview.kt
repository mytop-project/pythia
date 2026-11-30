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
    val scope = rememberCoroutineScope()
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
            val job = fields["job"]?.text()?.takeIf(String::isNotBlank)
            var stopping by remember(job) { mutableStateOf(false) }
            var stopError by remember(job) { mutableStateOf<Answer?>(null) }
            LoadingStatus(if (stopping) "Stopping the scan…" else "Looking for games… $folders folders checked, $games games found.")
            if (job != null) {
                TextButton(enabled = !stopping, onClick = {
                    if (!stopping) {
                        stopping = true
                        stopError = null
                        scope.launch {
                            val answer = connection.call { cancelJob(job).asAnswer() }
                            if (answer !is Answer.Ok) {
                                stopError = answer
                                stopping = false
                            }
                            refresh++
                        }
                    }
                }) { Text("Stop scan") }
            }
            stopError?.let { AnswerMessage(it) }
        }
        fields?.get("state")?.text() == "none" -> {
            fields["message"]?.text()?.takeIf(String::isNotBlank)?.let { AnswerMessage(snapshot, it) }
        }
        else -> {
            val job = fields?.get("job")?.text()
            val proposals = snapshot.rows("proposals")
            key(job, proposals) {
                fields?.get("root")?.text()?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                ScanNotes(snapshot.rows("errors"), snapshot.rows("skipped"))
                ReviewProposals(
                    connection, job, proposals, fields?.get("summary")?.text(),
                    onActivity = onActivity,
                    onRefresh = { refresh++ },
                )
            }
        }
    }
}

@Composable
private fun ScanNotes(errors: List<JsonObject>, skipped: List<JsonObject>) {
    if (errors.isEmpty() && skipped.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val counts = listOfNotNull(
        errors.size.takeIf { it > 0 }?.let { "$it with errors" },
        skipped.size.takeIf { it > 0 }?.let { "$it skipped" },
    ).joinToString(", ")
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide scan details" else "Show scan details ($counts)")
    }
    if (expanded) {
        LazyColumn(Modifier.heightIn(max = 200.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(errors + skipped) { note ->
                Column {
                    note["path"]?.text()?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    note["message"]?.text()?.let { Text(it) }
                }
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
    onRefresh: () -> Unit,
) {
    var excluded by remember { mutableStateOf(emptySet<Int>()) }
    var linked by remember {
        mutableStateOf(proposals.indices.filter { !proposals[it]["link_to"]?.text().isNullOrBlank() }.toSet())
    }
    var search by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Answer?>(null) }
    val scope = rememberCoroutineScope()
    Text("Review games", style = MaterialTheme.typography.titleMedium)
    summary?.let { Text(it) }
    TextButton(enabled = !submitting && !reviewJob.isNullOrBlank(), onClick = discard@{
        if (submitting || reviewJob.isNullOrBlank()) return@discard
        submitting = true
        result = null
        scope.launch {
            var discarded = false
            try {
                val response = connection.call { discardLookReview(reviewJob) }
                discarded = response is Answer.Ok
                if (discarded) onRefresh() else result = response
            } finally {
                if (!discarded) submitting = false
            }
        }
    }) { Text("Discard review") }
    if (proposals.isEmpty()) {
        Text("No games to add. Check Activity for scan details.")
        TextButton(onClick = onActivity) { Text("View Activity") }
        if (submitting) LoadingStatus("Updating review…")
        result?.let {
            AnswerMessage(it)
            TextButton(onClick = onRefresh) { Text("Refresh review") }
        }
        return
    }
    val selectedCount = proposals.indices.count { it !in excluded }
    val query = search.trim()
    val visible = remember(proposals, query) {
        proposals.indices.filter { index ->
            val proposal = proposals[index]
            query.isEmpty() || proposal["name"]?.text()?.contains(query, ignoreCase = true) == true ||
                (proposal["folders"] as? JsonArray).orEmpty().any { folder ->
                    (folder as? JsonObject)?.get("path")?.text()?.contains(query, ignoreCase = true) == true
                }
        }
    }
    OutlinedTextField(
        value = search, onValueChange = { search = it }, enabled = !submitting, singleLine = true,
        label = { Text("Search games or folders") }, modifier = Modifier.fillMaxWidth(),
    )
    val hiddenSelected = selectedCount - visible.count { it !in excluded }
    if (hiddenSelected > 0) Text("Selected outside this search: $hiddenSelected")
    if (visible.isEmpty()) Text("No games match your search.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !submitting && selectedCount < proposals.size, onClick = {
            excluded = emptySet()
        }) { Text("Select all") }
        TextButton(enabled = !submitting && selectedCount > 0, onClick = {
            excluded = proposals.indices.toSet()
        }) { Text("Clear selection") }
    }
    LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(visible, key = { it }) { index ->
            val proposal = proposals[index]
            val match = proposal["match"] as? JsonObject
            Column {
                ToggleRow(proposal["name"]?.text().orEmpty(), index !in excluded, enabled = !submitting) {
                    excluded = if (index in excluded) excluded - index else excluded + index
                }
                (proposal["folders"] as? JsonArray).orEmpty().forEach { folder ->
                    val details = folder as? JsonObject
                    details?.get("path")?.text()?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    details?.get("import_error")?.text()?.takeIf(String::isNotBlank)?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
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
    Button(enabled = !submitting && !reviewJob.isNullOrBlank() && selectedCount > 0, onClick = add@{
        if (submitting || reviewJob.isNullOrBlank() || selectedCount == 0) return@add
        val rows = JsonArray(proposals.mapIndexedNotNull { index, proposal ->
            if (index in excluded) return@mapIndexedNotNull null
            val match = proposal["match"] as? JsonObject
            JsonObject(if (index in linked && match != null) proposal + ("link_to" to match.getValue("game_id")) else proposal - "link_to")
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
    }) { Text(if (selectedCount == 1) "Add 1 game" else "Add $selectedCount games") }
    if (submitting) LoadingStatus("Updating review…")
    result?.let {
        AnswerMessage(it)
        TextButton(onClick = onRefresh) { Text("Refresh review") }
    }
}
