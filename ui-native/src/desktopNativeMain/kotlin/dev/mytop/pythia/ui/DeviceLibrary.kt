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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

@Composable
internal fun DeviceSyncDialog(
    connection: PythiaConnection,
    backendGeneration: Long?,
    deviceId: String,
    deviceName: String,
    onClose: () -> Unit,
) {
    var answer by remember(connection, deviceId) { mutableStateOf<Answer.Ok?>(null) }
    var loadError by remember(connection, deviceId) { mutableStateOf<Answer?>(null) }
    var refreshing by remember(connection, deviceId) { mutableStateOf(true) }
    var refresh by remember(connection, deviceId) { mutableIntStateOf(0) }
    LaunchedEffect(connection, backendGeneration, deviceId, refresh) {
        val response = connection.callForGeneration(backendGeneration) { deviceSyncs(deviceId) }
        if (response is Answer.Ok) {
            val rows = response.fields["rows"] as? JsonArray
            val complete = rows != null && rows.all { item ->
                val row = item as? JsonObject
                !row?.get("what")?.text().isNullOrBlank() &&
                    (row?.get("syncs") as? JsonPrimitive)?.booleanOrNull != null
            }
            if (complete) {
                answer = response
                loadError = null
            } else {
                loadError = Answer.Unavailable("Pythia returned incomplete sync settings for this device. Try again.")
            }
        } else {
            loadError = response
        }
        refreshing = false
    }
    val rows = answer.rows("rows")
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("What syncs with $deviceName") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    if (refreshing) LoadingStatus("Loading sync settings…")
                    else loadError?.let {
                        if (answer != null) Text("Showing the last loaded sync settings.")
                        AnswerMessage(it)
                    }
                    if (!refreshing && loadError == null && rows.isEmpty()) Text("No sync details are available.")
                }
                items(rows) { row ->
                    Column {
                        Text(row["what"]?.text().orEmpty(), style = MaterialTheme.typography.titleSmall)
                        val syncStatus = row["status"]?.text()?.takeIf(String::isNotBlank) ?: when (row["syncs"]?.text()) {
                            "true" -> "Syncs"
                            "false" -> "Does not sync"
                            else -> "Sync status unavailable"
                        }
                        Text(syncStatus)
                        row["detail"]?.text()?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = {
            TextButton(enabled = !refreshing, onClick = {
                if (!refreshing) {
                    refreshing = true
                    refresh++
                }
            }) { Text(if (loadError == null) "Refresh" else "Retry") }
        },
    )
}

@Composable
internal fun DeviceLibraryDialog(
    connection: PythiaConnection,
    backendGeneration: Long?,
    deviceId: String,
    deviceName: String,
    onClose: () -> Unit,
    onActivity: () -> Unit,
) {
    var answer by remember(connection, deviceId) { mutableStateOf<Answer.Ok?>(null) }
    var loadError by remember(connection, deviceId) { mutableStateOf<Answer?>(null) }
    var refreshing by remember(connection, deviceId) { mutableStateOf(true) }
    var retry by remember(deviceId) { mutableIntStateOf(0) }
    var copying by remember(deviceId) { mutableStateOf<String?>(null) }
    var launching by remember(deviceId) { mutableStateOf<String?>(null) }
    var actionResult by remember(deviceId) { mutableStateOf<Pair<String, Answer>?>(null) }
    var search by remember(deviceId) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, backendGeneration, deviceId, retry) {
        val response = connection.callForGeneration(backendGeneration) { deviceOffered(deviceId) }
        if (response is Answer.Ok) {
            val offered = response.fields["offered"] as? JsonObject
            val library = (offered?.get("library") as? JsonPrimitive)?.booleanOrNull
            val launch = (offered?.get("launch") as? JsonPrimitive)?.booleanOrNull
            if (library == null || launch == null || response.fields["games"] !is JsonArray) {
                loadError = Answer.Unavailable("The device returned incomplete sharing information. Try again.")
            } else {
                answer = response
                loadError = null
            }
        } else {
            loadError = response
        }
        refreshing = false
    }
    val permissions = answer?.fields?.get("offered") as? JsonObject
    val canPlayThere = permissions?.get("launch")?.text() == "true"
    val busy = copying != null || launching != null
    val canAct = !busy && !refreshing && loadError == null
    val games = remember(answer) {
        answer.rows("games").mapNotNull { row ->
            row["key"]?.text()?.takeIf(String::isNotBlank)?.let { it to row }
        }.distinctBy { it.first }
    }
    val query = search.trim()
    val shownGames = remember(games, query) {
        games.filter { (_, row) ->
            query.isEmpty() || listOf("title", "platform", "version").any { field ->
                row[field]?.text()?.contains(query, ignoreCase = true) == true
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Shared by $deviceName") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    if (refreshing) LoadingStatus("Checking what the device shares…")
                    loadError?.takeUnless { refreshing }?.let {
                        if (answer != null) Text("Showing the last loaded shared library.")
                        AnswerMessage(it)
                    }
                    if (answer != null) {
                        if (permissions?.get("saves")?.text() == "true") Text("This device shares saves.")
                        if (games.isEmpty()) Text(
                            if (permissions?.get("library")?.text() == "true") "No games are available to copy."
                            else "This device has not shared its library with this computer."
                        )
                        else {
                            Text("Copying adds the game to this computer’s first game folder.")
                            OutlinedTextField(
                                value = search, onValueChange = { search = it }, enabled = !busy, singleLine = true,
                                label = { Text("Search by game, platform, or version") }, modifier = Modifier.fillMaxWidth(),
                            )
                            if (shownGames.isEmpty()) Text("No shared games match your search.")
                        }
                    }
                    actionResult?.takeIf { (key, _) -> shownGames.none { it.first == key } }?.let { (_, result) ->
                        val message = (result as? Answer.Ok)?.fields?.get("message")?.text()?.takeIf(String::isNotBlank)
                        AnswerMessage(result, message ?: "Started on $deviceName.")
                    }
                }
                items(shownGames, key = { it.first }) { (key, row) ->
                    val title = row["title"]?.text().orEmpty().ifBlank { "Untitled game" }
                    val platform = row["platform"]?.text()?.takeIf(String::isNotBlank)
                    val version = row["version"]?.text()?.takeIf(String::isNotBlank)
                    val size = row["size"]?.text()?.toLongOrNull()?.takeIf { it > 0 }?.let { ValueFormat.size(it) }
                    Column {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        listOfNotNull(platform, version, size).joinToString(" · ").takeIf(String::isNotBlank)?.let { Text(it) }
                        if (row["accepted"]?.text() == "true") Text("Copied here before")
                        TextButton(enabled = canAct, onClick = copy@{
                            if (refreshing || loadError != null || copying != null || launching != null) return@copy
                            copying = key
                            actionResult = null
                            scope.launch {
                                try {
                                    val result = connection.callForGeneration(backendGeneration) { acceptOfferedGame(deviceId, key, title) }
                                    if (result is Answer.Ok) {
                                        onClose()
                                        onActivity()
                                    } else {
                                        actionResult = key to result
                                        refreshing = true
                                        retry++
                                    }
                                } finally {
                                    copying = null
                                }
                            }
                        }) { Text("Copy here") }
                        if (canPlayThere) {
                            TextButton(enabled = canAct, onClick = play@{
                                if (refreshing || loadError != null || copying != null || launching != null) return@play
                                launching = key
                                actionResult = null
                                scope.launch {
                                    try {
                                        val result = connection.callForGeneration(backendGeneration) { playOnDevice(deviceId, key, title) }
                                        actionResult = key to result
                                        if (result !is Answer.Ok) {
                                            refreshing = true
                                            retry++
                                        }
                                    } finally {
                                        launching = null
                                    }
                                }
                            }) { Text("Play on $deviceName") }
                        }
                        if (copying == key) LoadingStatus("Starting copy…")
                        if (launching == key) LoadingStatus("Asking $deviceName to start the game…")
                        actionResult?.takeIf { it.first == key }?.second?.let { result ->
                            val message = (result as? Answer.Ok)?.fields?.get("message")?.text()?.takeIf(String::isNotBlank)
                            AnswerMessage(result, message ?: "Started on $deviceName.")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !refreshing && !busy, onClick = refresh@{
                if (refreshing || copying != null || launching != null) return@refresh
                refreshing = true
                retry++
            }) {
                Text(if (loadError == null) "Refresh" else "Retry")
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Close") } },
    )
}
