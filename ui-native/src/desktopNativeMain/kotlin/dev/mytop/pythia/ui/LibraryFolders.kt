package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.ShellChip
import dev.droidtop.shell.gamepad.requestFocusWhenAttached
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
internal fun FoldersPage(connection: PythiaConnection, focusImportOnEntry: Boolean, onActivity: () -> Unit) {
    var answer by remember(connection) { mutableStateOf<Answer?>(null) }
    var lastFolders by remember(connection) { mutableStateOf<Answer.Ok?>(null) }
    var result by remember { mutableStateOf<Answer?>(null) }
    var path by remember { mutableStateOf("") }
    var roms by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var success by remember { mutableStateOf("") }
    var working by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    var reviewingDuplicates by remember { mutableStateOf(false) }
    var exportingLibrary by remember { mutableStateOf(false) }
    var reviewingStoreInstalls by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var retry by remember(connection) { mutableStateOf(0) }
    val viewRevisions by connection.viewRevisions.collectAsState()
    val foldersChanged = viewRevisions["libraryFoldersChanged"]
    val folderList = rememberLazyListState()
    fun refreshFolders() {
        answer = null
        retry++
    }
    LaunchedEffect(connection, retry, foldersChanged) {
        answer = null
        val loaded = connection.call { getLibraryFolders() }
        if (loaded is Answer.Ok) lastFolders = loaded
        answer = loaded
    }
    LazyColumn(state = folderList, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Library folders", style = MaterialTheme.typography.titleLarge)
            if (focusImportOnEntry) {
                val importFocus = remember { FocusRequester() }
                val focusedWindow = LocalWindowInfo.current.isWindowFocused
                var initialFocusPlaced by remember { mutableStateOf(false) }
                LaunchedEffect(importFocus, focusedWindow) {
                    if (focusedWindow && !initialFocusPlaced) {
                        initialFocusPlaced = requestFocusWhenAttached(importFocus, "Add a single game")
                    }
                }
                ShellChip("Add a single game…", modifier = Modifier.focusRequester(importFocus), onClick = { importing = true })
            } else {
                TextButton(onClick = { importing = true }) { Text("Add a single game…") }
            }
            TextButton(onClick = onActivity) { Text("Review game matches in Activity") }
            TextButton(onClick = { reviewingDuplicates = true }) { Text("Find possible duplicates…") }
            TextButton(onClick = { exportingLibrary = true }) { Text("Export library report…") }
            TextButton(onClick = { reviewingStoreInstalls = true }) { Text("Review store installations…") }
            TextButton(enabled = !busy, onClick = scanStores@{
                if (busy) return@scanStores
                busy = true
                working = "Starting store scan…"
                result = null
                scope.launch {
                    try {
                        val started = connection.call { startStoreScan() }
                        if (started is Answer.Ok) onActivity() else result = started
                    } finally { busy = false }
                }
            }) { Text("Find installed store games") }
        }
        item {
            OutlinedTextField(
                path, { path = it }, enabled = !busy, singleLine = true,
                label = { Text("Folder path on this computer") }, modifier = Modifier.fillMaxWidth(),
            )
            TextButton(enabled = !busy, onClick = {
                busy = true
                result = null
                working = "Choose a folder in the system dialog…"
                scope.launch {
                    try {
                        when (val picked = connection.call { pickFolder("Choose a library folder", timeoutMs = 120_000) }) {
                            is Answer.Ok -> picked.fields["value"]?.text()?.takeIf { it.isNotEmpty() }?.let { path = it }
                            else -> result = picked
                        }
                    } finally { busy = false }
                }
            }) { Text("Browse…") }
        }
        item { ToggleRow("Console ROM folder", roms, enabled = !busy, change = { roms = !roms }) }
        item {
            Button(enabled = path.isNotBlank() && !busy, onClick = add@{
                if (busy || path.isBlank()) return@add
                val folderPath = path
                val folderKind = if (roms) "roms" else "games"
                busy = true
                result = null
                working = "Adding folder…"
                success = if (roms) "Console ROM folder added." else "Folder added. Games are being scanned."
                scope.launch {
                    try {
                        val added = connection.call { addLibraryFolder(folderPath, folderKind) }
                        result = added
                        if (added is Answer.Ok) {
                            if (added.fields["already_tracked"]?.text() == "true") {
                                success = "This folder is already tracked under that type."
                            }
                            path = ""
                            refreshFolders()
                            connection.refreshGames()
                        }
                    } finally { busy = false }
                }
            }) { Text("Add folder") }
        }
        if (busy && working.isNotBlank()) item { LoadingStatus(working) }
        item {
            result?.let { AnswerMessage(it, success) }
            val foldersStatus = answer
            if (foldersStatus == null) {
                LoadingStatus(if (lastFolders == null) "Loading library folders…" else "Refreshing library folders…")
            } else if (foldersStatus !is Answer.Ok) {
                AnswerMessage(foldersStatus)
                if (lastFolders.rows("folders").isNotEmpty()) Text("Showing the last loaded folders.")
            }
            if (foldersStatus != null) {
                TextButton(enabled = !busy, onClick = ::refreshFolders) {
                    Text(if (foldersStatus is Answer.Ok) "Refresh library folders" else "Retry loading folders")
                }
            }
        }
        val folders = lastFolders.rows("folders").distinctBy { row ->
            row["kind"]?.text().orEmpty() to row["path"]?.text().orEmpty()
        }
        if (answer is Answer.Ok && folders.isEmpty()) item { Text("No folders added yet.") }
        itemsIndexed(folders, key = { index, row ->
            val path = row["path"]?.text().orEmpty()
            if (path.isBlank()) "unidentified-folder:$index" else "folder:${row["kind"]?.text().orEmpty()}:$path"
        }) { _, row ->
            val folderPath = row["path"]?.text().orEmpty()
            val folderKind = row["kind"]?.text().orEmpty()
            val present = row["present"]?.text() == "true"
            var folderResult by remember(folderPath) { mutableStateOf<Answer?>(null) }
            var opening by remember(folderPath) { mutableStateOf(false) }
            var stopError by remember(folderPath, folderKind) { mutableStateOf<Answer?>(null) }
            var stopping by remember(folderPath, folderKind) { mutableStateOf(false) }
            Column {
                Text(folderPath.ifBlank { "Folder path unavailable" })
                Text(when {
                    !present -> "Folder is not available on this computer"
                    row["kind"]?.text() == "roms" -> "Console ROMs"
                    else -> "Games"
                })
                TextButton(enabled = present && folderPath.isNotBlank() && !busy && !opening, onClick = {
                    opening = true
                    folderResult = null
                    scope.launch {
                        try { folderResult = connection.call { openPath(folderPath) } }
                        finally { opening = false }
                    }
                }) { Text("Open folder") }
                if (folderKind == "games") {
                    TextButton(enabled = present && folderPath.isNotBlank() && !busy && !opening && answer is Answer.Ok, onClick = scan@{
                        if (busy || opening || answer !is Answer.Ok) return@scan
                        busy = true
                        folderResult = null
                        working = "Checking the library folder…"
                        scope.launch {
                            try {
                                val checked = connection.call { checkPath(folderPath, "folder") }
                                if (checked !is Answer.Ok) {
                                    folderResult = checked
                                    return@launch
                                }
                                val reason = checked.fields["reason"]?.text().orEmpty()
                                if (reason.isNotBlank()) {
                                    folderResult = Answer.Error(reason)
                                    return@launch
                                }
                                working = "Starting the library scan…"
                                val started = connection.call { startLook(folderPath) }
                                if (started is Answer.Ok) folderList.scrollToItem(0) else folderResult = started
                            } finally { busy = false }
                        }
                    }) { Text("Scan to review games") }
                }
                folderResult?.let { AnswerMessage(it) }
                TextButton(enabled = !busy && answer is Answer.Ok && folderPath.isNotBlank() && folderKind in setOf("games", "roms"), onClick = stop@{
                    if (busy || answer !is Answer.Ok) return@stop
                    busy = true
                    stopping = true
                    working = ""
                    stopError = null
                    result = null
                    scope.launch {
                        try {
                            val removed = connection.call { removeLibraryFolder(folderPath, folderKind) }
                            if (removed is Answer.Ok) {
                                success = "Folder is no longer tracked. Its files remain in place."
                                result = removed
                                refreshFolders()
                            } else stopError = removed
                        } finally {
                            stopping = false
                            busy = false
                        }
                    }
                }) { Text("Stop tracking folder") }
                if (stopping) LoadingStatus("Stopping tracking…")
                stopError?.let { AnswerMessage(it) }
            }
        }
        item { Text("Stopping tracking leaves the folder, its files and games already added untouched.") }
    }
    if (importing) AddGameDialog(connection, onClose = { importing = false }, onActivity = onActivity)
}

@Composable
internal fun AddGameDialog(
    connection: PythiaConnection,
    onClose: () -> Unit,
    onActivity: () -> Unit,
    detectedPath: String? = null,
) {
    var path by remember(detectedPath) { mutableStateOf(detectedPath.orEmpty()) }
    var result by remember { mutableStateOf<Answer?>(null) }
    var busy by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun browse(folder: Boolean) {
        if (busy) return
        working = if (folder) "Choose a folder in the system dialog…" else "Choose an archive in the system dialog…"
        busy = true
        result = null
        scope.launch {
            try {
                val picked = connection.call {
                    if (folder) pickFolder("Choose a game folder", timeoutMs = 120_000)
                    else pickFile("Choose a game archive", timeoutMs = 120_000)
                }
                if (picked is Answer.Ok) {
                    picked.fields["value"]?.text()?.takeIf { it.isNotEmpty() }?.let { path = it }
                } else result = picked
            } finally { busy = false }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Add a single game") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (detectedPath == null) "Choose an installed game folder or a downloaded archive. Pythia unpacks archives beside the original file."
                    else "Review the folder or archive before adding it to your library. Pythia unpacks archives beside the original file.",
                )
                OutlinedTextField(
                    value = path, onValueChange = { path = it; result = null },
                    singleLine = detectedPath == null,
                    maxLines = if (detectedPath == null) 1 else 3,
                    enabled = !busy,
                    readOnly = detectedPath != null,
                    label = { Text("Folder or archive path") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (detectedPath == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !busy, onClick = { browse(true) }) { Text("Choose folder") }
                    TextButton(enabled = !busy, onClick = { browse(false) }) { Text("Choose archive") }
                }
                if (busy) LoadingStatus(working)
                result?.let { AnswerMessage(it) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && path.isNotBlank(), onClick = add@{
                if (busy || path.isBlank()) return@add
                val requestedPath = detectedPath ?: path.trim()
                working = "Checking the game path…"
                busy = true
                result = null
                scope.launch {
                    try {
                        val checked = connection.call { checkPath(requestedPath, "game") }
                        if (checked !is Answer.Ok) {
                            result = checked
                            return@launch
                        }
                        val reason = checked.fields["reason"]?.text().orEmpty()
                        if (reason.isNotBlank()) {
                            result = Answer.Error(reason)
                            return@launch
                        }
                        working = "Adding game…"
                        val started = connection.call { startOnboard(requestedPath) }
                        if (started is Answer.Ok) {
                            onClose()
                            onActivity()
                        } else result = started
                    } finally { busy = false }
                }
            }) { Text("Add game") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Cancel") } },
    )
}
