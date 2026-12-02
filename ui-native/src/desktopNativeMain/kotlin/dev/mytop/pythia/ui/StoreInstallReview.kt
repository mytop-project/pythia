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

@Composable
internal fun StoreInstallReviewDialog(connection: PythiaConnection, backendGeneration: Long?, onClose: () -> Unit) {
    var snapshot by remember(connection) { mutableStateOf<Answer?>(null) }
    var refresh by remember(connection) { mutableIntStateOf(0) }
    var search by remember(connection) { mutableStateOf("") }
    var onlyUntracked by remember(connection) { mutableStateOf(false) }
    var recording by remember(connection) { mutableStateOf(false) }
    var result by remember(connection) { mutableStateOf<Answer?>(null) }
    var addedName by remember(connection) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, refresh) {
        snapshot = connection.callForGeneration(backendGeneration) { getLauncherEntries(timeoutMs = 120_000) }
    }
    val entries = snapshot.rows("entries").distinctBy { it["key"]?.text() to it["folder"]?.text() }
    val query = search.trim()
    val shown = remember(entries, query, onlyUntracked) {
        entries.filter { row ->
            (!onlyUntracked || row["state"]?.text() == "untracked") &&
                (query.isEmpty() || listOf("game", "manager", "folder").any {
                    row[it]?.text()?.contains(query, ignoreCase = true) == true
                })
        }
    }
    AlertDialog(
        onDismissRequest = { if (!recording) onClose() },
        title = { Text("Store installations") },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    when {
                        snapshot == null -> LoadingStatus("Reading this computer’s store installations…")
                        snapshot !is Answer.Ok -> AnswerMessage(snapshot)
                        entries.isEmpty() -> Text("No store installations found on this computer.")
                        else -> OutlinedTextField(
                            search, { search = it }, singleLine = true, label = { Text("Search installations") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (entries.isNotEmpty()) {
                        FilterChip(
                            selected = onlyUntracked,
                            onClick = { onlyUntracked = !onlyUntracked },
                            label = { Text("Only games to add") },
                        )
                        if (shown.isEmpty()) Text(
                            if (query.isEmpty()) "No store installations to add."
                            else "No installations match your search and filters.",
                        )
                    }
                    if (recording) LoadingStatus("Adding the installation…")
                    result?.let {
                        val alreadyRecorded = (it as? Answer.Ok)?.fields?.get("already_recorded")?.text() == "true"
                        AnswerMessage(it, if (alreadyRecorded) "$addedName is already in the library." else "Added $addedName to the library.")
                    }
                    (result as? Answer.Ok)?.fields?.get("warning")?.text()?.takeIf(String::isNotBlank)?.let { Text(it) }
                }
                items(shown, key = { (it["key"]?.text() to it["folder"]?.text()) }) { row ->
                    val name = row["game"]?.text().orEmpty().ifBlank { "Unnamed game" }
                    val folder = row["folder"]?.text().orEmpty()
                    val key = row["key"]?.text().orEmpty()
                    val state = row["state"]?.text()
                    Column {
                        Text(name, style = MaterialTheme.typography.titleMedium)
                        Text(row["manager"]?.text().orEmpty())
                        Text(folder, style = MaterialTheme.typography.bodySmall)
                        when (state) {
                            "tracked" -> Text("In library")
                            "drifted" -> Text("Library folder: ${row["library_folder"]?.text().orEmpty()}")
                            "untracked" -> TextButton(
                                enabled = !recording && folder.isNotBlank() && key.isNotBlank(),
                                onClick = add@{
                                    if (recording) return@add
                                    recording = true
                                    result = null
                                    scope.launch {
                                        try {
                                            val outcome = connection.callForGeneration(backendGeneration) { recordLauncherEntry(folder, key, timeoutMs = 120_000) }
                                            result = outcome
                                            if (outcome is Answer.Ok) {
                                                addedName = name
                                                snapshot = null
                                                refresh++
                                                connection.refreshGames(backendGeneration)
                                            }
                                        } finally { recording = false }
                                    }
                                },
                            ) { Text("Add to library") }
                            else -> Unit
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !recording, onClick = onClose) { Text("Close") } },
        dismissButton = {
            TextButton(enabled = !recording && snapshot != null, onClick = { snapshot = null; refresh++ }) {
                Text("Refresh")
            }
        },
    )
}
