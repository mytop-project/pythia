package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.ActionRow
import dev.droidtop.shell.gamepad.GamingActionSheetItems
import dev.droidtop.shell.gamepad.GamingMenuPanel
import dev.droidtop.shell.gamepad.GamingSheetActionRow
import dev.droidtop.shell.gamepad.CompactValue
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.ui.shared.tabularFigures
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

@Composable
internal fun DownloadsPage(
    connection: PythiaConnection,
    folder: String,
    onFolderChange: (String) -> Unit,
    onActivity: () -> Unit,
) {
    var intake by remember(connection) { mutableStateOf<Answer?>(null) }
    var loadError by remember(connection) { mutableStateOf<Answer?>(null) }
    var result by remember(connection) { mutableStateOf<Answer?>(null) }
    var dismissError by remember(connection) { mutableStateOf<Pair<String, Answer>?>(null) }
    var dismissingPath by remember(connection) { mutableStateOf<String?>(null) }
    var successMessage by remember(connection) { mutableStateOf<String?>(null) }
    var selected by remember(connection) { mutableStateOf<String?>(null) }
    var busy by remember(connection) { mutableStateOf(false) }
    var working by remember(connection) { mutableStateOf("") }
    var retry by remember(connection) { mutableStateOf(0) }
    var loadGeneration by remember(connection) { mutableStateOf(0L) }
    var loadingIntake by remember(connection) { mutableStateOf(true) }
    var downloaders by remember(connection) { mutableStateOf<Answer?>(null) }
    var downloader by remember(connection) { mutableStateOf("") }
    var downloaderMenu by remember(connection) { mutableStateOf(false) }
    var downloaderRetry by remember(connection) { mutableStateOf(0) }
    var loadingDownloaders by remember(connection) { mutableStateOf(true) }
    var program by remember(connection) { mutableStateOf("") }
    val revisions by connection.viewRevisions.collectAsState()
    val scope = key(connection) { rememberCoroutineScope() }
    suspend fun reload() {
        val generation = ++loadGeneration
        loadingIntake = true
        val snapshot = connection.call { getIntake() }
        // Watch events can start a refresh while an action is already refreshing the list.
        if (generation == loadGeneration) {
            if (snapshot is Answer.Ok) intake = snapshot
            loadError = snapshot.takeUnless { it is Answer.Ok }
            loadingIntake = false
        }
    }
    fun runAction(label: String, action: suspend () -> Unit) {
        if (busy) return
        working = label
        busy = true
        result = null
        dismissError = null
        successMessage = null
        scope.launch {
            try { action() } finally { busy = false }
        }
    }
    LaunchedEffect(connection, retry, revisions["intakeChanged"]) { reload() }
    LaunchedEffect(connection, downloaderRetry) {
        loadingDownloaders = true
        downloaders = connection.call { getDownloaderPlugins() }
        loadingDownloaders = false
    }
    val downloaderNames = downloaders.rows("value").filter { it["enabled"]?.text() == "true" }
        .mapNotNull { row ->
            val id = row["id"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            id to (row["display_name"]?.text() ?: id)
        }.toMap()
    val canUseDownloader = downloader.isEmpty() || (!loadingDownloaders && downloader in downloaderNames)
    val watcher = (intake as? Answer.Ok)?.fields?.get("watcher") as? JsonObject
    val detected = intake.rows("detected")
        .mapNotNull { it["path"]?.text()?.takeIf(String::isNotBlank) }
        .distinct()
    fun hasCurrentIntake() = intake is Answer.Ok && loadError == null && !loadingIntake
    val intakeCurrent = hasCurrentIntake()

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Downloads", style = MaterialTheme.typography.titleLarge)
            val snapshot = intake
            if (loadingIntake && !busy) {
                LoadingStatus(if (snapshot == null) "Loading downloads…" else "Refreshing downloads…")
            }
            loadError?.takeUnless { loadingIntake }?.let {
                if (snapshot != null) Text("Refresh failed. Showing the last known download and watch status.")
                AnswerMessage(it)
            }
            if (snapshot != null || loadError != null) {
                TextButton(enabled = !busy && !loadingIntake && !loadingDownloaders, onClick = {
                    loadingIntake = true
                    loadingDownloaders = true
                    retry++
                    downloaderRetry++
                }) { Text(if (loadError == null) "Refresh downloads" else "Retry loading downloads") }
            }
            val stopping = watcher?.get("stopping")?.text() == "true"
            if (snapshot is Answer.Ok) {
                val watchedFolder = watcher?.get("folder")?.text().orEmpty()
                val watchError = snapshot.fields["watch_error"]?.text()?.takeIf(String::isNotBlank)
                val watchStatus = when {
                    watcher == null -> watchError ?: "No folder watch is active."
                    stopping -> "Stopping watch for $watchedFolder"
                    watcher["folder_unavailable"]?.text() == "true" -> "Waiting for $watchedFolder to become available"
                    else -> "Watching $watchedFolder"
                }
                Text(
                    watchStatus,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (watcher == null && watchError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
            }
            if (watcher != null) {
                watcher["plugin"]?.text()?.takeIf(String::isNotBlank)?.let { id ->
                    Text("Downloader: ${downloaderNames[id] ?: id}")
                }
                watcher["program"]?.text()?.takeIf(String::isNotBlank)?.let {
                    Text("Watching while this program runs: $it. Stopping the watch leaves the program running.")
                }
                val watchId = watcher["watch_id"]?.text()?.takeIf(String::isNotBlank)
                Button(enabled = !busy && !stopping && intakeCurrent && watchId != null, onClick = stop@{
                    if (!hasCurrentIntake()) return@stop
                    val expected = watchId ?: return@stop
                    runAction("Stopping the folder watch…") {
                        val stopped = connection.call { stopWatchIfCurrent(expected) }
                        if (stopped is Answer.Ok) {
                            successMessage = if (stopped.fields["already_stopped"]?.text() == "true") {
                                "The folder watch already stopped."
                            } else {
                                "Stop requested for the folder watch."
                            }
                        }
                        result = stopped
                        reload()
                    }
                }) { Text("Stop watching") }
            } else if (intake is Answer.Ok && loadError == null) {
                Text("Watch a folder for new files you may want to add to the library.")
                val inventory = downloaders
                when {
                    loadingDownloaders || inventory == null -> LoadingStatus("Loading downloader plugins…")
                    inventory !is Answer.Ok -> {
                        AnswerMessage(inventory)
                        TextButton(enabled = !busy, onClick = {
                            loadingDownloaders = true
                            downloaderRetry++
                        }) { Text("Retry loading downloaders") }
                    }
                    downloaderNames.isNotEmpty() -> Box {
                        TextButton(enabled = !busy, onClick = { downloaderMenu = true }) {
                            Text("Downloader: ${downloaderNames[downloader] ?: if (downloader.isEmpty()) "None" else "Unavailable"}")
                        }
                        DropdownMenu(expanded = downloaderMenu, onDismissRequest = { downloaderMenu = false }) {
                            (mapOf("" to "None") + downloaderNames).forEach { (id, name) ->
                                DropdownMenuItem(text = { Text(name) }, onClick = {
                                    downloader = id
                                    downloaderMenu = false
                                })
                            }
                        }
                    }
                }
                if (!loadingDownloaders && !canUseDownloader) {
                    Text("The selected downloader is unavailable. Choose another downloader or continue without one.")
                    TextButton(enabled = !busy, onClick = { downloader = "" }) { Text("Continue without a downloader") }
                }
                OutlinedTextField(
                    folder, onFolderChange, enabled = !busy, singleLine = true,
                    label = { Text("Download folder") }, modifier = Modifier.fillMaxWidth(),
                )
                TextButton(enabled = !busy, onClick = {
                    runAction("Choose a folder in the system dialog…") {
                        val picked = connection.call { pickFolder("Choose a download folder", timeoutMs = 120_000) }
                        if (picked is Answer.Ok) {
                            picked.fields["value"]?.text()?.takeIf { it.isNotEmpty() }?.let(onFolderChange)
                        } else result = picked
                    }
                }) { Text("Browse for folder…") }
                OutlinedTextField(
                    program, { program = it }, enabled = !busy, singleLine = true,
                    label = { Text("Program to run (optional)") }, modifier = Modifier.fillMaxWidth(),
                )
                TextButton(enabled = !busy, onClick = {
                    runAction("Choose a program in the system dialog…") {
                        val picked = connection.call { pickFile("Choose a program to run", timeoutMs = 120_000) }
                        if (picked is Answer.Ok) {
                            picked.fields["value"]?.text()?.takeIf(String::isNotBlank)?.let { program = it }
                        } else result = picked
                    }
                }) { Text("Browse for program…") }
                Button(enabled = !busy && intakeCurrent && folder.isNotBlank() && canUseDownloader, onClick = start@{
                    if (!hasCurrentIntake() || !canUseDownloader || (downloader.isNotEmpty() && loadingDownloaders)) return@start
                    val selectedDownloader = downloader
                    val selectedProgram = program.trim()
                    val selectedFolder = folder.trim()
                    runAction("Starting the folder watch…") {
                        val started = connection.call {
                            if (selectedDownloader.isNotEmpty()) startWatchFor(selectedDownloader, selectedProgram, selectedFolder)
                            else startWatch(selectedProgram, selectedFolder)
                        }
                        if (started is Answer.Ok) {
                            successMessage = if (started.fields["already_watching"]?.text() == "true") {
                                "This folder watch is already running."
                            } else {
                                "Folder watch requested."
                            }
                        }
                        result = started
                        if (started !is Answer.Ok && selectedDownloader.isNotEmpty()) {
                            loadingDownloaders = true
                            downloaderRetry++
                        }
                        reload()
                    }
                }) { Text(if (program.isBlank()) "Watch folder" else "Run program and watch folder") }
            }
            if (busy && dismissingPath == null) LoadingStatus(working)
            result?.let { AnswerMessage(it, successMessage) }
            dismissError?.takeIf { it.first !in detected }?.let { AnswerMessage(it.second) }
        }
        if (intakeCurrent && detected.isEmpty()) {
            item { Text("No new downloads detected.") }
        }
        items(detected, key = { it }) { path ->
            Column {
                val filename = path.substringAfterLast('/').substringAfterLast('\\').ifBlank { path }
                Text(filename, style = MaterialTheme.typography.titleMedium)
                if (filename != path) Text(path, style = MaterialTheme.typography.bodySmall)
                TextButton(enabled = !busy && intakeCurrent, onClick = {
                    if (!busy && hasCurrentIntake()) selected = path
                }) {
                    Text("Add to library…")
                }
                TextButton(enabled = !busy && intakeCurrent, onClick = {
                    if (busy || !hasCurrentIntake()) return@TextButton
                    runAction("Dismissing download…") {
                        dismissingPath = path
                        try {
                            val answer = connection.call { forgetDetected(path) }
                            if (answer is Answer.Ok) {
                                successMessage = "Download dismissed from this list. The file is still on disk."
                                result = answer
                                reload()
                            } else {
                                dismissError = path to answer
                            }
                        } finally {
                            dismissingPath = null
                        }
                    }
                }) { Text("Dismiss") }
                if (dismissingPath == path) LoadingStatus("Dismissing download…")
                dismissError?.takeIf { it.first == path }?.let { AnswerMessage(it.second) }
            }
        }
    }
    selected?.let { path ->
        AddGameDialog(connection, onClose = { selected = null }, onActivity = onActivity, detectedPath = path)
    }
}

/** Quick access to job status and download destinations; setup stays on the Downloads page. */
@Composable
internal fun PythiaQuickDownloadsPane(
    jobs: Answer?,
    onRetry: () -> Unit,
    onViewUpdates: () -> Unit,
    onActivity: () -> Unit,
    onOpenJob: (String) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
    keyboardSmoke: GamingSmoke? = null,
) {
    val running = jobs.pythiaActiveJobs()
    val actions = buildList {
        add(ActionRow("View games with updates", onSelect = onViewUpdates))
        for (job in running) {
            val id = job["id"]?.text()?.takeIf(String::isNotBlank)
            add(ActionRow(
                title = job.pythiaJobTitle(),
                detail = if (id != null) "Open job log" else "Running",
                progress = job.pythiaJobFraction(),
                onSelect = id?.let { { onOpenJob(it) } },
            ))
        }
        add(ActionRow("View activity", onSelect = onActivity))
        add(ActionRow("Manage downloads", onSelect = onManage))
        if (jobs != null && jobs !is Answer.Ok) {
            add(ActionRow("Retry loading jobs", onSelect = onRetry))
        }
    }
    val focus = remember { mutableIntStateOf(0) }
    GamingActionSheetItems(
        items = actions,
        focus = focus,
        onBack = onDismiss,
        onDismiss = onDismiss,
        panel = { _, onPad, content ->
            GamingMenuPanel(focusLabel = "Quick Downloads", onPad = onPad) {
                when {
                    jobs == null -> LoadingStatus("Loading running jobs…")
                    jobs !is Answer.Ok -> AnswerMessage(jobs)
                    running.isEmpty() -> Text("No jobs running.")
                }
                content()
            }
        },
        action = { row, selected, activate, select ->
            if (keyboardSmoke != null && selected && (row.title == "View activity" || row.title == "Manage downloads")) {
                LaunchedEffect(row.title) {
                    uiLog("ui: Quick Downloads focused ${row.title}")
                    keyboardSmoke.report(GamingSmokeStep.QUICK_DOWNLOADS_FOCUS)
                }
            }
            val progress = row.progress?.takeIf { it >= 0f }
            GamingSheetActionRow(
                row, selected, activate, select,
                titleAdornment = if (progress == null) null else ({
                    CompactValue(
                        value = "${(progress * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall.tabularFigures(),
                        color = MenuTokens.OnSurfaceMuted,
                    )
                }),
            )
        },
        textRow = { _, _, _ -> },
        editor = { _, _ -> },
        heading = {},
        note = {},
    )
}
