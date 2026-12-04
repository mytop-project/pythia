package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import kotlinx.serialization.json.JsonArray

@Composable
internal fun SaveLocationsDialog(connection: PythiaConnection, gameId: String, onClose: () -> Unit) {
    var answer by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    var search by remember(connection, gameId) { mutableStateOf(false) }
    var retry by remember(connection, gameId) { mutableIntStateOf(0) }
    LaunchedEffect(connection, gameId, retry) {
        answer = null
        answer = connection.call { getGameSaves(gameId, search, timeoutMs = 120_000) }
    }
    val patterns = ((answer as? Answer.Ok)?.fields?.get("patterns") as? JsonArray)
        .orEmpty().map { it.text() }.filter(String::isNotBlank).distinct()
    val files = answer.rows("files")
    val synced = answer.rows("syncthing")
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Local save locations") },
        text = {
            SelectionContainer {
                LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        val loaded = answer
                        when {
                            loaded == null -> LoadingStatus("Looking for save files…")
                            loaded !is Answer.Ok -> AnswerMessage(loaded)
                            files.isEmpty() && patterns.isEmpty() -> Text("No save locations are known for this game.")
                            files.isEmpty() -> Text("No save files were found in the known locations.")
                            else -> Text("Save files found on this computer")
                        }
                    }
                    items(files) { file ->
                        Column {
                            file["name"]?.text()?.takeIf(String::isNotBlank)?.let { Text(it) }
                            file["path"]?.text()?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                    if (patterns.isNotEmpty()) item { Text("Locations searched", style = MaterialTheme.typography.titleSmall) }
                    items(patterns) { pattern -> Text(pattern) }
                    if (synced.isNotEmpty()) item { Text("Syncthing already manages some of these locations.") }
                    items(synced) { row ->
                        listOfNotNull(row["label"]?.text(), row["path"]?.text()).filter(String::isNotBlank)
                            .joinToString(" · ").takeIf(String::isNotBlank)?.let { Text(it) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = {
            if (answer != null) TextButton(onClick = {
                search = answer is Answer.Ok && patterns.isEmpty() && files.isEmpty()
                retry++
            }) { Text(if (answer is Answer.Ok && patterns.isEmpty() && files.isEmpty()) "Use Ludusavi manifest" else "Search again") }
        },
    )
}
