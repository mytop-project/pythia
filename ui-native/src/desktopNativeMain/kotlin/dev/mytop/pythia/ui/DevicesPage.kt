package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

internal fun Answer?.rows(name: String): List<JsonObject> =
    ((this as? Answer.Ok)?.fields?.get(name) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

private data class PairingRequest(val mode: String, val code: String = "")

private fun String?.isFinishedPairing(): Boolean = this == "paired" || this == "failed" || this == "idle"

@Composable
internal fun DevicesPage(
    connection: PythiaConnection,
    codePairingRequest: Answer?,
    submittingPairingCode: Boolean,
    onSubmitPairingCode: (String) -> Unit,
    onActivity: () -> Unit,
) {
    val connectionState by connection.state.collectAsState()
    val backendGeneration = (connectionState as? PythiaState.Ready)?.generation
    val connected = backendGeneration != null
    var devices by remember(connection) { mutableStateOf<Answer.Ok?>(null) }
    var devicesError by remember(connection) { mutableStateOf<Answer?>(null) }
    var deviceRefresh by remember(connection) { mutableStateOf(0) }
    var retryingDevices by remember(connection) { mutableStateOf(false) }
    var sharingRefresh by remember(connection) { mutableStateOf<Int?>(null) }
    var savingDevice by remember(connection) { mutableStateOf<String?>(null) }
    var deviceChangeResult by remember(connection) { mutableStateOf<Pair<String, Answer>?>(null) }
    var found by remember(connection, backendGeneration) { mutableStateOf<Answer?>(null) }
    var result by remember(connection, backendGeneration) { mutableStateOf<Answer?>(null) }
    var status by remember(connection, backendGeneration) { mutableStateOf<Answer?>(null) }
    var invitation by remember(connection, backendGeneration) { mutableStateOf<Answer?>(null) }
    var mode by remember(connection, backendGeneration) { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var forgetting by remember(connection, backendGeneration) { mutableStateOf<JsonObject?>(null) }
    var browsingDevice by remember(connection, backendGeneration) { mutableStateOf<Pair<String, String>?>(null) }
    var inspectingSync by remember(connection, backendGeneration) { mutableStateOf<Pair<String, String>?>(null) }
    var networkRequest by remember(connection, backendGeneration) { mutableStateOf<PairingRequest?>(null) }
    var networkResult by remember(connection, backendGeneration) { mutableStateOf<Answer?>(null) }
    var checkingNetwork by remember { mutableStateOf(false) }
    var findingComputers by remember { mutableStateOf(false) }
    var pickingComputer by remember(connection) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val revisions by connection.viewRevisions.collectAsState()
    var deviceListGeneration by remember(connection) { mutableStateOf<Long?>(null) }
    val pairingJobId = (codePairingRequest as? Answer.Ok)?.fields?.get("job")?.text()
    var pairingJob by remember(connection, backendGeneration, pairingJobId) { mutableStateOf<JsonObject?>(null) }
    var pairingStatusRetry by remember(connection, backendGeneration, pairingJobId) { mutableIntStateOf(0) }
    var pairingStatusUnavailable by remember(connection, backendGeneration, pairingJobId) { mutableStateOf(false) }
    var pairingStatusError by remember(connection, backendGeneration, pairingJobId) { mutableStateOf<Answer?>(null) }
    var retryingPairingStatus by remember(connection, backendGeneration, pairingJobId) { mutableStateOf(false) }
    val pairingJobState = pairingJob?.get("state")?.text()
    val pairingJobPending = !pairingJobId.isNullOrBlank() &&
        (pairingJobState == "running" || (pairingJobState == null && !pairingStatusUnavailable))
    LaunchedEffect(connection, backendGeneration, pairingJobId, pairingStatusRetry, revisions["jobsChanged"]) {
        if (!pairingJobId.isNullOrBlank() && pairingJobState != "done" && pairingJobState != "failed") {
            val snapshot = connection.callForGeneration(backendGeneration) { getJobs() }
            val matchingJob = snapshot.rows("jobs").firstOrNull { it["id"]?.text() == pairingJobId }
            // A successful snapshot can drop a completed job or come from a restarted backend.
            if (snapshot is Answer.Ok) pairingJob = matchingJob
            pairingStatusUnavailable = matchingJob == null
            pairingStatusError = snapshot.takeUnless { it is Answer.Ok }
            retryingPairingStatus = false
        }
    }
    LaunchedEffect(codePairingRequest) {
        if (codePairingRequest is Answer.Ok) code = ""
    }
    fun startPairing(request: PairingRequest) {
        if (backendGeneration == null ||
            (connection.state.value as? PythiaState.Ready)?.generation != backendGeneration) return
        if (request.mode == "typed") {
            onSubmitPairingCode(request.code)
        } else {
            result = null
            status = null
            invitation = null
            found = null
            mode = request.mode
        }
    }
    val canStartPairing = connected && !busy && !submittingPairingCode && !pairingJobPending && mode.isEmpty()
    fun requestPairing(request: PairingRequest) {
        if (busy || !canStartPairing) return
        busy = true
        checkingNetwork = true
        scope.launch {
            try {
                when (val decision = pairingNetworkDecision(connection.callForGeneration(backendGeneration) { pairingNetworkExplained() })) {
                    PairingNetworkDecision.Ready -> startPairing(request)
                    PairingNetworkDecision.Explain -> { networkResult = null; networkRequest = request }
                    is PairingNetworkDecision.Blocked -> result = decision.answer
                }
            } finally { checkingNetwork = false; busy = false }
        }
    }
    val completedPairing = pairingJobId.takeIf { pairingJobState == "done" }
    LaunchedEffect(connection, backendGeneration, deviceRefresh, completedPairing, revisions["handheldsChanged"]) {
        if (backendGeneration == null) {
            retryingDevices = false
            return@LaunchedEffect
        }
        retryingDevices = true
        val requestedRefresh = deviceRefresh
        val snapshot = connection.callForGeneration(backendGeneration) { getHandhelds() }
        devicesError = snapshot.takeUnless { it is Answer.Ok }
        if (snapshot is Answer.Ok) {
            devices = snapshot
            deviceListGeneration = backendGeneration
        }
        retryingDevices = false
        if (sharingRefresh?.let { requestedRefresh >= it } == true) sharingRefresh = null
    }
    fun retryDevices() {
        if (retryingDevices) return
        retryingDevices = true
        deviceRefresh++
    }
    val deviceListCurrent = connected && deviceListGeneration == backendGeneration &&
        devices != null && devicesError == null && !retryingDevices
    var pairingPollFailed by remember(connection, backendGeneration, mode) { mutableStateOf(false) }
    var offerSession by remember(connection, backendGeneration, mode) { mutableStateOf<PythiaSession?>(null) }
    // Serialize withdrawal while this connection survives. A lost IPC client still needs a backend-owned offer lease.
    LaunchedEffect(connection, backendGeneration, mode) {
        val activeMode = mode
        if (activeMode.isNotEmpty() && backendGeneration != null) {
            invitation = null
            val owned = connection.withPairingSession(backendGeneration, activeMode == "compare") { initial ->
                offerSession = this
                status = initial
                invitation = status
                if (status is Answer.Ok) while (true) {
                    delay(1_000)
                    status = call { if (activeMode == "compare") pairCompareStatus() else pairingStatus() }
                    val state = (status as? Answer.Ok)?.fields?.get("state")?.text()
                    if (state.isFinishedPairing() || status !is Answer.Ok) {
                        pairingPollFailed = status !is Answer.Ok
                        invitation = null
                        deviceRefresh++
                        break
                    }
                }
                offerSession = null
            }
            if (!owned) status = Answer.Unavailable("Pythia is not connected. Try pairing again after it reconnects.")
        }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Devices", style = MaterialTheme.typography.titleLarge) }
        item { Text("Pair a handheld or another computer to share your library and saves.") }
        item {
            Button(enabled = canStartPairing, onClick = { requestPairing(PairingRequest("compare")) }) { Text("Pair on this network") }
            TextButton(enabled = canStartPairing, onClick = { requestPairing(PairingRequest("code")) }) { Text("Show a pairing code") }
            if (checkingNetwork) LoadingStatus("Checking pairing…")
            if (mode.isNotEmpty()) {
                val state = (status as? Answer.Ok)?.fields?.get("state")?.text()
                val finished = state.isFinishedPairing() || (status != null && status !is Answer.Ok)
                TextButton(onClick = {
                    mode = ""
                    status = null
                    invitation = null
                    offerSession = null
                    found = null
                }) {
                    Text(if (finished) "Done" else "Stop pairing")
                }
            }
        }
        if (mode.isNotEmpty()) {
            item {
                status?.let { AnswerMessage(it) }
                if (pairingPollFailed) Text("This pairing session ended. Select Done and start a new one.")
                pickingComputer?.let { LoadingStatus("Contacting $it…") }
                val fields = (status as? Answer.Ok)?.fields
                val state = fields?.get("state")?.text()
                val currentCode = fields?.get("code")?.text()?.takeIf(String::isNotBlank)
                val codeOfferWaiting = mode == "code" && status is Answer.Ok && (state == null || state == "waiting")
                val visibleCode = when {
                    state == "comparing" && !confirming -> currentCode
                    codeOfferWaiting -> currentCode
                        ?: (invitation as? Answer.Ok)?.fields?.get("code")?.text()?.takeIf(String::isNotBlank)
                    else -> null
                }
                visibleCode?.let {
                    SelectionContainer { Text(it, style = MaterialTheme.typography.headlineLarge) }
                }
                fields?.get("name")?.text()?.let { Text(it) }
                when (state) {
                    "paired" -> Text("Paired with ${fields?.get("paired")?.text().orEmpty()}")
                    "failed" -> Text(fields?.get("error")?.text() ?: "Pairing did not finish.", color = MaterialTheme.colorScheme.error)
                    "idle" -> Text("This pairing session ended. Select Done to start a new one.")
                    "finishing" -> Text("Waiting for the other device…")
                    "comparing" -> {
                        if (confirming) LoadingStatus("Waiting for pairing to finish…")
                        else if (currentCode == null) LoadingStatus("Waiting for the comparison code…")
                        else {
                            Text("Do both screens show this code?")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for ((same, label) in listOf(false to "Different codes", true to "Same code")) {
                                    Button(enabled = !busy && offerSession != null, onClick = confirm@{
                                        if (busy) return@confirm
                                        val session = offerSession ?: return@confirm
                                        busy = true
                                        confirming = true
                                        scope.launch {
                                            try {
                                                val confirmed = session.call { confirmPairing(same, timeoutMs = 150_000) }
                                                if (mode == "compare") {
                                                    result = confirmed
                                                    // The comparison code is single-use, including when the codes differ.
                                                    mode = ""
                                                }
                                                if (confirmed is Answer.Ok) deviceRefresh++
                                            } finally {
                                                confirming = false
                                                busy = false
                                            }
                                        }
                                    }) { Text(label) }
                                }
                            }
                        }
                    }
                    else -> when {
                        status == null -> LoadingStatus("Starting pairing…")
                        status !is Answer.Ok -> Unit
                        codeOfferWaiting -> {
                            val places = invitation.rows("places").mapNotNull { place ->
                                val address = place["address"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                                address to place["label"]?.text().orEmpty()
                            }.distinctBy { it.first }
                            Text("On Droidtop, go to Settings → Network → Computers and handhelds → Pair a computer. Enter an address below and the code above.")
                            if (places.isEmpty()) {
                                Text("No computer address is available. Check your network and start pairing again.")
                            }
                            places.forEach { (address, label) ->
                                Column {
                                    if (label.isNotBlank()) Text(label, style = MaterialTheme.typography.labelMedium)
                                    SelectionContainer { Text(address) }
                                }
                            }
                            val invite = (invitation as? Answer.Ok)?.fields?.get("invite")?.text()?.takeIf(String::isNotBlank)
                            if (invite != null) {
                                var showingInvite by remember(invite) { mutableStateOf(false) }
                                TextButton(onClick = { showingInvite = !showingInvite }) {
                                    Text(if (showingInvite) "Hide invitation text" else "Show invitation text")
                                }
                                if (showingInvite) {
                                    Text("Paste this into the pairing code field on the other device.")
                                    SelectionContainer { Text(invite) }
                                }
                            }
                        }
                        mode == "compare" -> Text("Open pairing on the other device. To pair another computer from here, choose Find computers.")
                        else -> LoadingStatus("Waiting for pairing status…")
                    }
                }
            }
            val comparisonState = (status as? Answer.Ok)?.fields?.get("state")?.text()
            if (mode == "compare" && comparisonState == "offering") {
                val computers = found.rows("computers")
                item {
                    TextButton(enabled = !busy && offerSession != null, onClick = discover@{
                        if (busy || mode != "compare") return@discover
                        val session = offerSession ?: return@discover
                        busy = true
                        findingComputers = true
                        found = null
                        scope.launch {
                            try {
                                val discovered = session.call { findComputers() }
                                if (mode == "compare" && offerSession === session) found = discovered
                            } finally {
                                findingComputers = false
                                busy = false
                            }
                        }
                    }) { Text(if (found == null) "Find computers" else "Search again") }
                    if (findingComputers) LoadingStatus("Looking for computers on this network…")
                    found?.let { AnswerMessage(it) }
                    if (found is Answer.Ok && computers.isEmpty()) {
                        Text("No computers are offering to pair. Open pairing on the other computer, then search again.")
                    }
                }
                items(computers) { computer ->
                    val address = computer["address"]?.text().orEmpty()
                    val name = computer["name"]?.text().orEmpty().ifBlank { "Computer" }
                    TextButton(enabled = !busy && offerSession != null && address.isNotBlank(), onClick = pick@{
                        if (busy || mode != "compare" || address.isBlank()) return@pick
                        val session = offerSession ?: return@pick
                        busy = true
                        result = null
                        pickingComputer = name
                        scope.launch {
                            try {
                                val picked = session.call { pickComputer(computer) }
                                if (mode == "compare" && offerSession === session) result = picked
                            } finally {
                                pickingComputer = null
                                busy = false
                            }
                        }
                    }) {
                        Column {
                            Text(name)
                            if (address.isNotBlank()) Text(address, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item {
            val enteredCode = code.trim()
            val numericCode = enteredCode.all { it in '0'..'9' || it.isWhitespace() }
            val pairingCode = if (numericCode) enteredCode.filterNot(Char::isWhitespace) else enteredCode
            val invalidLength = numericCode && pairingCode.isNotEmpty() && pairingCode.length != 6
            OutlinedTextField(
                code, { code = it }, label = { Text("Code from another device") },
                enabled = !submittingPairingCode,
                singleLine = true, modifier = Modifier.fillMaxWidth(), isError = invalidLength,
                supportingText = { Text("Enter six digits or paste the QR code text.") },
            )
            TextButton(enabled = canStartPairing && pairingCode.isNotEmpty() && !invalidLength,
                onClick = {
                    result = null
                    requestPairing(PairingRequest("typed", pairingCode))
                }) { Text("Pair using this code") }
            if (submittingPairingCode) LoadingStatus("Starting pairing…")
            codePairingRequest?.let { request ->
                when {
                    retryingPairingStatus -> LoadingStatus("Checking pairing status…")
                    pairingStatusUnavailable -> {
                        val error = pairingStatusError
                        if (error == null) Text("This pairing request is no longer in Activity.")
                        else AnswerMessage(error)
                        TextButton(onClick = {
                            if (!retryingPairingStatus) {
                                retryingPairingStatus = true
                                pairingStatusRetry++
                            }
                        }) { Text("Retry pairing status") }
                    }
                    pairingJobState == "running" -> LoadingStatus("Pairing with the device…")
                    pairingJobState == "done" || pairingJobState == "failed" -> Text(
                        pairingJob?.get("summary")?.text().orEmpty().ifBlank {
                            if (pairingJobState == "done") "Pairing completed." else "Pairing failed. Try again with a new code."
                        },
                        color = if (pairingJobState == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                    else -> AnswerMessage(request, "Pairing started. See Activity for progress.")
                }
                if (request is Answer.Ok) {
                    TextButton(enabled = !busy && mode.isEmpty(), onClick = onActivity) { Text("View pairing in Activity") }
                }
            }
            result?.let { AnswerMessage(it) }
            (result as? Answer.Ok)?.fields?.let { feedback ->
                if (feedback["job"] != null) Text("Pairing started. See Activity for progress.")
                feedback["paired"]?.text()?.let { Text("Paired with $it") }
            }
            if (devices == null && devicesError == null) LoadingStatus("Loading paired devices…")
            if (retryingDevices && (devices != null || devicesError != null)) LoadingStatus("Refreshing paired devices…")
            devicesError?.takeUnless { retryingDevices }?.let {
                if (devices != null) Text("Showing the last loaded paired devices.")
                AnswerMessage(it)
            }
            if (devices != null || devicesError != null) {
                TextButton(enabled = !busy && !retryingDevices, onClick = ::retryDevices) {
                    Text(if (devicesError == null) "Refresh paired devices" else "Retry loading devices")
                }
            }
        }
        val rows = devices.rows("devices").mapNotNull { device ->
            val id = device["id"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            id to device
        }.distinctBy { it.first }
        if (deviceListCurrent && rows.isEmpty()) item { Text("No devices are paired yet.") }
        items(rows, key = { "device:${it.first}" }) { (id, device) ->
            Column {
                Text(device["name"]?.text().orEmpty().ifBlank { "Paired device" }, style = MaterialTheme.typography.titleMedium)
                val kind = when (device["kind"]?.text()) {
                    "computer" -> "Computer"
                    "handheld" -> "Handheld"
                    else -> null
                }
                val lastAddress = device["last_address"]?.text()?.takeIf(String::isNotBlank)
                val detail = listOfNotNull(kind, lastAddress?.let { "Last address: $it" }).joinToString(" · ")
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall)
                val lastSeen = device["last_seen_local"]?.text()?.takeIf(String::isNotBlank)
                if (lastSeen != null) {
                    Text("Last seen: $lastSeen", style = MaterialTheme.typography.bodySmall)
                } else if (device["last_seen_ms"]?.text() == "0") {
                    Text("Not seen yet", style = MaterialTheme.typography.bodySmall)
                }
                val offers = device["offered"] as? JsonObject
                val sharesLibrary = offers?.get("library")?.text() == "true"
                val sharesSaves = offers?.get("saves")?.text() == "true"
                for ((key, label) in listOf("library" to "Share library", "saves" to "Share saves", "launch" to "Allow starting games here")) {
                    val on = (if (key == "launch") device[key] else offers?.get(key))?.text() == "true"
                    ToggleRow(label, on, enabled = !busy && sharingRefresh == null && deviceListCurrent, change = change@{
                        if (busy || sharingRefresh != null || !deviceListCurrent) return@change
                        busy = true
                        savingDevice = id
                        deviceChangeResult = null
                        scope.launch {
                            try {
                                val answer = connection.callForGeneration(backendGeneration) { if (key == "launch") setHandheldLaunch(id, !on) else setDeviceOffer(id, key, !on) }
                                deviceChangeResult = id to answer
                                if (answer is Answer.Ok) {
                                    sharingRefresh = ++deviceRefresh
                                }
                            } finally {
                                savingDevice = null
                                busy = false
                            }
                        }
                    })
                }
                if (!sharesLibrary || sharesSaves) {
                    Text(
                        if (sharesSaves) "Turning off library sharing also turns off save sharing."
                        else "Turning on save sharing also shares the library.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (savingDevice == id) LoadingStatus("Saving sharing settings…")
                deviceChangeResult?.takeIf { it.first == id }?.let { AnswerMessage(it.second, "Sharing settings saved.") }
                TextButton(enabled = !busy && deviceListCurrent, onClick = {
                    browsingDevice = id to device["name"]?.text().orEmpty().ifBlank { "Paired device" }
                }) { Text("Browse shared games…") }
                TextButton(enabled = !busy && deviceListCurrent, onClick = {
                    inspectingSync = id to device["name"]?.text().orEmpty().ifBlank { "Paired device" }
                }) { Text("What syncs…") }
                TextButton(enabled = !busy && deviceListCurrent, onClick = { forgetting = device }) { Text("Forget device") }
            }
        }
    }
    browsingDevice?.let { (id, name) ->
        DeviceLibraryDialog(connection, backendGeneration, id, name, onClose = { browsingDevice = null }, onActivity = onActivity)
    }
    inspectingSync?.let { (id, name) ->
        DeviceSyncDialog(connection, backendGeneration, id, name) { inspectingSync = null }
    }
    networkRequest?.let { request ->
        AlertDialog(
            onDismissRequest = { if (!busy) networkRequest = null },
            title = { Text("Pairing uses your network") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(PAIRING_NETWORK_EXPLANATION)
                if (busy) LoadingStatus("Saving pairing consent…")
                networkResult?.let { AnswerMessage(it) }
            } },
            dismissButton = { TextButton(enabled = !busy, onClick = { networkRequest = null }) { Text("Cancel") } },
            confirmButton = { TextButton(enabled = connected && !busy, onClick = {
                if (connected && !busy && networkRequest === request) {
                    busy = true
                    networkResult = null
                    scope.launch {
                        try {
                            val answer = connection.callForGeneration(backendGeneration) { markPairingNetworkExplained() }
                            if (answer is Answer.Ok) { networkRequest = null; startPairing(request) }
                            else networkResult = answer
                        } finally { busy = false }
                    }
                }
            }) { Text("Continue") } },
        )
    }
    forgetting?.let { device ->
        var forgetError by remember(device) { mutableStateOf<Answer?>(null) }
        val deviceId = device["id"]?.text().orEmpty()
        val isPaired = devices.rows("devices").any { it["id"]?.text() == deviceId }
        val name = device["name"]?.text().orEmpty().ifBlank { "This device" }
        AlertDialog(onDismissRequest = { if (!busy) forgetting = null }, title = { Text("Forget this device?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$name will need to pair again. Your game files stay where they are.")
                    if (busy) LoadingStatus("Forgetting device…")
                    if (retryingDevices) LoadingStatus("Refreshing paired devices…")
                    else if (devicesError != null) {
                        Text("Couldn’t refresh paired devices.")
                        TextButton(enabled = !busy, onClick = ::retryDevices) { Text("Retry loading devices") }
                    } else if (!isPaired) Text("This device is no longer paired.")
                    forgetError?.let { AnswerMessage(it) }
                }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { forgetting = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton(enabled = !busy && deviceListCurrent && isPaired, onClick = confirm@{
                    if (busy || !deviceListCurrent || !isPaired) return@confirm
                    busy = true
                    forgetError = null
                    scope.launch {
                        try {
                            val answer = connection.callForGeneration(backendGeneration) { forgetHandheld(deviceId) }
                            if (answer is Answer.Ok) {
                                forgetting = null
                                deviceRefresh++
                            } else {
                                forgetError = answer
                            }
                        } finally { busy = false }
                    }
                }) { Text("Forget") }
            })
    }
}

@Composable
internal fun SaveBackupsPage(
    connection: PythiaConnection,
    backendGeneration: Long,
    initialQuery: String = "",
    gameKeys: Set<String> = emptySet(),
    gameId: String? = null,
    onBack: (() -> Unit)? = null,
    onShowAll: (() -> Unit)? = null,
) {
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var currentGameKeys by remember(connection, gameId, gameKeys) { mutableStateOf(gameKeys) }
    var gameLookupError by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    var answer by remember(connection) { mutableStateOf<Answer?>(null) }
    var refreshError by remember(connection) { mutableStateOf<Answer?>(null) }
    var result by remember { mutableStateOf<Answer?>(null) }
    var restoring by remember { mutableStateOf<JsonObject?>(null) }
    var inspectingLocations by remember(gameId) { mutableStateOf(false) }
    var working by remember { mutableStateOf<String?>(null) }
    val busy = working != null
    val scope = rememberCoroutineScope()
    suspend fun refreshBackups() {
        if (gameId != null) {
            when (val detail = connection.gameDetail(gameId, backendGeneration)) {
                is TypedAnswer.Ok -> {
                    currentGameKeys = detail.value.saveKeys.orEmpty().toSet()
                    gameLookupError = null
                }
                is TypedAnswer.Other -> gameLookupError = detail.answer
            }
        }
        val snapshot = connection.callForGeneration(backendGeneration) { getSaveBackups() }
        if (snapshot is Answer.Ok) answer = snapshot
        refreshError = snapshot.takeUnless { it is Answer.Ok }
    }
    LaunchedEffect(connection) { refreshBackups() }
    val backups = answer.rows("backups")
    val canUseBackupList = refreshError == null && gameLookupError == null
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            onBack?.let { TextButton(onClick = it) { Text("Back to game") } }
            onShowAll?.let { showAll ->
                TextButton(enabled = !busy, onClick = { if (working == null) showAll() }) { Text("Show all backups") }
            }
            Text("Save backups", style = MaterialTheme.typography.titleLarge)
            Text("If saves conflict during sync, choose which device’s saves to keep. Restoring a backup is a separate action.")
            if (gameId == null) {
                OutlinedTextField(query, { query = it }, label = { Text("Find backups by game") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            } else {
                Text(initialQuery, style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { inspectingLocations = true }) { Text("Find local save files…") }
            }
        }
        item {
            Button(enabled = !busy && gameLookupError == null && (answer != null || refreshError != null), onClick = backUp@{
                if (working != null) return@backUp
                working = "Backing up saves…"
                scope.launch {
                    try {
                        result = null
                        result = connection.callForGeneration(backendGeneration) { if (gameId == null) backUpSavesNow() else backUpGameSaves(gameId) }
                        refreshBackups()
                    } finally { working = null }
                }
            }) { Text(if (gameId != null) "Back up this game" else "Back up saves now") }
            TextButton(enabled = !busy && (answer != null || refreshError != null), onClick = refresh@{
                if (working != null) return@refresh
                working = "Refreshing save backups…"
                scope.launch {
                    try { refreshBackups() }
                    finally { working = null }
                }
            }) { Text("Refresh") }
            working?.let { LoadingStatus(it) }
            if (answer == null && refreshError == null) LoadingStatus("Loading save backups…")
            gameLookupError?.let {
                Text("Couldn’t check which backups belong to this game. The list uses its last known details.")
                AnswerMessage(it)
            }
            refreshError?.let { error ->
                if (answer != null) Text("Refresh failed. Showing the previous list.")
                AnswerMessage(error)
            }
            result?.let { AnswerMessage(it) }
            (result as? Answer.Ok)?.let { completed ->
                val feedback = completed.fields
                val failures = (feedback["failures"] as? JsonArray).orEmpty()
                if (failures.isNotEmpty()) Text("Some saves could not be backed up.", color = MaterialTheme.colorScheme.error)
                val backedUp = feedback["backed_up"]?.text()
                backedUp?.let { Text("$it games backed up") }
                feedback["files"]?.text()?.let { count ->
                    AnswerMessage(completed, when {
                        backedUp != null -> "$count save files backed up."
                        count == "0" -> "No save files were put back."
                        count == "1" -> "Restored 1 save file."
                        else -> "Restored $count save files."
                    })
                }
                feedback["no_saves"]?.text()?.toIntOrNull()?.takeIf { it > 0 }?.let { count ->
                    Text(if (gameId != null) "No local saves were found for this game." else "$count entries had no local saves.")
                }
                feedback["unknown"]?.text()?.toIntOrNull()?.takeIf { it > 0 }?.let { count ->
                    Text(if (gameId != null) "Pythia couldn’t locate some or all of this game’s saves." else "Save locations are unknown for $count entries.")
                }
                failures.forEach { failure ->
                    val row = failure as? JsonObject ?: return@forEach
                    Text("${row["title"]?.text().orEmpty()}: ${row["message"]?.text().orEmpty()}", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        val visibleBackups = if (gameId == null) {
            backups.filter { it["game"]?.text().orEmpty().contains(query.trim(), ignoreCase = true) }
        } else {
            backups.filter { it["key"]?.text().orEmpty() in currentGameKeys }
        }
        if (answer is Answer.Ok && canUseBackupList && visibleBackups.isEmpty()) item {
            Text(when {
                gameId != null -> "No save backups for this game."
                backups.isEmpty() -> "No kept save copies yet."
                else -> "No save backups match your search."
            })
            if (gameId == null && backups.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("Clear search") }
        }
        val pathCounts = visibleBackups.groupingBy { it["path"]?.text().orEmpty() }.eachCount()
        itemsIndexed(visibleBackups, key = { index, copy ->
            val path = copy["path"]?.text().orEmpty()
            if (path.isNotBlank() && pathCounts[path] == 1) "backup:$path" else "backup-row:$index"
        }) { _, copy ->
            Column {
                Text(copy["game"]?.text() ?: "Game saves", style = MaterialTheme.typography.titleMedium)
                Text(listOf("system", "last_snapshot", "state", "size").mapNotNull { copy[it]?.text()?.takeIf(String::isNotBlank) }.joinToString(" · "))
                val canRestore = copy["key"]?.text().orEmpty().isNotBlank() && copy["path"]?.text().orEmpty().isNotBlank()
                TextButton(enabled = !busy && canUseBackupList && canRestore, onClick = { restoring = copy }) { Text("Restore this copy") }
                if (!canRestore) Text("This copy has no game or file location recorded.")
            }
        }
    }
    if (gameId != null && inspectingLocations) {
        SaveLocationsDialog(connection, gameId) { inspectingLocations = false }
    }
    restoring?.let { copy ->
        var restoreResult by remember(copy) { mutableStateOf<Answer?>(null) }
        val completed = restoreResult as? Answer.Ok
        val files = completed?.fields?.get("files")?.text()?.toIntOrNull()
        val restoreTitle = when {
            completed == null -> "Restore this save copy?"
            files != null && files > 0 -> "Saves restored"
            else -> "Restore finished"
        }
        val copyKey = copy["key"]?.text().orEmpty()
        val copyPath = copy["path"]?.text().orEmpty()
        val copyCurrent = canUseBackupList && (gameId == null || copyKey in currentGameKeys) && backups.any {
            it["key"]?.text() == copyKey && it["path"]?.text() == copyPath
        }
        AlertDialog(onDismissRequest = { if (!busy) restoring = null }, title = { Text(restoreTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (completed == null) Text("This replaces the current saves for ${copy["game"]?.text() ?: "this game"}. Pythia keeps the current saves as another copy first.")
                    if (completed == null && !busy && !copyCurrent) {
                        Text(if (!canUseBackupList) "Close this dialog and refresh the backups before restoring."
                            else "This copy is no longer listed here.")
                    }
                    val copyDetails = listOf("system", "last_snapshot", "size")
                        .mapNotNull { copy[it]?.text()?.takeIf(String::isNotBlank) }.joinToString(" · ")
                    if (copyDetails.isNotEmpty()) Text(copyDetails)
                    working?.let { LoadingStatus(it) }
                    restoreResult?.let {
                        val message = when (files) {
                            0 -> "No save files were restored."
                            1 -> "Restored 1 save file."
                            null -> "Pythia did not report how many files were restored."
                            else -> "Restored $files save files."
                        }
                        AnswerMessage(it, message)
                    }
                }
            },
            dismissButton = { if (completed == null) TextButton(enabled = !busy, onClick = { restoring = null }) { Text("Cancel") } },
            confirmButton = { TextButton(enabled = !busy && (completed != null || copyCurrent), onClick = confirm@{
                if (working != null || restoring !== copy) return@confirm
                if (completed != null) {
                    restoring = null
                    return@confirm
                }
                if (!copyCurrent) return@confirm
                restoreResult = null
                working = "Restoring saves…"
                scope.launch {
                    try {
                        restoreResult = connection.callForGeneration(backendGeneration) { restoreSaveCopy(copyKey, copyPath, copy["title"]?.text().orEmpty()) }
                        refreshBackups()
                    } finally { working = null }
                }
            }) { Text(if (completed != null) "Done" else "Restore") } })
    }
}
