package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.GamingCollectionMembership
import dev.droidtop.shell.gamepad.GamingCollectionMembershipEditor
import dev.droidtop.shell.gamepad.ShellChip
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Composable
internal fun ManageCollectionsDialog(
    connection: PythiaConnection,
    collections: List<JsonObject>,
    loadError: Answer?,
    loading: Boolean,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    var selected by remember { mutableStateOf<Pair<String, String>?>(null) }
    var draft by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Answer?>(null) }
    val scope = rememberCoroutineScope()
    fun returnToList() {
        selected = null
        draft = null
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
    if (target != null && name == null) {
        PythiaConfirmationDialog(
            question = "Delete “${target.second}”?",
            action = "Delete collection",
            detail = "Its games stay in your library.",
            busy = saving,
            onCancel = ::returnToList,
            feedback = {
                if (saving) LoadingStatus("Deleting collection…")
                result?.let { AnswerMessage(it) }
            },
            onConfirm = { save { connection.call { deleteCollection(target.first).asAnswer() } } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onClose() },
        title = {
            Text(when {
                name == null -> "Manage collections"
                target == null -> "New collection"
                else -> "Rename collection"
            })
        },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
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
                name != null -> TextButton(enabled = !saving && name.isNotBlank(), onClick = {
                    save {
                        connection.call {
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
                if (name != null) returnToList() else onClose()
            }) { Text(if (name != null) "Cancel" else "Close") }
        },
    )
}

@Composable
internal fun GameCollectionsDialog(connection: PythiaConnection, gameId: String, title: String, onClose: () -> Unit) {
    var snapshot by remember(connection) { mutableStateOf<Answer?>(null) }
    var loadError by remember(connection) { mutableStateOf<Answer?>(null) }
    var result by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    var pendingCollection by remember(connection, gameId) { mutableStateOf<Pair<String, String>?>(null) }
    var saving by remember(connection, gameId) { mutableStateOf(false) }
    var loading by remember(connection) { mutableStateOf(true) }
    var refresh by remember(connection) { mutableIntStateOf(0) }
    val revisions by connection.viewRevisions.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, refresh, revisions["collectionsChanged"]) {
        loading = true
        val loaded = connection.call { getCollections().asAnswer() }
        if (loaded is Answer.Ok) {
            snapshot = loaded
            loadError = null
        } else loadError = loaded
        loading = false
    }
    val rows = snapshot.rows("collections").mapNotNull { row ->
        val id = row["id"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        GamingCollectionMembership(
            id = id,
            name = row["name"]?.text().orEmpty().ifBlank { id },
            containsGame = (row["game_ids"] as? JsonArray).orEmpty().any { it.text() == gameId },
        )
    }.distinctBy { it.id }
    Dialog(onDismissRequest = { if (!saving) onClose() }) {
        GamingCollectionMembershipEditor(
            title = "Collections",
            gameTitle = title,
            rows = rows,
            enabled = !saving && !loading && loadError == null,
            canClose = !saving,
            onClose = onClose,
            status = {
                when {
                    loading -> LoadingStatus("Loading collections…")
                    loadError != null -> {
                        AnswerMessage(loadError)
                        ShellChip("Retry", enabled = !saving, onClick = { refresh++ })
                    }
                    rows.isEmpty() -> Text("No collections yet.")
                }
                result?.let { AnswerMessage(it, "Collection membership saved.") }
                if (saving) LoadingStatus("Saving collection membership…")
            },
            createCollection = create@{ name, created ->
                if (saving || loading || loadError != null) return@create
                saving = true
                result = null
                scope.launch {
                    try {
                        var collectionId = pendingCollection?.takeIf { it.first == name }?.second
                        if (collectionId == null) {
                            val answer = connection.call { createCollection(name).asAnswer() }
                            if (answer !is Answer.Ok) {
                                result = answer
                                return@launch
                            }
                            collectionId = (answer.fields["collection"] as? JsonObject)?.get("id")
                                ?.text()?.takeIf(String::isNotBlank)
                            if (collectionId == null) {
                                result = Answer.Error("Pythia did not return the new collection’s ID.")
                                return@launch
                            }
                            pendingCollection = name to collectionId
                        }
                        val idToAdd = checkNotNull(collectionId)
                        val ids = JsonArray(listOf(JsonPrimitive(gameId)))
                        val answer = connection.call { addToCollection(idToAdd, ids).asAnswer() }
                        val unknown = (answer as? Answer.Ok)?.fields?.get("unknown") as? JsonArray
                        result = if (unknown.isNullOrEmpty()) answer else Answer.Error("The game is no longer in the library.")
                        if (result is Answer.Ok) {
                            pendingCollection = null
                            created()
                            loading = true
                            refresh++
                        }
                    } finally {
                        saving = false
                    }
                }
            },
            onToggle = toggle@{ row ->
                if (saving || loading || loadError != null) return@toggle
                saving = true
                result = null
                scope.launch {
                    try {
                        val ids = JsonArray(listOf(JsonPrimitive(gameId)))
                        result = connection.call {
                            if (row.containsGame) removeFromCollection(row.id, ids).asAnswer()
                            else addToCollection(row.id, ids).asAnswer()
                        }
                        if (result is Answer.Ok) {
                            loading = true
                            refresh++
                        }
                    } finally {
                        saving = false
                    }
                }
            },
        )
    }
}
