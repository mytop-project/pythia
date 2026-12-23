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
    PythiaGamingDialog(onDismissRequest = dismiss) {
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
