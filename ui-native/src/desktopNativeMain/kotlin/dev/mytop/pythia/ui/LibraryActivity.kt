package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.ActionRow
import dev.droidtop.shell.gamepad.GamingActionSheet
import dev.droidtop.shell.gamepad.GamingMenuPanel
import dev.droidtop.shell.gamepad.input.onPad
import dev.droidtop.shell.gamepad.ShellProgressBar
import dev.droidtop.shell.gamepad.LocalShellWindow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
internal fun ActivityPage(
    connection: PythiaConnection,
    onViewUpdates: () -> Unit,
    requestedJob: String?,
    onJobOpened: () -> Unit,
) {
    var intake by remember(connection) { mutableStateOf<Answer?>(null) }
    var review by remember(connection) { mutableStateOf<JsonObject?>(null) }
    var submittedReview by remember(connection) { mutableStateOf<String?>(null) }
    var inspectedJob by remember(connection) { mutableStateOf<String?>(null) }
    LaunchedEffect(requestedJob) {
        if (requestedJob != null) {
            inspectedJob = requestedJob
            onJobOpened()
        }
    }
    var copiedFolderToImport by remember(connection) { mutableStateOf<String?>(null) }
    var pendingClearJobs by remember(connection) { mutableStateOf<List<String>?>(null) }
    var jobQuery by remember(connection) { mutableStateOf("") }
    var answer by remember(connection) { mutableStateOf<Answer?>(null) }
    var result by remember(connection) { mutableStateOf<Answer?>(null) }
    var working by remember(connection) { mutableStateOf<String?>(null) }
    val busy = working != null
    var jobsRefresh by remember(connection) { mutableIntStateOf(0) }
    var intakeRefresh by remember(connection) { mutableIntStateOf(0) }
    var jobsError by remember(connection) { mutableStateOf<Answer?>(null) }
    var jobFeedback by remember(connection) { mutableStateOf<Pair<String, Answer>?>(null) }
    var workingJob by remember(connection) { mutableStateOf<String?>(null) }
    var intakeError by remember(connection) { mutableStateOf<Answer?>(null) }
    var retryingJobs by remember(connection) { mutableStateOf(false) }
    var retryingIntake by remember(connection) { mutableStateOf(false) }
    val scope = androidx.compose.runtime.key(connection) { rememberCoroutineScope() }
    LaunchedEffect(connection, jobsRefresh) {
        connection.viewRevisions
            .map { it["jobsChanged"] }
            .distinctUntilChanged()
            .conflate()
            .collect {
                val snapshot = connection.call { getJobs() }
                jobsError = snapshot.takeUnless { it is Answer.Ok }
                if (snapshot is Answer.Ok) answer = snapshot
                retryingJobs = false
            }
    }
    LaunchedEffect(connection, intakeRefresh) {
        connection.viewRevisions
            .map { it["intakeChanged"] }
            .distinctUntilChanged()
            .conflate()
            .collect {
                val snapshot = connection.call { getIntake() }
                intakeError = snapshot.takeUnless { it is Answer.Ok }
                if (snapshot is Answer.Ok) intake = snapshot
                retryingIntake = false
            }
    }
    val (activeJobs, finishedJobs) = answer.rows("jobs").partition { it["state"]?.text() == "running" }
    val jobs = activeJobs + finishedJobs
    val decisions = intake.rows("decisions").mapNotNull { decision ->
        decision["path"]?.text()?.takeIf { it.isNotBlank() }?.let { it to decision }
    }.distinctBy { it.first }
    val decisionsByPath = decisions.toMap()
    fun statusLabel(job: JsonObject): String {
        val state = job["state"]?.text()
        return when {
            state == "failed" -> "Failed"
            job["cancelled"]?.text() == "true" -> "Cancelled"
            state == "done" -> "Completed"
            state == "running" && job["stopping"]?.text() == "true" -> "Stopping…"
            state == "running" && job["review_path"]?.text()?.isNotBlank() == true -> "Waiting for review"
            state == "running" -> "Running"
            else -> state.orEmpty()
        }
    }
    val query = jobQuery.trim()
    val visibleJobs = if (query.isEmpty()) jobs else jobs.filter { job ->
        statusLabel(job).contains(query, ignoreCase = true) || listOf("title", "detail", "summary", "state").any { field ->
            job[field]?.text()?.contains(query, ignoreCase = true) == true
        }
    }
    fun runJobAction(message: String, jobId: String? = null, action: suspend () -> Answer) {
        if (working != null) return
        working = message
        workingJob = jobId
        result = null
        jobFeedback = null
        scope.launch {
            try {
                val outcome = action()
                if (jobId == null) result = outcome else jobFeedback = jobId to outcome
                jobsRefresh++
            } finally {
                working = null
                workingJob = null
            }
        }
    }
    fun clearJobs(ids: List<String>) {
        if (ids.isEmpty()) return
        val selected = JsonArray(ids.map { JsonPrimitive(it) })
        runJobAction("Clearing finished jobs…") { connection.call { clearSelectedFinishedJobs(selected) } }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Activity", style = MaterialTheme.typography.titleLarge) }
        item {
            val checkingUpdates = jobs.any { it["kind"]?.text() == "updates" && it["state"]?.text() == "running" }
            TextButton(enabled = !busy && !checkingUpdates && answer is Answer.Ok, onClick = {
                runJobAction("Requesting an update check…") { connection.call { checkUpdates() } }
            }) { Text(if (checkingUpdates) "Checking F95zone for updates…" else "Check F95zone for updates") }
            TextButton(onClick = onViewUpdates) { Text("View games with updates") }
        }
        submittedReview?.let { name ->
            item {
                Text(
                    "Review submitted for $name.",
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (decisions.isNotEmpty()) {
            item { Text("Games to review", style = MaterialTheme.typography.titleMedium) }
            items(decisions, key = { "review:${it.first}" }) { (path, decision) ->
                TextButton(enabled = intakeError == null, onClick = { submittedReview = null; review = decision }) {
                    Text(decision["name"]?.text()?.takeIf { it.isNotBlank() } ?: path)
                }
            }
        }
        item { TextButton(enabled = !busy && !retryingJobs && jobsError == null && finishedJobs.any { it["state"]?.text() in listOf("done", "failed") }, onClick = {
            if (!busy && !retryingJobs && jobsError == null) {
                val ids = finishedJobs.mapNotNull { it["id"]?.text()?.takeIf(String::isNotBlank) }
                if (finishedJobs.any { it["state"]?.text() == "failed" && it["copied_imported"]?.text() != "true" && !it["copied_folder"]?.text().isNullOrBlank() }) {
                    pendingClearJobs = ids
                } else {
                    clearJobs(ids)
                }
            }
        }) { Text("Clear all finished jobs") } }
        item {
            if (workingJob == null || visibleJobs.none { it["id"]?.text() == workingJob }) {
                working?.let { LoadingStatus(it) }
            }
            jobFeedback?.takeIf { (id, _) -> visibleJobs.none { it["id"]?.text() == id } }?.let { (_, outcome) ->
                val stopping = (outcome as? Answer.Ok)?.fields?.get("stopping")?.text() == "true"
                AnswerMessage(outcome, if (stopping) "Cancellation requested." else null)
            }
            if ((answer == null && jobsError == null) || (intake == null && intakeError == null)) {
                LoadingStatus("Loading activity…")
            }
            if (jobsError != null && answer != null) Text("Showing the last loaded jobs.")
            if (intakeError != null && intake != null) Text("Showing the last loaded games to review.")
            if (retryingJobs || retryingIntake) LoadingStatus("Refreshing activity…")
            if (!retryingJobs) jobsError?.let { AnswerMessage(it) }
            if (!retryingIntake) intakeError?.let { AnswerMessage(it) }
            if (jobsError != null || intakeError != null) {
                TextButton(enabled = !busy && !retryingJobs && !retryingIntake, onClick = retry@{
                    if (retryingJobs || retryingIntake) return@retry
                    if (jobsError != null) {
                        retryingJobs = true
                        jobsRefresh++
                    }
                    if (intakeError != null) {
                        retryingIntake = true
                        intakeRefresh++
                    }
                }) { Text("Retry loading activity") }
            }
            result?.let {
                val fields = (it as? Answer.Ok)?.fields
                val cleared = fields?.get("cleared")?.text()?.toIntOrNull()
                val message = when (cleared) {
                    null -> null
                    0 -> "There were no finished jobs to clear."
                    1 -> "Cleared 1 finished job."
                    else -> "Cleared $cleared finished jobs."
                }
                AnswerMessage(it, message)
            }
        }
        if (jobs.isNotEmpty()) item {
            OutlinedTextField(
                value = jobQuery, onValueChange = { jobQuery = it }, singleLine = true,
                label = { Text("Search jobs") }, modifier = Modifier.fillMaxWidth(),
            )
        }
        if (answer is Answer.Ok && visibleJobs.isEmpty()) {
            item { Text(if (jobs.isEmpty()) "No jobs yet." else "No jobs match your search.") }
        }
        itemsIndexed(visibleJobs, key = { index, row ->
            row["id"]?.text()?.takeIf { it.isNotBlank() }?.let { "job:$it" } ?: "unidentified-job:$index"
        }) { _, row ->
            val id = row["id"]?.text().orEmpty()
            val state = row["state"]?.text()
            Column {
                Text(row["title"]?.text() ?: row["label"]?.text() ?: "Job")
                Text(statusLabel(row), color = if (state == "failed") MaterialTheme.colorScheme.error else LocalContentColor.current)
                val pendingReview = row["review_path"]?.text()?.let { decisionsByPath[it] }
                if (state == "running" && intakeError == null && pendingReview != null) {
                    TextButton(onClick = { submittedReview = null; review = pendingReview }) { Text("Review game match") }
                }
                row["detail"]?.text()?.takeIf { it.isNotBlank() }?.let { Text(it) }
                if (state == "running") {
                    ShellProgressBar(row.pythiaJobFraction(), Modifier.fillMaxWidth())
                }
                if (workingJob == id) working?.let { LoadingStatus(it) }
                row["summary"]?.text()?.takeIf { it.isNotBlank() }?.let { Text(it) }
                val copiedFolder = row["copied_folder"]?.text()?.takeIf(String::isNotBlank)
                if (state == "failed" && copiedFolder != null) {
                    Text("Copied to")
                    SelectionContainer { Text(copiedFolder) }
                    TextButton(enabled = !busy, onClick = {
                        runJobAction("Opening copied folder…", jobId = id) {
                            connection.call { openPath(copiedFolder) }
                        }
                    }) { Text("Open copied folder") }
                    if (row["copied_imported"]?.text() == "true") Text("Added to the library later.")
                    else TextButton(onClick = { copiedFolderToImport = copiedFolder }) { Text("Add copied folder…") }
                }
                val hasLog = (row["log"] as? JsonArray)?.isNotEmpty() == true
                if (id.isNotBlank() && (state == "running" || state == "failed" || hasLog)) {
                    TextButton(onClick = { inspectedJob = id }) {
                        Text(if (state == "failed" && !hasLog) "View job details" else "View job log")
                    }
                }
                if (state == "running" && id.isNotBlank() && row["stopping"]?.text() != "true" && row["cancellable"]?.text() == "true") TextButton(enabled = !busy && jobsError == null && !retryingJobs, onClick = {
                    if (jobsError == null && !retryingJobs) {
                        runJobAction("Requesting cancellation…", jobId = id) { connection.call { cancelJob(id).asAnswer() } }
                    }
                }) { Text("Cancel") }
                jobFeedback?.takeIf { it.first == id }?.let { (_, answer) ->
                    val stopping = (answer as? Answer.Ok)?.fields?.get("stopping")?.text() == "true"
                    if (!stopping || state == "running") {
                        AnswerMessage(answer, if (stopping) "Cancellation requested." else null)
                    }
                }
            }
        }
    }
    pendingClearJobs?.let { ids ->
        AlertDialog(
            onDismissRequest = { pendingClearJobs = null },
            title = { Text(if (ids.size == 1) "Clear 1 finished job?" else "Clear ${ids.size} finished jobs?") },
            text = { Text("This removes the Add copied folder shortcuts from Activity. The copied files stay on disk and can still be added from Library.") },
            confirmButton = {
                TextButton(enabled = !busy && !retryingJobs && jobsError == null, onClick = {
                    if (!busy && !retryingJobs && jobsError == null) {
                        pendingClearJobs = null
                        clearJobs(ids)
                    }
                }) { Text("Clear finished jobs") }
            },
            dismissButton = { TextButton(onClick = { pendingClearJobs = null }) { Text("Cancel") } },
        )
    }
    copiedFolderToImport?.let { folder ->
        AddGameDialog(connection, onClose = { copiedFolderToImport = null }, onActivity = { jobsRefresh++ }, detectedPath = folder)
    }
    val inspected = jobs.firstOrNull { inspectedJob != null && it["id"]?.text() == inspectedJob }
    if (inspectedJob != null) {
        val lines = (inspected?.get("log") as? JsonArray).orEmpty()
        val running = inspected?.get("state")?.text() == "running"
        val title = inspected?.get("title")?.text().orEmpty().ifBlank { "Job log" }
        val dismiss = { inspectedJob = null }
        val window = LocalShellWindow.current
        val actions = buildList {
            add(ActionRow("Close", onSelect = dismiss))
            if (running || jobsError != null || retryingJobs) {
                add(ActionRow("Refresh log", onSelect = if (retryingJobs) null else ({
                    retryingJobs = true
                    jobsRefresh++
                })))
            }
        }
        PythiaGamingDialog(onDismissRequest = dismiss) {
            GamingActionSheet(
                title = title,
                actions = actions,
                onDismiss = dismiss,
                panel = { _, onPad, content ->
                    GamingMenuPanel(
                        modifier = Modifier.width(window.panelWidth(560.dp)),
                        focusLabel = "Job log",
                        title = title,
                        onPad = onPad,
                    ) {
                        content()
                        when {
                            retryingJobs -> LoadingStatus("Refreshing job log…")
                            jobsError != null -> AnswerMessage(jobsError)
                            answer == null -> LoadingStatus("Loading job log…")
                            inspected == null -> Text("This job is no longer in Activity.")
                        }
                        if (inspected != null) {
                            Text(statusLabel(inspected), style = MaterialTheme.typography.titleSmall)
                            inspected["summary"]?.text()?.takeIf(String::isNotBlank)?.let { summary ->
                                SelectionContainer { Text(summary) }
                            }
                            if (inspected["log_truncated"]?.text() == "true") {
                                Text("Showing recent log entries. See Diagnostics for the full application log.")
                            }
                            if (lines.isEmpty()) {
                                Text("This job has no log entries yet.")
                            } else {
                                SelectionContainer {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        lines.forEach { line -> Text(line.text()) }
                                    }
                                }
                            }
                        }
                    }
                },
            )
        }
    }
    review?.let { decision ->
        val path = decision["path"]?.text()
        val current = path?.let { decisionsByPath[it] }
        val withdrawn = intake is Answer.Ok && current == null
        IntakeDecisionDialog(
            connection, current ?: decision, withdrawn,
            refreshError = intakeError,
            onRefresh = { intakeRefresh++ },
            onClose = { review = null },
            onUnavailable = { intakeRefresh++ },
            onResolved = {
                submittedReview = (current ?: decision)["name"]?.text().orEmpty().ifBlank { "this game" }
                review = null
                intakeRefresh++
                jobsRefresh++
            },
        )
    }
}

@Composable
private fun IntakeDecisionDialog(
    connection: PythiaConnection,
    decision: JsonObject,
    withdrawn: Boolean,
    refreshError: Answer?,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
    onUnavailable: () -> Unit,
    onResolved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Answer?>(null) }
    val path = decision["path"]?.text().orEmpty()
    val candidates = (decision["candidates"] as? JsonObject)?.get("suggested") as? JsonArray
    fun resolve(gameId: String? = null) {
        if (busy || withdrawn || refreshError != null) return
        busy = true
        result = null
        val choice = buildJsonObject {
            put("action", if (gameId == null) "new" else "link")
            if (gameId != null) put("game_id", gameId)
        }
        scope.launch {
            try {
                val answer = connection.call { resolveDecision(path, choice) }
                if (answer is Answer.Ok) {
                    onResolved()
                } else {
                    result = answer
                    if (answer is Answer.Unavailable) onUnavailable()
                }
            } finally { busy = false }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Review game match") },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    decision["name"]?.text()?.takeIf(String::isNotBlank)?.let {
                        Text(it, style = MaterialTheme.typography.titleMedium)
                    }
                    Text(path)
                    decision["version_label"]?.text()?.takeIf(String::isNotBlank)?.let { Text("Detected version $it") }
                    Text(if (withdrawn) "This game no longer needs review." else "Keep this as a new game or link it as a version of an existing game.")
                    if (!withdrawn) result?.let { AnswerMessage(it) }
                    if (refreshError != null) {
                        Text("Couldn’t refresh this review.")
                        TextButton(enabled = !busy, onClick = onRefresh) { Text("Retry loading review") }
                    }
                }
                if (!withdrawn) {
                    val choices = candidates.orEmpty().mapNotNull { candidate ->
                        val row = candidate as? JsonObject ?: return@mapNotNull null
                        val id = row["game_id"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                        id to row["canonical_name"]?.text().orEmpty().ifBlank { id }
                    }.distinctBy { it.first }
                    items(choices, key = { it.first }) { (id, name) ->
                        TextButton(enabled = !busy && refreshError == null, onClick = { resolve(id) }) { Text("Link to $name") }
                    }
                }
            }
        },
        confirmButton = {
            if (busy) LoadingStatus("Submitting review…")
            else TextButton(enabled = !withdrawn && refreshError == null, onClick = { resolve() }) { Text("Keep as new") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text(if (withdrawn) "Close" else "Decide later") } },
    )
}
