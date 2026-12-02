package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
internal fun LibraryReview(connection: PythiaConnection, backendGeneration: Long?, onActivity: () -> Unit) {
    val scope = rememberCoroutineScope()
    var snapshotBackend by remember(connection) { mutableStateOf<Long?>(null) }
    var snapshot by remember(connection) { mutableStateOf<Answer.Ok?>(null) }
    var refreshError by remember(connection) { mutableStateOf<Answer?>(null) }
    var refreshing by remember(connection) { mutableStateOf(true) }
    var refresh by remember(connection) { mutableIntStateOf(0) }
    fun refreshReview() {
        refreshing = true
        refresh++
    }
    LaunchedEffect(connection, backendGeneration, refresh) {
        connection.viewRevisions
            .map { it["lookChanged"] }
            .distinctUntilChanged()
            .conflate()
            .collect {
                refreshing = true
                val answer = connection.callForGeneration(backendGeneration) { getLook() }
                if (answer is Answer.Ok) {
                    snapshot = answer
                    snapshotBackend = backendGeneration
                }
                refreshError = answer.takeUnless { it is Answer.Ok }
                refreshing = false
            }
    }
    val fields = snapshot?.fields
    val state = fields?.get("state")?.text()
    if (refreshing && state != "looking") {
        LoadingStatus(if (snapshot == null) "Loading folder review…" else "Refreshing folder review…")
    }
    refreshError?.takeUnless { refreshing }?.let {
        if (snapshot != null) Text("Couldn’t refresh. Showing the last loaded review.")
        AnswerMessage(it)
        TextButton(onClick = ::refreshReview) { Text("Retry loading review") }
    }
    val current = backendGeneration != null && snapshotBackend == backendGeneration &&
        !refreshing && refreshError == null
    when {
        fields == null -> Unit
        state == "looking" -> {
            val counts = fields["counts"] as? JsonObject
            val folders = counts?.get("folders")?.text() ?: "0"
            val games = counts?.get("games")?.text() ?: "0"
            val job = fields["job"]?.text()?.takeIf(String::isNotBlank)
            var stopping by remember(job) { mutableStateOf(false) }
            var stopError by remember(job) { mutableStateOf<Answer?>(null) }
            LoadingStatus(if (stopping) "Stopping the scan…" else "Looking for games… $folders folders checked, $games games found.")
            if (job != null) {
                TextButton(enabled = current && !stopping, onClick = {
                    if (current && !stopping) {
                        stopping = true
                        stopError = null
                        scope.launch {
                            val answer = connection.callForGeneration(backendGeneration) { cancelJob(job).asAnswer() }
                            if (answer !is Answer.Ok) {
                                stopError = answer
                                stopping = false
                            }
                            refreshReview()
                        }
                    }
                }) { Text("Stop scan") }
            }
            stopError?.let { AnswerMessage(it) }
        }
        state == "none" -> {
            fields["message"]?.text()?.takeIf(String::isNotBlank)?.let { AnswerMessage(snapshot, it) }
        }
        else -> {
            val job = fields["job"]?.text()
            val proposals = snapshot.rows("proposals")
            key(job, proposals) {
                fields["root"]?.text()?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                ScanNotes(snapshot.rows("errors"), snapshot.rows("skipped"))
                ReviewProposals(
                    connection, backendGeneration, job, proposals, fields["summary"]?.text(),
                    current = current,
                    onActivity = onActivity,
                    onRefresh = ::refreshReview,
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
    backendGeneration: Long?,
    reviewJob: String?,
    proposals: List<JsonObject>,
    summary: String?,
    current: Boolean,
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
    TextButton(enabled = current && !submitting && !reviewJob.isNullOrBlank(), onClick = discard@{
        if (!current || submitting || reviewJob.isNullOrBlank()) return@discard
        submitting = true
        result = null
        scope.launch {
            try {
                val response = connection.callForGeneration(backendGeneration) { discardLookReview(reviewJob) }
                if (response is Answer.Ok) onRefresh() else result = response
            } finally {
                submitting = false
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
    Button(enabled = current && !submitting && !reviewJob.isNullOrBlank() && selectedCount > 0, onClick = add@{
        if (!current || submitting || reviewJob.isNullOrBlank() || selectedCount == 0) return@add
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
                val response = connection.callForGeneration(backendGeneration) { addFromLook(request) }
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
