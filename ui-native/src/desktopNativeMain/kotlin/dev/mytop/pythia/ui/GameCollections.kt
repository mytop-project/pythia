package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.ActionRow
import dev.droidtop.shell.gamepad.GamingActionSheet
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.GamingCollectionMembership
import dev.droidtop.shell.gamepad.GamingCollectionMembershipEditor
import dev.droidtop.shell.gamepad.ShellChip
import dev.droidtop.shell.gamepad.requestFocusWhenAttached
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
    if (target != null && deleting) {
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
    if (name != null) {
        val nameFocus = remember { FocusRequester() }
        fun submitName() {
            if (name.isBlank()) return
            save {
                connection.call {
                    if (target == null) createCollection(name.trim()).asAnswer()
                    else renameCollection(target.first, name.trim()).asAnswer()
                }
            }
        }
        AlertDialog(
            onDismissRequest = { if (!saving) returnToList() },
            title = { Text(if (target == null) "New collection" else "Rename collection") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LaunchedEffect(nameFocus) { requestFocusWhenAttached(nameFocus, "Collection name") }
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            draft = it
                            result = null
                        },
                        modifier = Modifier.focusRequester(nameFocus),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitName() }),
                        enabled = !saving,
                        label = { Text("Collection name") },
                        singleLine = true,
                    )
                    if (saving) LoadingStatus("Updating collection…")
                    result?.let { AnswerMessage(it) }
                }
            },
            confirmButton = {
                ShellChip("Save", enabled = !saving && name.isNotBlank(), onClick = ::submitName)
            },
            dismissButton = {
                ShellChip("Cancel", enabled = !saving, onClick = ::returnToList)
            },
        )
        return
    }

    val dismiss = { if (target == null) onClose() else returnToList() }
    val actions = if (target != null) listOf(
        ActionRow("Rename") { draft = target.second },
        ActionRow("Delete", danger = true) { deleting = true },
        ActionRow("Back", onSelect = dismiss),
    ) else buildList {
        if (!loading && loadError == null) {
            add(ActionRow("New collection") { draft = ""; result = null })
            for (row in collections) {
                val id = row["id"]?.text()?.takeIf(String::isNotBlank) ?: continue
                val label = row["name"]?.text().orEmpty().ifBlank { id }
                add(ActionRow(label) {
                    selected = id to label
                    result = null
                })
            }
        }
        if (!loading && loadError != null) add(ActionRow("Retry", onSelect = onRefresh))
        add(ActionRow("Close", onSelect = dismiss))
    }
    val window = LocalShellWindow.current
    Dialog(onDismissRequest = dismiss) {
        GamingActionSheet(
            title = target?.second ?: "Manage collections",
            actions = actions,
            onDismiss = dismiss,
            modifier = Modifier.width(window.panelWidth(520.dp)),
        ) {
            if (target == null) {
                when {
                    loading -> LoadingStatus("Loading collections…")
                    loadError != null -> AnswerMessage(loadError)
                    collections.isEmpty() -> Text("No collections yet.")
                }
                result?.let { AnswerMessage(it, "Collection updated.") }
            }
        }
    }
}

@Composable
internal fun GameCollectionsDialog(connection: PythiaConnection, gameId: String, title: String, onClose: () -> Unit) {
    var snapshot by remember(connection) { mutableStateOf<Answer?>(null) }
    var loadError by remember(connection) { mutableStateOf<Answer?>(null) }
    var result by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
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
                        result = connection.call { createCollectionWithGame(name, gameId).asAnswer() }
                        if (result is Answer.Ok) {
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
