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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

@Composable
internal fun GameCollectionsDialog(connection: PythiaConnection, gameId: String, onClose: () -> Unit) {
    var snapshot by remember(connection) { mutableStateOf<Answer?>(null) }
    var loadError by remember(connection) { mutableStateOf<Answer?>(null) }
    var result by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    var saving by remember(connection, gameId) { mutableStateOf(false) }
    var refresh by remember(connection) { mutableIntStateOf(0) }
    val events by connection.events.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, refresh, events.firstOrNull { it.name == "collectionsChanged" }?.number) {
        val loaded = connection.call { getCollections().asAnswer() }
        if (loaded is Answer.Ok) {
            snapshot = loaded
            loadError = null
        } else loadError = loaded
    }
    val rows = snapshot.rows("collections").mapNotNull { row ->
        val id = row["id"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        id to row
    }.distinctBy { it.first }
    AlertDialog(
        onDismissRequest = { if (!saving) onClose() },
        title = { Text("Collections for this game") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    when {
                        loadError != null -> AnswerMessage(loadError)
                        snapshot == null -> LoadingStatus("Loading collections…")
                        rows.isEmpty() -> Text("No collections yet.")
                    }
                    result?.let { AnswerMessage(it, "Collection membership saved.") }
                    if (saving) LoadingStatus("Saving collection membership…")
                }
                items(rows, key = { it.first }) { (id, row) ->
                    val containsGame = (row["game_ids"] as? JsonArray).orEmpty().any { it.text() == gameId }
                    ToggleRow(row["name"]?.text().orEmpty().ifBlank { id }, containsGame, enabled = !saving && loadError == null) {
                        if (!saving) {
                            saving = true
                            result = null
                            scope.launch {
                                try {
                                    val ids = JsonArray(listOf(JsonPrimitive(gameId)))
                                    result = connection.call {
                                        if (containsGame) removeFromCollection(id, ids).asAnswer()
                                        else addToCollection(id, ids).asAnswer()
                                    }
                                    if (result is Answer.Ok) {
                                        val loaded = connection.call { getCollections().asAnswer() }
                                        if (loaded is Answer.Ok) {
                                            snapshot = loaded
                                            loadError = null
                                        } else loadError = loaded
                                    }
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !saving, onClick = onClose) { Text("Close") } },
        dismissButton = {
            if (loadError != null) TextButton(enabled = !saving, onClick = { refresh++ }) { Text("Retry") }
        },
    )
}
