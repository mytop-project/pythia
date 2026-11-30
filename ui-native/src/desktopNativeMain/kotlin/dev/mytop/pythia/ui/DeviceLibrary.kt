package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.ValueFormat
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

@Composable
internal fun DeviceLibraryDialog(
    connection: PythiaConnection,
    deviceId: String,
    deviceName: String,
    onClose: () -> Unit,
    onActivity: () -> Unit,
) {
    var answer by remember(deviceId) { mutableStateOf<Answer?>(null) }
    var retry by remember(deviceId) { mutableIntStateOf(0) }
    var copying by remember(deviceId) { mutableStateOf<String?>(null) }
    var copyError by remember(deviceId) { mutableStateOf<Pair<String, Answer>?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, deviceId, retry) {
        answer = null
        answer = connection.call { deviceOffered(deviceId) }
    }
    val permissions = (answer as? Answer.Ok)?.fields?.get("offered") as? JsonObject
    val games = answer.rows("games").mapNotNull { row ->
        row["key"]?.text()?.takeIf(String::isNotBlank)?.let { it to row }
    }.distinctBy { it.first }
    AlertDialog(
        onDismissRequest = { if (copying == null) onClose() },
        title = { Text("Shared by $deviceName") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    when (val loaded = answer) {
                        null -> LoadingStatus("Checking what the device shares…")
                        is Answer.Ok -> {
                            if (permissions?.get("saves")?.text() == "true") Text("This device shares saves.")
                            if (games.isEmpty()) Text(
                                if (permissions?.get("library")?.text() == "true") "No games are available to copy."
                                else "This device has not shared its library with this computer."
                            )
                            else Text("Copying adds the game to this computer’s first game folder.")
                        }
                        else -> AnswerMessage(loaded)
                    }
                }
                items(games, key = { it.first }) { (key, row) ->
                    val title = row["title"]?.text().orEmpty().ifBlank { "Untitled game" }
                    val version = row["version"]?.text()?.takeIf(String::isNotBlank)
                    val size = row["size"]?.text()?.toLongOrNull()?.takeIf { it > 0 }?.let { ValueFormat.size(it) }
                    Column {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        listOfNotNull(version, size).joinToString(" · ").takeIf(String::isNotBlank)?.let { Text(it) }
                        if (row["accepted"]?.text() == "true") Text("Copied here before")
                        TextButton(enabled = copying == null, onClick = copy@{
                            if (copying != null) return@copy
                            copying = key
                            copyError = null
                            scope.launch {
                                try {
                                    val result = connection.call { acceptOfferedGame(deviceId, key, title) }
                                    if (result is Answer.Ok) {
                                        onClose()
                                        onActivity()
                                    } else copyError = key to result
                                } finally {
                                    copying = null
                                }
                            }
                        }) { Text("Copy here") }
                        if (copying == key) LoadingStatus("Starting copy…")
                        copyError?.takeIf { it.first == key }?.let { AnswerMessage(it.second) }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = answer != null && copying == null, onClick = { retry++ }) { Text("Refresh") } },
        dismissButton = { TextButton(enabled = copying == null, onClick = onClose) { Text("Close") } },
    )
}
