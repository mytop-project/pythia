package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import dev.droidtop.shell.gamepad.theme.UiSound
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.ActionRow
import dev.droidtop.shell.gamepad.GamingActionSheet
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.GamingMediaViewer
import dev.droidtop.shell.gamepad.LocalShellWindow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
internal fun GameScreenshotsDialog(connection: PythiaConnection, gameId: String, onClose: () -> Unit) {
    var gallery by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    var retry by remember(connection, gameId) { mutableIntStateOf(0) }
    LaunchedEffect(connection, gameId, retry) {
        gallery = connection.call { getGameArtList(gameId).asAnswer() }
    }
    fun refreshGallery() {
        gallery = null
        retry++
    }
    val loaded = gallery
    val screenshots = (loaded as? Answer.Ok)?.rows("screenshots")?.mapNotNull { row ->
        val index = row["index"]?.text()?.toLongOrNull() ?: return@mapNotNull null
        index to row["uri"]?.text()?.takeIf(String::isNotBlank)
    }
    val cue = LocalPythiaThemeCue.current
    PythiaGamingDialog(onDismissRequest = onClose) {
        key(connection, gameId) {
            GamingMediaViewer(
                title = "Screenshots",
                images = screenshots,
                imageKey = { (index, uri) -> uri ?: index },
                imageLabel = { "Screenshot" },
                onClose = onClose,
                onMove = { cue(UiSound.MOVE) },
                onRefresh = if (loaded == null) null else ::refreshGallery,
                unavailable = {
                    when {
                        loaded == null -> LoadingStatus("Finding screenshots…")
                        screenshots.isNullOrEmpty() && loaded is Answer.Ok ->
                            Text("No screenshots are available on this computer.", color = MenuTokens.OnSurface)
                        else -> AnswerMessage(loaded)
                    }
                },
            ) { (index, uri), label, modifier ->
                GameCover(
                    connection, gameId, role = "screenshot:$index", imageLabel = label,
                    imageModifier = modifier, expectedUri = uri, onGalleryChanged = ::refreshGallery,
                )
            }
        }
    }
}

@Composable
internal fun EngineCompatibilityDialog(
    connection: PythiaConnection,
    gameId: String,
    onActivity: () -> Unit,
    onClose: () -> Unit,
) {
    var report by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    var retry by remember(connection, gameId) { mutableIntStateOf(0) }
    var target by remember(connection, gameId) { mutableStateOf<Pair<String, String>?>(null) }
    var starting by remember(connection, gameId) { mutableStateOf(false) }
    var failure by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, gameId, retry) {
        connection.viewRevisions
            .map { it["platformEnableComplete"] }
            .distinctUntilChanged()
            .conflate()
            .collect { report = connection.call { getPlatformStatus(gameId) } }
    }
    val preparation = target
    if (preparation != null) {
        val (platformToPrepare, path) = preparation
        PythiaConfirmationDialog(
            question = "Add $platformToPrepare support?",
            action = "Add support",
            detail = buildString {
                append("The engine plugin adds runtime files to the game folder.")
                if (path.isNotBlank()) append('\n').append(path)
            },
            busy = starting,
            onCancel = {
                target = null
                failure = null
            },
            feedback = {
                if (starting) LoadingStatus("Starting preparation…")
                failure?.let {
                    AnswerMessage(it)
                    TextButton(onClick = {
                        onClose()
                        onActivity()
                    }) { Text("View Activity") }
                }
            },
            onConfirm = prepare@{
                if (starting) return@prepare
                starting = true
                failure = null
                scope.launch {
                    try {
                        val response = connection.call {
                            enablePlatform(gameId, platformToPrepare, expectedPath = path)
                        }
                        if (response is Answer.Ok) {
                            onClose()
                            onActivity()
                        } else failure = response
                    } finally { starting = false }
                }
            },
        )
        return
    }
    val loaded = report
    val fields = (loaded as? Answer.Ok)?.fields
    val engine = fields?.get("engine")?.text()
    val platforms = fields?.get("platforms") as? JsonObject
    val path = fields?.get("path")?.text().orEmpty()
    val dismiss: () -> Unit = { if (!starting) onClose() }
    val actions = buildList {
        add(ActionRow("Close", onSelect = if (starting) null else dismiss))
        if (loaded != null && loaded !is Answer.Ok) {
            add(ActionRow("Try again", onSelect = { report = null; retry++ }))
        }
        if (engine.isNullOrBlank() && path.isNotBlank()) {
            add(ActionRow("Rescan game folder", onSelect = if (starting) null else (rescan@{
                if (starting) return@rescan
                starting = true
                failure = null
                scope.launch {
                    try {
                        val response = connection.call { startOnboard(path) }
                        if (response is Answer.Ok) {
                            onClose()
                            onActivity()
                        } else failure = response
                    } finally { starting = false }
                }
            })))
        }
        platforms?.entries?.forEach { (platform, entry) ->
            val status = entry as? JsonObject ?: return@forEach
            val requirements = (status["requires"] as? JsonArray).orEmpty().map { it.text() }.filter { it.isNotBlank() }
            val supported = status["supported"]?.text() == "true"
            val detail = when {
                supported && status["native"]?.text() == "true" -> "Runs natively"
                supported -> "Supported"
                requirements.isNotEmpty() -> requirements.joinToString(", ")
                else -> "Unavailable for this install"
            }
            val canPrepare = !supported && status["fixable"]?.text() == "true" && path.isNotBlank()
            add(ActionRow(
                title = if (canPrepare) "Add $platform support…" else platform,
                detail = detail,
                onSelect = if (canPrepare && !starting) ({
                    failure = null
                    target = platform to path
                }) else null,
            ))
        }
    }
    val window = LocalShellWindow.current
    PythiaGamingDialog(onDismissRequest = dismiss) {
        GamingActionSheet(
            title = "Engine compatibility",
            actions = actions,
            onDismiss = dismiss,
            modifier = Modifier.width(window.panelWidth(460.dp)),
            summary = {
                when (loaded) {
                    null -> LoadingStatus("Checking engine compatibility…")
                    is Answer.Ok -> Text(when {
                        loaded.fields["installed"]?.text() == "false" -> "This game has no install on this computer."
                        engine.isNullOrBlank() -> "No engine plugin matched this install."
                        platforms.isNullOrEmpty() -> "$engine does not provide a platform report."
                        else -> engine
                    })
                    else -> AnswerMessage(loaded)
                }
                if (starting) LoadingStatus("Starting rescan…")
                failure?.let { AnswerMessage(it) }
            },
        )
    }
}

@Composable
internal fun GameManagerDialog(connection: PythiaConnection, gameId: String, onClose: () -> Unit) {
    var lookup by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    var retry by remember(connection, gameId) { mutableIntStateOf(0) }
    var opening by remember(connection, gameId) { mutableStateOf(false) }
    var outcome by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(connection, gameId, retry) {
        lookup = connection.call { findManagerForGame(gameId) }
    }
    val managers = lookup.rows("managers").filter { !it["manager_id"]?.text().isNullOrBlank() }
        .distinctBy { it["manager_id"]?.text() }
    val dismiss: () -> Unit = { if (!opening) onClose() }
    val actions = buildList {
        add(ActionRow("Close", onSelect = if (opening) null else dismiss))
        if (lookup != null && lookup !is Answer.Ok) {
            add(ActionRow("Try again", onSelect = { lookup = null; retry++ }))
        }
        managers.forEach { manager ->
            val managerId = manager.getValue("manager_id").text() ?: return@forEach
            val name = manager["manager_name"]?.text().orEmpty().ifBlank { managerId }
            val available = manager["available"]?.text() == "true"
            val open: (() -> Unit)? = if (available && !opening && outcome !is Answer.Ok) ({
                if (!opening && outcome !is Answer.Ok) {
                    opening = true
                    outcome = null
                    scope.launch {
                        try {
                            outcome = connection.call { openInManager(gameId, managerId) }
                        } finally { opening = false }
                    }
                }
            }) else null
            add(ActionRow(if (available) "Open $name" else "$name unavailable", onSelect = open))
        }
    }
    val window = LocalShellWindow.current
    PythiaGamingDialog(onDismissRequest = dismiss) {
        GamingActionSheet(
            title = "Open in game manager",
            actions = actions,
            onDismiss = dismiss,
            modifier = Modifier.width(window.panelWidth(460.dp)),
            summary = {
                when (val loaded = lookup) {
                    null -> LoadingStatus("Finding game managers…")
                    is Answer.Ok -> Text(if (managers.isEmpty()) {
                        "No game manager was found for this game."
                    } else {
                        "Choose a game manager to open it in a separate application."
                    })
                    else -> AnswerMessage(loaded)
                }
                if (opening) LoadingStatus("Requesting game manager…")
                outcome?.let { AnswerMessage(it, "Game manager launch requested.") }
            },
        )
    }
}
