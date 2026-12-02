package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

/** Settings use backend state; a rejected write never leaves an optimistic switch enabled. */
@Composable
internal fun SettingsPage(
    connection: PythiaConnection,
    backendGeneration: Long,
    offeredUpdate: Answer.Ok?,
    onUpdateChannelChanged: () -> Unit,
    onActivity: () -> Unit,
) {
    var modes by remember { mutableStateOf<Answer?>(null) }
    var config by remember { mutableStateOf<Answer?>(null) }
    var result by remember { mutableStateOf<Answer?>(null) }
    var startupResult by remember { mutableStateOf<Answer?>(null) }
    var serviceResult by remember { mutableStateOf<Answer?>(null) }
    var agentStatus by remember(connection) { mutableStateOf<Answer?>(null) }
    var syncResult by remember(connection, backendGeneration) { mutableStateOf<Answer?>(null) }
    var agentStatusBackend by remember(connection) { mutableStateOf<Long?>(null) }
    var showWineStatus by remember(connection) { mutableStateOf(false) }
    var wineStatus by remember(connection) { mutableStateOf<Answer?>(null) }
    var wineSetupFailure by remember(connection) { mutableStateOf<Answer?>(null) }
    var confirmWineSetup by remember(connection) { mutableStateOf(false) }
    var wineSetupBusy by remember(connection) { mutableStateOf(false) }
    var wineRefresh by remember(connection) { mutableIntStateOf(0) }
    var confirmSync by remember(connection, backendGeneration) { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<String?>(null) }
    var confirmQuit by remember { mutableStateOf(false) }
    var quitting by remember { mutableStateOf(false) }
    var quitResult by remember { mutableStateOf<Answer?>(null) }
    val scope = rememberCoroutineScope()
    var updateStatus by remember(connection) { mutableStateOf<Answer?>(null) }
    var updateFailure by remember(connection) { mutableStateOf<Answer?>(null) }
    var updateBusy by remember(connection) { mutableStateOf(false) }
    var updateConfirmation by remember(connection) { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(connection) {
        val current = connection.callForGeneration(backendGeneration) { getAppUpdate(false) }
        updateStatus = offeredUpdate?.takeIf {
            current is Answer.Ok && current.fields["available"]?.text() == "true" &&
                current.fields["running"]?.text() != "true" && current.fields["channel"] == it.fields["channel"]
        } ?: current
    }
    fun refreshUpdate(check: Boolean, channel: String? = null) {
        if (updateBusy) return
        updateBusy = true
        updateFailure = null
        scope.launch {
            try {
                if (channel != null) {
                    val changed = connection.callForGeneration(backendGeneration) { setAppUpdateChannel(channel) }
                    if (changed !is Answer.Ok) {
                        updateFailure = changed
                        return@launch
                    }
                    onUpdateChannelChanged()
                }
                // Automatic channel detection can read two manifests before looking up the latest release.
                updateStatus = connection.callForGeneration(backendGeneration) { getAppUpdate(check, timeoutMs = if (check) 180_000L else 60_000L) }
            } finally {
                updateBusy = false
            }
        }
    }
    val reloadLock = remember(connection) { Mutex() }
    suspend fun reload() = reloadLock.withLock {
        val refreshedModes = connection.callForGeneration(backendGeneration) { getModes() }
        val refreshedConfig = connection.callForGeneration(backendGeneration) { getUiConfig() }
        modes = refreshedModes
        config = refreshedConfig
        val syncSettings = (refreshedModes as? Answer.Ok)?.fields?.get("sync") as? JsonObject
        agentStatus = if (syncSettings?.get("available")?.text() == "true") connection.callForGeneration(backendGeneration) { getAgentStatus() } else null
        agentStatusBackend = backendGeneration
    }
    fun change(onResult: (Answer?) -> Unit = { result = it }, action: suspend () -> Answer) {
        if (busy) return
        busy = true
        onResult(null)
        scope.launch {
            try {
                onResult(action())
                reload()
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(connection, backendGeneration) {
        connection.viewRevisions
            .map { it["modesChanged"] }
            .distinctUntilChanged()
            .conflate()
            .collect { reload() }
    }
    LaunchedEffect(connection, showWineStatus, wineRefresh) {
        if (showWineStatus) {
            wineStatus = null
            connection.libraryRevision.collect {
                wineStatus = connection.callForGeneration(backendGeneration) { getWineSetup() }
            }
        }
    }
    val fields = (modes as? Answer.Ok)?.fields
    val manager = fields?.get("manager") as? JsonObject
    val service = fields?.get("service") as? JsonObject
    val sync = fields?.get("sync") as? JsonObject
    val syncOn = (sync?.get("on") as? JsonPrimitive)?.booleanOrNull
    val syncAvailable = (sync?.get("available") as? JsonPrimitive)?.booleanOrNull == true
    val managerOn = (manager?.get("on") as? JsonPrimitive)?.booleanOrNull
    val managerLocked = (manager?.get("locked") as? JsonPrimitive)?.booleanOrNull
    val serviceOn = (service?.get("on") as? JsonPrimitive)?.booleanOrNull
    val serviceAvailable = (service?.get("available") as? JsonPrimitive)?.booleanOrNull
    val serviceInstalled = (service?.get("installed") as? JsonPrimitive)?.booleanOrNull
    val consent = (service?.get("consent") as? JsonPrimitive)?.contentOrNull.orEmpty()
    if (confirmWineSetup) {
        WineSetupDialog(onDismiss = { confirmWineSetup = false }, enabled = !wineSetupBusy) {
            confirmWineSetup = false
            wineSetupBusy = true
            wineSetupFailure = null
            scope.launch {
                try {
                    val started = connection.callForGeneration(backendGeneration) { setUpWindowsGames() }
                    if (started is Answer.Ok) onActivity() else wineSetupFailure = started
                } finally {
                    wineSetupBusy = false
                }
            }
        }
    }
    updateConfirmation?.let { (version, channel) ->
        AlertDialog(
            onDismissRequest = { if (!updateBusy) updateConfirmation = null },
            title = { Text("Install Pythia $version?") },
            text = { Text("Pythia will verify the installer from the $channel channel, then close to apply the update.") },
            confirmButton = {
                TextButton(enabled = !updateBusy, onClick = install@{
                    if (updateBusy) return@install
                    updateBusy = true
                    updateFailure = null
                    scope.launch {
                        try {
                            val started = connection.callForGeneration(backendGeneration) { installAppUpdate(version, channel) }
                            updateConfirmation = null
                            if (started is Answer.Ok) onActivity() else updateFailure = started
                        } finally {
                            updateBusy = false
                        }
                    }
                }) { Text("Install update") }
            },
            dismissButton = { TextButton(enabled = !updateBusy, onClick = { updateConfirmation = null }) { Text("Cancel") } },
        )
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Settings", style = MaterialTheme.typography.titleLarge)
            TextButton(enabled = !busy, onClick = { busy = true; scope.launch {
                try { reload() } finally { busy = false }
            } }) { Text("Refresh settings") }
            result?.let { AnswerMessage(it, "Setting saved.") }
            if (busy) LoadingStatus("Updating settings…")
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Pythia updates", style = MaterialTheme.typography.titleMedium)
                when (val current = updateStatus) {
                    null -> LoadingStatus("Reading update settings…")
                    is Answer.Ok -> {
                        current.fields["line"]?.text()?.takeIf(String::isNotBlank)?.let { Text(it) }
                        if (current.fields["available"]?.text() == "true") {
                            val channel = current.fields["channel"]?.text().orEmpty()
                            if (channel.isEmpty()) Text("Pythia will detect the installed channel when it checks for updates.")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for ((key, label) in listOf("stable" to "Stable", "testing" to "Testing", "unstable" to "Unstable")) {
                                    FilterChip(
                                        selected = channel == key,
                                        enabled = !updateBusy,
                                        onClick = { if (channel != key) refreshUpdate(false, key) },
                                        label = { Text(label) },
                                    )
                                }
                            }
                            val running = current.fields["running"]?.text() == "true"
                            if (running) {
                                Text("A Pythia update is in progress.")
                                TextButton(onClick = onActivity) { Text("View Activity") }
                            }
                            TextButton(enabled = !updateBusy, onClick = { refreshUpdate(true) }) {
                                Text(if (running) "Refresh update status" else "Check for updates")
                            }
                            val version = current.fields["version"]?.text()?.takeIf(String::isNotBlank)
                            if (!running && current.fields["state"]?.text() == "newer" && version != null && channel.isNotBlank()) {
                                Button(enabled = !updateBusy, onClick = { updateConfirmation = version to channel }) { Text("Install update…") }
                            }
                        }
                    }
                    else -> {
                        AnswerMessage(current)
                        TextButton(enabled = !updateBusy, onClick = { refreshUpdate(false) }) { Text("Retry update settings") }
                    }
                }
                if (updateBusy) LoadingStatus("Reading update status…")
                updateFailure?.let { AnswerMessage(it) }
            }
        }
        item {
            Text("Library management", style = MaterialTheme.typography.titleMedium)
            AnswerMessage(modes)
            if (modes is Answer.Ok && (managerOn == null || managerLocked == null)) {
                Text("Pythia returned incomplete mode settings. Refresh to try again.")
            } else if (managerOn != null && managerLocked != null) {
                Text("Manager mode keeps Downloads and intake available. Sync with Droidtop requires it to stay on.")
                ToggleRow("Manager mode", managerOn, enabled = !busy && !managerLocked) {
                    change { connection.callForGeneration(backendGeneration) { setManagerMode(!managerOn) } }
                }
                if (managerLocked) Text(manager?.get("reason")?.text().orEmpty())
            }
        }
        if (syncOn != null || syncResult != null) item {
            if (syncOn != null) {
                ToggleRow("Sync with Droidtop", syncOn, enabled = !busy && syncAvailable) {
                    syncResult = null
                    confirmSync = !syncOn
                }
            } else {
                Text("Sync with Droidtop", style = MaterialTheme.typography.titleMedium)
            }
            sync?.get("reason")?.text()?.takeIf(String::isNotBlank)?.let { Text(it) }
            val currentAgentStatus = agentStatus.takeIf {
                agentStatusBackend == backendGeneration
            }
            when (val status = currentAgentStatus) {
                is Answer.Ok -> {
                    val serving = status.fields["serving"] as? JsonObject
                    val servingState = serving?.get("state")?.text()
                    when (servingState) {
                        "serving" -> Text("Pythia is serving paired devices.")
                        "stopped" -> Text("Pythia’s sync service stopped.")
                        "off" -> Text("Pythia’s sync service is off.")
                        else -> Text("Sync service status is unavailable.")
                    }
                    serving?.get("reason")?.text()?.takeIf(String::isNotBlank)?.let { Text(it) }
                    when (status.fields["remote_play"]?.text()) {
                        "true" -> if (servingState == "serving") {
                            Text("Paired devices allowed to start games can also watch them through Windowcast.")
                        } else {
                            Text("Windowcast game streaming requires Pythia’s sync service to be running.")
                        }
                        "false" -> Text(
                            status.fields["remote_play_reason"]?.text()?.takeIf(String::isNotBlank)
                                ?: "Game streaming is unavailable on this computer.",
                        )
                        else -> if (servingState == "serving") {
                            Text("Pythia could not confirm Windowcast streaming support.")
                        }
                    }
                }
                null -> Unit
                else -> AnswerMessage(status)
            }
            syncResult?.let {
                val message = when (syncOn) {
                    true -> "Sync setting enabled."
                    false -> "Pythia stops serving paired devices when it quits."
                    null -> "Sync setting saved. Refresh settings to see its current state."
                }
                AnswerMessage(it, message)
            }
        }
        if (service?.get("state_key")?.text() != "not_available" || serviceResult != null) item {
            Text("Windows security screens", style = MaterialTheme.typography.titleMedium)
            serviceResult?.let { AnswerMessage(it, "Service setting saved.") }
            Text("Service mode lets a paired device see and answer UAC prompts and the lock and sign-in screen.")
            if (serviceOn != null && serviceAvailable != null && serviceInstalled != null) {
                Text(service?.get("state")?.text().orEmpty())
                ToggleRow("Answer Windows security screens", serviceOn,
                    enabled = !busy && serviceAvailable && (serviceOn || consent.isNotBlank())) {
                    confirmation = if (serviceOn) "disable" else "enable"
                }
                if (!serviceAvailable) service?.get("reason")?.text()?.takeIf(String::isNotBlank)?.let { Text(it) }
                if (serviceAvailable && !serviceOn && consent.isBlank()) Text("The service explanation is unavailable. Refresh before enabling it.")
                if (serviceInstalled && !serviceOn) TextButton(enabled = !busy, onClick = { confirmation = "uninstall" }) {
                    Text("Remove the helper")
                }
            } else if (modes is Answer.Ok) Text("Service settings are unavailable. Refresh to try again.")
        }
        item {
            TextButton(onClick = { showWineStatus = !showWineStatus }) {
                Text(if (showWineStatus) "Hide Windows game runtime" else "Show Windows game runtime")
            }
            if (showWineStatus) {
                when (val current = wineStatus) {
                    null -> LoadingStatus("Checking Windows game runtime…")
                    is Answer.Ok -> {
                        val using = current.fields["using"]?.text().orEmpty()
                        val system = current.fields["system"]?.text().orEmpty()
                        when {
                            current.fields["windows"]?.text() == "true" -> Text("Windows games can run directly on this computer.")
                            using.isNotBlank() -> SelectionContainer { Text("Wine in use: $using") }
                            current.fields["supported"]?.text() == "true" -> Text("Wine was not found.")
                            else -> Text("Pythia cannot set up Wine on this system.")
                        }
                        if (!current.fields["running_job"]?.text().isNullOrBlank()) {
                            Text("Wine setup is running.")
                            TextButton(onClick = onActivity) { Text("View Activity") }
                        } else if (current.fields["supported"]?.text() == "true") {
                            TextButton(enabled = !wineSetupBusy, onClick = { confirmWineSetup = true }) {
                                Text(if (using.isBlank()) "Set up Wine…" else "Get the latest Wine build…")
                            }
                        }
                        if (system.isNotBlank() && system != using) SelectionContainer { Text("System Wine: $system") }
                        current.rows("builds").mapNotNull { it["name"]?.text()?.takeIf(String::isNotBlank) }.forEach {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    else -> AnswerMessage(current)
                }
                wineSetupFailure?.let { AnswerMessage(it) }
                TextButton(enabled = wineStatus != null && !wineSetupBusy, onClick = { wineRefresh++ }) { Text("Refresh runtime status") }
            }
        }
        item {
            Text("Startup", style = MaterialTheme.typography.titleMedium)
            startupResult?.let { AnswerMessage(it, "Startup setting saved.") }
            val startAtSignIn = ((config as? Answer.Ok)?.fields?.get("start_at_sign_in") as? JsonPrimitive)
                ?.booleanOrNull
            if (startAtSignIn != null) {
                Text("Start Pythia in the background so paired devices can connect after you sign in.")
                ToggleRow("Start at sign-in", startAtSignIn, enabled = !busy && !quitting) {
                    startupResult = null
                    change(onResult = { startupResult = it }) {
                        connection.callForGeneration(backendGeneration) { setStartAtSignIn(!startAtSignIn) }
                    }
                }
            } else {
                Text("The startup setting is unavailable.")
            }
        }
        item {
            Text("Diagnostics", style = MaterialTheme.typography.titleMedium)
            AnswerMessage(config)
            val level = (((config as? Answer.Ok)?.fields?.get("log_level")) as? JsonPrimitive)?.contentOrNull
            if (level != null) {
                Text("Log detail: ${if (level == "debug") "Debug" else "Normal"}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !busy && level != "info", onClick = { change { connection.callForGeneration(backendGeneration) { setLogLevel("normal") } } }) { Text("Normal") }
                    TextButton(enabled = !busy && level != "debug", onClick = { change { connection.callForGeneration(backendGeneration) { setLogLevel("debug") } } }) { Text("Debug") }
                }
            } else if (config is Answer.Ok) Text("Log settings are unavailable. Refresh to try again.")
            DiagnosticActions(connection, backendGeneration)
        }
        item {
            OutlinedButton(enabled = !busy && !quitting, onClick = {
                quitResult = null
                confirmQuit = true
            }) {
                Text("Quit Pythia")
            }
        }
    }
    if (confirmQuit) {
        AlertDialog(
            onDismissRequest = { if (!quitting) confirmQuit = false },
            title = { Text("Quit Pythia?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This closes Pythia and disconnects paired devices from this computer.")
                    if (quitting) LoadingStatus("Quitting Pythia…")
                    quitResult?.let { AnswerMessage(it) }
                }
            },
            confirmButton = {
                TextButton(enabled = !quitting, onClick = {
                    quitting = true
                    quitResult = null
                    scope.launch {
                        val outcome = connection.callForGeneration(backendGeneration) { quitApp() }
                        if (outcome !is Answer.Ok) {
                            quitResult = outcome
                            quitting = false
                        }
                    }
                }) { Text("Quit Pythia") }
            },
            dismissButton = {
                TextButton(enabled = !quitting, onClick = { confirmQuit = false }) { Text("Cancel") }
            },
        )
    }
    confirmSync?.let { enable ->
        AlertDialog(
            onDismissRequest = { confirmSync = null },
            title = { Text(if (enable) "Turn on Sync with Droidtop?" else "Turn off Sync with Droidtop?") },
            text = {
                Text(
                    if (enable) {
                        "Pythia listens on your network (TCP and UDP 47610, TCP 47612 for pairing, UDP 47611 for access away from home). " +
                            "It registers this computer’s address with a public discovery server so paired devices can find it away from home. " +
                            "If droidtop-agent is running here, Pythia turns it off while it serves. " +
                            "If your system asks for network access, allow it on private networks."
                    } else {
                        "Pythia stops serving paired devices when it quits. If Pythia turned droidtop-agent off, it restores the agent’s sign-in setting."
                    },
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    confirmSync = null
                    change(onResult = { syncResult = it }) {
                        connection.callForGeneration(backendGeneration) { if (enable) serveFromPythiaAgain() else turnAgentBackOn() }
                    }
                }) { Text(if (enable) "Turn on" else "Turn off") }
            },
            dismissButton = { TextButton(onClick = { confirmSync = null }) { Text("Cancel") } },
        )
    }
    confirmation?.let { action ->
        AlertDialog(onDismissRequest = { confirmation = null },
            title = { Text(when (action) { "enable" -> "Turn on service mode?"; "disable" -> "Turn off service mode?"; else -> "Remove the secure-screen helper?" }) },
            text = { Text(when (action) {
                "enable" -> consent
                "disable" -> "Windows asks for administrator approval. The helper stays installed but does nothing until you turn it on again."
                else -> "Windows asks for administrator approval. Service mode stays off."
            }, Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(enabled = !busy && (action != "enable" || consent.isNotBlank()), onClick = {
                confirmation = null
                serviceResult = null
                change(onResult = { serviceResult = it }) {
                    connection.callForGeneration(backendGeneration) { setServiceMode(action, timeoutMs = 150_000) }
                }
            }) { Text(when (action) { "enable" -> "Turn on"; "disable" -> "Turn off"; else -> "Remove" }) } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Cancel") } })
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun DiagnosticLog(connection: PythiaConnection) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var answer by remember(connection) { mutableStateOf<Answer?>(null) }
    var refresh by remember(connection) { mutableIntStateOf(0) }
    var live by remember(connection) { mutableStateOf(true) }
    var onlyProblems by remember(connection) { mutableStateOf(false) }
    var confirmClear by remember(connection) { mutableStateOf(false) }
    var clearing by remember(connection) { mutableStateOf(false) }
    var clearResult by remember(connection) { mutableStateOf<Answer?>(null) }
    var copied by remember(connection) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, refresh, live) {
        if (!live) {
            if (answer == null) answer = connection.call { getUiLog() }
            return@LaunchedEffect
        }
        connection.viewRevisions
            .map { it["uiLog"] }
            .distinctUntilChanged()
            .conflate()
            .collect {
                answer = connection.call { getUiLog() }
                delay(750) // Coalesce bursts into one snapshot while Diagnostics is visible.
            }
    }
    val allEntries = answer.rows("entries").asReversed()
    val entries = if (onlyProblems) allEntries.filter {
        it["level"]?.text() in setOf("warn", "error", "critical")
    } else allEntries
    fun entryLabel(entry: JsonObject): String = listOf("ts", "level", "source", "slot")
        .mapNotNull { key -> entry[key]?.text()?.takeIf(String::isNotBlank) }.joinToString(" · ")
    Text("Recent log entries", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = live, onClick = { live = !live }, label = { Text("Live updates") })
        FilterChip(selected = onlyProblems, onClick = { onlyProblems = !onlyProblems; copied = false }, label = { Text("Warnings and errors") })
        TextButton(enabled = entries.isNotEmpty() && !clearing, onClick = {
            clipboard.setText(AnnotatedString(entries.joinToString("\n") { entry ->
                listOf(entryLabel(entry), entry["message"]?.text().orEmpty())
                    .filter(String::isNotBlank).joinToString(" — ")
            }))
            copied = true
        }) { Text("Copy visible log") }
        TextButton(enabled = answer != null && !clearing, onClick = {
            copied = false
            answer = null
            refresh++
        }) { Text("Refresh log") }
        TextButton(enabled = !clearing && answer.rows("entries").isNotEmpty(), onClick = { confirmClear = true }) {
            Text("Clear recent entries…")
        }
    }
    if (copied) Text("Log entries copied.")
    clearResult?.let { AnswerMessage(it, "Recent entries cleared.") }
    when (val snapshot = answer) {
        null -> LoadingStatus("Loading the diagnostics log…")
        is Answer.Ok -> {
            if (entries.isEmpty()) {
                Text(if (allEntries.isEmpty()) "No log entries yet." else "No warnings or errors in the recent log.")
            } else {
                SelectionContainer {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(entries) { entry ->
                            val label = entryLabel(entry)
                            Column {
                                if (label.isNotBlank()) Text(label, style = MaterialTheme.typography.labelMedium)
                                Text(entry["message"]?.text().orEmpty())
                            }
                        }
                    }
                }
            }
        }
        else -> AnswerMessage(snapshot)
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { if (!clearing) confirmClear = false },
            title = { Text("Clear recent log entries?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This clears the recent entries shown here. Pythia keeps its log file.")
                    if (clearing) LoadingStatus("Clearing recent entries…")
                }
            },
            confirmButton = {
                TextButton(enabled = !clearing, onClick = {
                    if (clearing) return@TextButton
                    clearing = true
                    copied = false
                    clearResult = null
                    scope.launch {
                        try {
                            clearResult = connection.call { clearUiLog() }
                            confirmClear = false
                            if (clearResult is Answer.Ok) {
                                answer = null
                                refresh++
                            }
                        } finally { clearing = false }
                    }
                }) { Text("Clear entries") }
            },
            dismissButton = { TextButton(enabled = !clearing, onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun DiagnosticActions(connection: PythiaConnection, backendGeneration: Long) = key(connection, backendGeneration) {
    var appInfo by remember(connection) { mutableStateOf<Answer?>(null) }
    var infoRetry by remember(connection) { mutableIntStateOf(0) }
    LaunchedEffect(connection, infoRetry) {
        appInfo = connection.callForGeneration(backendGeneration) { getAppInfo() }
    }
    when (val info = appInfo) {
        is Answer.Ok -> {
            info.fields["version"]?.text()?.takeIf(String::isNotBlank)?.let { Text("Pythia $it") }
            info.fields["platform"]?.text()?.takeIf(String::isNotBlank)?.let { Text(it) }
        }
        null -> LoadingStatus("Loading version information…")
        else -> {
            AnswerMessage(info)
            TextButton(onClick = {
                appInfo = null
                infoRetry++
            }) { Text("Retry version lookup") }
        }
    }
    var showLog by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    TextButton(onClick = { showLog = true }) { Text("View diagnostic log") }
    TextButton(onClick = { showExport = true }) { Text("Export diagnostics…") }
    var rebuilding by remember(connection) { mutableStateOf(false) }
    var rebuildResult by remember(connection) { mutableStateOf<Answer?>(null) }
    val scope = key(connection) { rememberCoroutineScope() }
    TextButton(enabled = !rebuilding, onClick = rebuild@{
        if (rebuilding) return@rebuild
        rebuilding = true
        rebuildResult = null
        scope.launch {
            try {
                rebuildResult = connection.callForGeneration(backendGeneration) { rebuildIndex(timeoutMs = 120_000) }
            } finally {
                rebuilding = false
            }
        }
    }) { Text("Rebuild library index") }
    if (rebuilding) LoadingStatus("Rebuilding the library index…")
    rebuildResult?.let { AnswerMessage(it, "Library index rebuilt.") }
    if (showLog) DiagnosticLogDialog(connection, backendGeneration, onClose = { showLog = false })
    if (showExport) ExportReportDialog(connection, backendGeneration, diagnostics = true, onClose = { showExport = false })
}

@Composable
internal fun ExportReportDialog(
    connection: PythiaConnection,
    backendGeneration: Long,
    diagnostics: Boolean,
    onClose: () -> Unit,
) = key(connection, backendGeneration) {
    var path by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Answer?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val reportField = if (diagnostics) "report" else "path"
    val report = (result as? Answer.Ok)?.fields?.get(reportField)?.text()
    val exportFolder = (result as? Answer.Ok)?.fields?.get("folder")?.text()?.takeIf { it.isNotBlank() } ?: path
    var openResult by remember { mutableStateOf<Answer?>(null) }

    AlertDialog(
        onDismissRequest = { if (working == null) onClose() },
        title = { Text(if (diagnostics) "Export diagnostics" else "Export library report") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (diagnostics) "Save a report and any available log to a folder on this computer. Review the files before sharing them."
                    else "Save this computer’s library records as a JSON file.",
                )
                if (report.isNullOrBlank()) {
                    OutlinedTextField(
                        value = path,
                        onValueChange = {
                            path = it
                            result = null
                        },
                        enabled = working == null,
                        singleLine = true, label = { Text("Destination folder") },
                    )
                    TextButton(enabled = working == null, onClick = browse@{
                        if (working != null) return@browse
                        working = "Choose a destination in the system dialog…"
                        result = null
                        scope.launch {
                            try {
                                when (val picked = connection.callForGeneration(backendGeneration) { pickFolder("Choose a destination", timeoutMs = 120_000) }) {
                                    is Answer.Ok -> picked.fields["value"]?.text()?.takeIf { it.isNotEmpty() }?.let { path = it }
                                    else -> result = picked
                                }
                            } finally { working = null }
                        }
                    }) { Text("Browse…") }
                } else {
                    SelectionContainer { Text("Report saved to $report") }
                    (result as? Answer.Ok)?.fields?.get("warning")?.text()?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                    (result as? Answer.Ok)?.fields?.get("log")?.text()?.takeIf { it.isNotBlank() }?.let {
                        SelectionContainer { Text("Log saved to $it") }
                    }
                    TextButton(enabled = working == null, onClick = open@{
                        if (working != null) return@open
                        working = "Opening export folder…"
                        openResult = null
                        scope.launch {
                            try { openResult = connection.callForGeneration(backendGeneration) { openPath(exportFolder) } }
                            finally { working = null }
                        }
                    }) { Text("Open export folder") }
                    openResult?.let { AnswerMessage(it) }
                }
                working?.let { LoadingStatus(it) }
                result?.let { AnswerMessage(it) }
            }
        },
        confirmButton = {
            if (!report.isNullOrBlank()) TextButton(
                enabled = working == null,
                onClick = { if (working == null) onClose() },
            ) { Text("Done") }
            else TextButton(enabled = working == null && path.isNotBlank(), onClick = export@{
                if (working != null || !report.isNullOrBlank() || path.isBlank()) return@export
                val destination = path
                working = if (diagnostics) "Exporting diagnostics…" else "Exporting library…"
                result = null
                scope.launch {
                    try {
                        val exported = connection.callForGeneration(backendGeneration) {
                            if (diagnostics) exportDiagnostics(destination) else exportLibraryReport(destination)
                        }
                        result = if (exported is Answer.Ok && exported.fields[reportField]?.text().isNullOrBlank()) {
                            Answer.Error("Pythia did not report where the export was saved.")
                        } else exported
                    } finally { working = null }
                }
            }) { Text("Export") }
        },
        dismissButton = {
            if (report.isNullOrBlank()) TextButton(
                enabled = working == null,
                onClick = { if (working == null) onClose() },
            ) { Text("Cancel") }
        },
    )
}

@Composable
private fun DiagnosticLogDialog(connection: PythiaConnection, backendGeneration: Long, onClose: () -> Unit) {
    var answer by remember { mutableStateOf<Answer?>(null) }
    var refresh by remember { mutableStateOf(0) }
    var returnedEntries by remember(connection) { mutableStateOf<JsonArray?>(null) }
    LaunchedEffect(connection, refresh) {
        answer = null
        val snapshot = connection.callForGeneration(backendGeneration) { getUiLog() }
        (snapshot as? Answer.Ok)?.fields?.get("entries")?.let {
            if (it is JsonArray) returnedEntries = it
        }
        answer = snapshot
    }
    val log = returnedEntries
    val entries = log?.mapNotNull { it as? JsonObject }.orEmpty()

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Diagnostic log") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (answer) {
                    null -> LoadingStatus("Loading diagnostic log…")
                    is Answer.Ok -> when {
                        (answer as? Answer.Ok)?.fields?.get("entries") !is JsonArray ->
                            Text("Pythia did not return the diagnostic log. Refresh to try again.")
                        log.isNullOrEmpty() -> Text("No diagnostic entries yet.")
                        entries.isEmpty() -> Text("The diagnostic entries could not be read. Refresh to try again.")
                        else -> Unit
                    }
                    else -> {
                        if (entries.isNotEmpty()) Text("Showing the last loaded log.")
                        AnswerMessage(answer)
                    }
                }
                if (entries.isNotEmpty()) {
                    Text("Newest first")
                    SelectionContainer {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 360.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(entries.size) { index ->
                                val entry = entries[entries.lastIndex - index]
                                Text(
                                    listOfNotNull(entry["ts"]?.text(), entry["level"]?.text(), entry["source"]?.text())
                                        .joinToString(" · "),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Text(entry["message"]?.text().orEmpty())
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = {
            TextButton(enabled = answer != null, onClick = { refresh++ }) { Text("Refresh") }
        },
    )
}
