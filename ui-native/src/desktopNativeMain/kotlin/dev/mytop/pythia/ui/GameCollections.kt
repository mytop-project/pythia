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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Composable
internal fun ManageCollectionsDialog(
    connection: PythiaConnection,
    backendGeneration: Long?,
    collections: List<JsonObject>,
    loadError: Answer?,
    loading: Boolean,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    var selected by remember { mutableStateOf<Pair<String, String>?>(null) }
    var draft by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Answer?>(null) }
    val scope = rememberCoroutineScope()
    fun returnToList() {
        selected = null
        draft = null
        deleting = false
        result = null
    }
    fun save(action: suspend () -> Answer) {
        if (saving) return
        saving = true
        result = null
        scope.launch {
            try {
                val outcome = action()
                if (outcome is Answer.Ok) {
                    returnToList()
                    onRefresh()
                }
                result = outcome
            } finally {
                saving = false
            }
        }
    }
    val target = selected
    val name = draft
    AlertDialog(
        onDismissRequest = { if (!saving) onClose() },
        title = {
            Text(when {
                deleting -> "Delete collection?"
                name == null -> "Manage collections"
                target == null -> "New collection"
                else -> "Rename collection"
            })
        },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    deleting -> item { Text("Delete “${target?.second}”? Its games stay in your library.") }
                    name != null -> item {
                        OutlinedTextField(
                            name, { draft = it; result = null }, enabled = !saving,
                            label = { Text("Collection name") }, singleLine = true,
                        )
                    }
                    else -> {
                        item {
                            if (loading) LoadingStatus("Loading collections…")
                            else if (loadError != null) AnswerMessage(loadError)
                            else if (collections.isEmpty()) Text("No collections yet.")
                        }
                        items(collections) { row ->
                            val id = row["id"]?.text()?.takeIf(String::isNotBlank) ?: return@items
                            val label = row["name"]?.text().orEmpty().ifBlank { id }
                            Column {
                                Text(label, style = MaterialTheme.typography.titleSmall)
                                Row {
                                    TextButton(enabled = !loading && loadError == null, onClick = {
                                        selected = id to label
                                        draft = label
                                        result = null
                                    }) { Text("Rename") }
                                    TextButton(enabled = !loading && loadError == null, onClick = {
                                        selected = id to label
                                        deleting = true
                                        result = null
                                    }) { Text("Delete") }
                                }
                            }
                        }
                    }
                }
                item {
                    if (saving) LoadingStatus("Updating collection…")
                    result?.let { AnswerMessage(it, "Collection updated.") }
                }
            }
        },
        confirmButton = {
            when {
                deleting && target != null -> TextButton(enabled = !saving, onClick = {
                    save { connection.callForGeneration(backendGeneration) { deleteCollection(target.first).asAnswer() } }
                }) { Text("Delete collection") }
                name != null -> TextButton(enabled = !saving && name.isNotBlank(), onClick = {
                    save {
                        connection.callForGeneration(backendGeneration) {
                            if (target == null) createCollection(name.trim()).asAnswer()
                            else renameCollection(target.first, name.trim()).asAnswer()
                        }
                    }
                }) { Text("Save") }
                loadError != null -> TextButton(enabled = !loading, onClick = onRefresh) { Text("Retry") }
                else -> TextButton(enabled = !loading, onClick = { draft = ""; result = null }) { Text("New collection") }
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = {
                if (name != null || deleting) returnToList() else onClose()
            }) { Text(if (name != null || deleting) "Cancel" else "Close") }
        },
    )
}

@Composable
internal fun GameCollectionsDialog(connection: PythiaConnection, gameId: String, backendGeneration: Long?, onClose: () -> Unit) {
    var snapshot by remember(connection) { mutableStateOf<Answer?>(null) }
    var loadError by remember(connection) { mutableStateOf<Answer?>(null) }
    var result by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    var saving by remember(connection, gameId) { mutableStateOf(false) }
    var loading by remember(connection) { mutableStateOf(true) }
    var refresh by remember(connection) { mutableIntStateOf(0) }
    val revisions by connection.viewRevisions.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, backendGeneration, refresh, revisions["collectionsChanged"]) {
        loading = true
        val loaded = connection.callForGeneration(backendGeneration) { getCollections().asAnswer() }
        if (loaded is Answer.Ok) {
            snapshot = loaded
            loadError = null
        } else loadError = loaded
        loading = false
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
                        loading -> LoadingStatus("Loading collections…")
                        loadError != null -> AnswerMessage(loadError)
                        rows.isEmpty() -> Text("No collections yet.")
                    }
                    result?.let { AnswerMessage(it, "Collection membership saved.") }
                    if (saving) LoadingStatus("Saving collection membership…")
                }
                items(rows, key = { it.first }) { (id, row) ->
                    val containsGame = (row["game_ids"] as? JsonArray).orEmpty().any { it.text() == gameId }
                    ToggleRow(row["name"]?.text().orEmpty().ifBlank { id }, containsGame, enabled = !saving && !loading && loadError == null) {
                        if (!saving && !loading && loadError == null) {
                            saving = true
                            result = null
                            scope.launch {
                                try {
                                    val ids = JsonArray(listOf(JsonPrimitive(gameId)))
                                    result = connection.callForGeneration(backendGeneration) {
                                        if (containsGame) removeFromCollection(id, ids).asAnswer()
                                        else addToCollection(id, ids).asAnswer()
                                    }
                                    if (result is Answer.Ok) {
                                        loading = true
                                        refresh++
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
            if (loadError != null) TextButton(enabled = !saving && !loading, onClick = {
                loading = true
                refresh++
            }) { Text("Retry") }
        },
    )
}
