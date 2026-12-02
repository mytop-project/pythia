package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

/** Legacy inventory slots return a list, carried under value by the shared contract. */
private fun inventory(answer: Answer?): List<Pair<String, JsonObject>> =
    answer.rows("value").mapNotNull { row ->
        val id = row["id"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        id to row
    }.distinctBy { it.first }

private val categories = mapOf("library" to "Game source", "engine" to "Engine", "downloader" to "Downloader",
    "manager" to "Launcher", "metadata" to "Game information", "mod" to "Mods", "patcher" to "Patcher", "source" to "Remote source")

private fun categoryLabels(row: JsonObject): List<String> =
    (row["categories"] as? JsonArray).orEmpty().map { categories[it.text()] ?: "Other" }

@Composable
internal fun PluginsPage(connection: PythiaConnection, backendGeneration: Long?) {
    var answer by remember(connection) { mutableStateOf<Answer.Ok?>(null) }
    var loadError by remember(connection) { mutableStateOf<Answer?>(null) }
    var result by remember(connection) { mutableStateOf<Pair<String, Answer>?>(null) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var details by remember(connection) { mutableStateOf<String?>(null) }
    var retry by remember(connection) { mutableIntStateOf(0) }
    var refreshingInventory by remember(connection) { mutableStateOf(false) }
    var loadGeneration by remember(connection) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    suspend fun reloadPlugins() {
        val generation = ++loadGeneration
        val snapshot = connection.callForGeneration(backendGeneration) { getAllPlugins() }
        if (generation != loadGeneration) return
        if (snapshot is Answer.Ok) answer = snapshot
        loadError = snapshot.takeUnless { it is Answer.Ok }
        refreshingInventory = false
    }
    LaunchedEffect(connection, retry) { reloadPlugins() }
    val all = inventory(answer)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Plugins", style = MaterialTheme.typography.titleLarge) }
        item { OutlinedTextField(query, { query = it }, label = { Text("Find a plugin") }, modifier = Modifier.fillMaxWidth(), singleLine = true) }
        item {
            if (answer == null && loadError == null) LoadingStatus("Loading plugins…")
            if (refreshingInventory) LoadingStatus("Refreshing plugins…")
            loadError?.takeUnless { refreshingInventory }?.let {
                if (answer != null) Text("Could not refresh plugin settings. Showing the previous list.")
                AnswerMessage(it)
            }
            if (answer != null || loadError != null) {
                TextButton(enabled = busy == null && !refreshingInventory, onClick = refresh@{
                    if (busy != null || refreshingInventory) return@refresh
                    refreshingInventory = true
                    retry++
                }) { Text(if (loadError == null) "Refresh plugins" else "Retry loading plugins") }
            }
        }
        val search = query.trim()
        val rows = all.filter { (id, row) ->
            (listOf(id, row["display_name"]?.text().orEmpty()) + categoryLabels(row))
                .any { it.contains(search, ignoreCase = true) }
        }
        if (answer != null && loadError == null && !refreshingInventory && busy == null && rows.isEmpty()) {
            item { Text(if (all.isEmpty()) "No plugins are installed." else "No plugins match your search.") }
        }
        items(rows, key = { it.first }) { (id, row) ->
            val name = row["display_name"]?.text().orEmpty().ifBlank { id }
            val enabled = row["enabled"]?.text() == "true"
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                val kinds = categoryLabels(row)
                Text((kinds + listOfNotNull(row["version"]?.text(), row["origin"]?.text())).filter { it.isNotBlank() }.joinToString(" · "))
                TextButton(enabled = busy == null, onClick = { details = id }) { Text("Plugin details…") }
                ToggleRow(label = "Use $name", on = enabled, enabled = busy == null && !refreshingInventory && loadError == null, change = toggle@{
                    if (busy != null || refreshingInventory || loadError != null) return@toggle
                    busy = id
                    result = null
                    scope.launch {
                        try {
                            val updated = connection.callForGeneration(backendGeneration) { setPluginEnabled(id, !enabled) }
                            result = id to updated
                            if (updated is Answer.Ok) reloadPlugins()
                        } finally { busy = null }
                    }
                })
                if (busy == id) LoadingStatus("Updating plugin…")
                result?.takeIf { it.first == id }?.let { AnswerMessage(it.second, "Plugin setting saved.") }
            }
        }
    }
    details?.let { id ->
        val plugin = all.firstOrNull { it.first == id }?.second
        if (plugin != null) {
            key(id, plugin["version"], plugin["origin"]) {
                PluginDetailsDialog(connection, backendGeneration, id, plugin) { details = null }
            }
        } else {
            AlertDialog(
                onDismissRequest = { details = null },
                title = { Text("Plugin unavailable") },
                text = { Text("This plugin is no longer in the installed list.") },
                confirmButton = { TextButton(onClick = { details = null }) { Text("Close") } },
            )
        }
    }
}

@Composable
private fun PluginDetailsDialog(
    connection: PythiaConnection,
    backendGeneration: Long?,
    id: String,
    plugin: JsonObject,
    onClose: () -> Unit,
) {
    val supported = (plugin["categories"] as? JsonArray).orEmpty().map { it.text() }
        .filter { it in setOf("library", "manager", "engine", "downloader") }.distinct()
    var states by remember(connection, id, supported) { mutableStateOf(emptyMap<String, Answer.Ok>()) }
    var errors by remember(connection, id, supported) { mutableStateOf(emptyMap<String, Answer>()) }
    var refreshing by remember(connection, id, supported) { mutableStateOf(true) }
    var refresh by remember(connection, id) { mutableIntStateOf(0) }
    LaunchedEffect(connection, id, supported, refresh) {
        errors = emptyMap()
        for (category in supported) {
            val answer = connection.callForGeneration(backendGeneration) { getCapabilities(category) }
            if (answer is Answer.Ok) states = states + (category to answer)
            else errors = errors + (category to answer)
        }
        refreshing = false
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(plugin["display_name"]?.text().orEmpty().ifBlank { id }) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text((categoryLabels(plugin) + listOfNotNull(plugin["version"]?.text(), plugin["origin"]?.text()))
                        .filter(String::isNotBlank).joinToString(" · "))
                    plugin["author"]?.text()?.takeIf(String::isNotBlank)?.let { Text("By $it") }
                }
                items(supported, key = { it }) { category ->
                    Column {
                        Text(categories.getValue(category), style = MaterialTheme.typography.titleSmall)
                        val error = errors[category]
                        if (error != null && states[category] != null) Text("Showing the last known status.")
                        when (val answer = states[category]) {
                            null -> if (error == null) LoadingStatus("Checking plugin…")
                            is Answer.Ok -> {
                                val state = answer.rows("plugins").firstOrNull { it["id"]?.text() == id }?.get("state") as? JsonObject
                                val message = state?.get("error")?.text()?.takeIf(String::isNotBlank)
                                    ?: state?.get("unknown")?.text()?.takeIf(String::isNotBlank)
                                val status = when (category) {
                                    "library" -> if (state?.get("has_account")?.text() == "false") "No account required"
                                        else capabilityStatus(state, "connected", "Account connected", "Account disconnected")
                                    "manager" -> capabilityStatus(state, "available", "Launcher available", "Launcher unavailable")
                                    "engine" -> capabilityStatus(state, "installed", "Tool installed", "Tool unavailable")
                                    else -> capabilityStatus(state, "watching", "Watching downloads", "Idle")
                                }
                                Text(message ?: status)
                                state?.get("tool_version")?.text()?.takeIf(String::isNotBlank)?.let { Text("Tool version $it") }
                            }
                        }
                        error?.let { AnswerMessage(it) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = {
            if (supported.isNotEmpty()) TextButton(enabled = !refreshing, onClick = {
                if (!refreshing) {
                    refreshing = true
                    refresh++
                }
            }) { Text(if (refreshing) "Checking…" else if (errors.isNotEmpty()) "Retry" else "Refresh") }
        },
    )
}

private fun capabilityStatus(state: JsonObject?, key: String, yes: String, no: String): String =
    when (state?.get(key)?.text()) {
        "true" -> yes
        "false" -> no
        else -> "Status unavailable"
    }

@Composable
internal fun AccountsPage(connection: PythiaConnection, backendGeneration: Long?) {
    var answer by remember(connection) { mutableStateOf<Answer.Ok?>(null) }
    var accountError by remember(connection) { mutableStateOf<Answer?>(null) }
    var refreshingAccounts by remember(connection) { mutableStateOf(false) }
    var result by remember { mutableStateOf<Answer?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember(connection) { mutableIntStateOf(0) }
    var jobsRefresh by remember(connection) { mutableIntStateOf(0) }
    var jobsError by remember(connection) { mutableStateOf<Answer?>(null) }
    var activeSyncs by remember(connection) { mutableStateOf(emptySet<String>()) }
    val revisions by connection.viewRevisions.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, refresh, revisions["accountSyncComplete"]) {
        refreshingAccounts = true
        val snapshot = connection.callForGeneration(backendGeneration) { getAccountPlugins() }
        if (snapshot is Answer.Ok) answer = snapshot
        accountError = snapshot.takeUnless { it is Answer.Ok }
        refreshingAccounts = false
    }
    LaunchedEffect(connection, jobsRefresh) {
        connection.viewRevisions
            .map { it["jobsChanged"] }
            .distinctUntilChanged()
            .conflate()
            .collect {
                val snapshot = connection.callForGeneration(backendGeneration) { getJobs() }
                jobsError = snapshot.takeUnless { it is Answer.Ok }
                if (snapshot is Answer.Ok) {
                    activeSyncs = snapshot.rows("jobs")
                        .filter { it["state"]?.text() == "running" }
                        .mapNotNull { it["kind"]?.text()?.takeIf { kind -> kind.startsWith("sync:") }?.removePrefix("sync:") }
                        .toSet()
                }
            }
    }
    val rows = inventory(answer)
    val syncableAccounts = rows.filter { (_, row) ->
        row["connected"]?.text() == "true" && row["bulk_sync"]?.text() != "false"
    }
    val inventoryCurrent = answer != null && accountError == null && !refreshingAccounts
    val canSync = inventoryCurrent && syncableAccounts.any { it.first !in activeSyncs }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Accounts", style = MaterialTheme.typography.titleLarge) }
        item {
            TextButton(enabled = !busy && canSync, onClick = sync@{
                if (busy || !canSync) return@sync
                busy = true
                result = null
                scope.launch {
                    try {
                        result = connection.callForGeneration(backendGeneration) { syncAllAccounts() }
                        jobsRefresh++
                    } finally { busy = false }
                }
            }) { Text("Sync connected accounts") }
            if (inventoryCurrent && !busy && !canSync && rows.isNotEmpty()) {
                Text(
                    if (syncableAccounts.isEmpty()) "No connected accounts are eligible for bulk sync."
                    else if (jobsError == null) "All eligible accounts are already syncing. See Activity for progress."
                    else "The last update showed all eligible accounts syncing.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (busy) LoadingStatus("Requesting account sync…")
            if (jobsError != null && answer is Answer.Ok) {
                Text("Couldn’t refresh account sync status.")
                TextButton(onClick = { jobsRefresh++ }) { Text("Retry sync status") }
            }
            if (refreshingAccounts || (answer == null && accountError == null)) LoadingStatus("Loading accounts…")
            if (!refreshingAccounts) accountError?.let {
                if (answer != null) Text("Showing the last loaded accounts.")
                AnswerMessage(it)
            }
            if (answer != null || accountError != null) {
                TextButton(enabled = !busy && !refreshingAccounts, onClick = refreshAccounts@{
                    if (busy || refreshingAccounts) return@refreshAccounts
                    refreshingAccounts = true
                    refresh++
                }) { Text(if (accountError == null) "Refresh accounts" else "Retry loading accounts") }
            }
            result?.let {
                val started = (it as? Answer.Ok)?.fields?.get("started") as? JsonArray
                val failed = (it as? Answer.Ok)?.fields?.get("failed") as? JsonArray
                val alreadySyncing = (it as? Answer.Ok)?.fields?.get("already_syncing") as? JsonArray
                val failedNames = failed.orEmpty().map { it.text() }.map { id ->
                    rows.firstOrNull { it.first == id }?.second?.get("display_name")?.text().orEmpty().ifBlank { id }
                }.filter(String::isNotBlank).joinToString()
                val message = when {
                    failedNames.isNotEmpty() && started.isNullOrEmpty() -> "Could not start sync for $failedNames."
                    failedNames.isNotEmpty() -> "Could not start sync for $failedNames. See Activity for the syncs that started."
                    started.isNullOrEmpty() && !alreadySyncing.isNullOrEmpty() -> "Account sync is already running. See Activity for progress."
                    started?.isEmpty() == true -> "There are no connected accounts to sync."
                    else -> "Sync requested. See Activity for progress."
                }
                AnswerMessage(it, message)
            }
        }
        if (inventoryCurrent && rows.isEmpty()) item { Text("No installed source provides an account.") }
        items(rows, key = { it.first }) { (id, row) ->
            AccountRow(
                connection, id, row, syncing = id in activeSyncs,
                backendGeneration = backendGeneration,
                syncStatusStale = jobsError != null,
                accountStale = accountError != null || refreshingAccounts,
                reload = { refresh++ },
                refreshSyncStatus = { jobsRefresh++ },
            )
        }
    }
}

@Composable
private fun AccountRow(
    connection: PythiaConnection,
    backendGeneration: Long?,
    id: String,
    row: JsonObject,
    syncing: Boolean,
    syncStatusStale: Boolean,
    accountStale: Boolean,
    reload: () -> Unit,
    refreshSyncStatus: () -> Unit,
) {
    var confirmClear by remember(id) { mutableStateOf(false) }
    var result by remember(id) { mutableStateOf<Answer?>(null) }
    var successMessage by remember(id) { mutableStateOf<String?>(null) }
    var busy by remember(id) { mutableStateOf(false) }
    var pasted by remember(id) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val browser = row["browser"] as? JsonObject
    val connected = row["connected"]?.text() == "true"
    fun runAction(success: String? = null, action: suspend () -> Unit) {
        if (busy || accountStale) return
        busy = true
        result = null
        successMessage = success
        scope.launch {
            try { action() } finally { busy = false }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(row["display_name"]?.text().orEmpty().ifBlank { id }, style = MaterialTheme.typography.titleMedium)
        val statusUnavailable = row["connected"]?.text().isNullOrBlank()
        Text(when {
            statusUnavailable -> "Connection status unavailable"
            connected -> "Connected"
            else -> "Not connected"
        })
        if (statusUnavailable && !accountStale) {
            TextButton(enabled = !busy, onClick = reload) { Text("Retry account status") }
        }
        if (browser != null && browser.isNotEmpty()) {
            TextButton(enabled = !busy && !accountStale, onClick = { runAction("Continue signing in in your browser.") {
                result = connection.callForGeneration(backendGeneration) { openAccountLogin(id) }
            } }) { Text("Sign in with your browser") }
            OutlinedTextField(pasted, { pasted = it }, label = { Text(browser["paste"]?.text() ?: "Paste the sign-in response") },
                modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !busy && !accountStale)
            Button(enabled = !busy && !accountStale && pasted.isNotBlank(), onClick = { runAction("Sign-in completed.") {
                result = connection.callForGeneration(backendGeneration) { finishAccountConnect(id, pasted.trim()) }
                if (result is Answer.Ok) { pasted = ""; reload() }
            } }) { Text("Finish sign-in") }
        }
        for (field in (row["fields"] as? JsonArray).orEmpty()) {
            val spec = field as? JsonObject ?: continue
            val key = spec["key"]?.text()?.takeIf(String::isNotBlank) ?: continue
            var value by remember(id, key) { mutableStateOf("") }
            OutlinedTextField(value, { value = it }, label = { Text(spec["label"]?.text() ?: "Account value") },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy && !accountStale,
                visualTransformation = if (spec["secret"]?.text() == "true") PasswordVisualTransformation() else VisualTransformation.None)
            TextButton(enabled = !busy && !accountStale && value.isNotBlank(), onClick = { runAction("Credential saved on this computer.") {
                result = connection.callForGeneration(backendGeneration) { setAccountCredential(id, key, value) }
                if (result is Answer.Ok) { value = ""; reload() }
            } }) { Text("Save ${spec["label"]?.text() ?: "account value"}") }
        }
        if (connected) TextButton(enabled = !busy && !accountStale && !syncing, onClick = { runAction {
            val answer = connection.callForGeneration(backendGeneration) { syncAccount(id) }
            result = answer
            if (answer is Answer.Ok) {
                successMessage = if (answer.fields["already_syncing"]?.text() == "true") {
                    "This account is already syncing. See Activity for progress."
                } else {
                    "Sync requested. See Activity for progress."
                }
            }
            refreshSyncStatus()
        } }) {
            Text(when {
                !syncing -> "Sync library"
                syncStatusStale -> "Sync status unavailable"
                else -> "Syncing library…"
            })
        }
        if (row["has_local_credentials"]?.text() == "true") {
            TextButton(enabled = !busy && !accountStale && !syncing, onClick = { confirmClear = true }) { Text("Clear credentials on this computer…") }
        }
        if (busy) LoadingStatus("Updating account…")
        result?.let { AnswerMessage(it, successMessage) }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear local account credentials?") },
            text = { Text("This removes the credentials saved by this computer. Pythia may still connect using credentials synced from another computer.") },
            confirmButton = {
                TextButton(enabled = !busy && !accountStale && !syncing, onClick = {
                    confirmClear = false
                    runAction("Local credentials cleared.") {
                        result = connection.callForGeneration(backendGeneration) { clearLocalAccountCredentials(id) }
                        if (result is Answer.Ok) reload()
                    }
                }) { Text("Clear credentials") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}
