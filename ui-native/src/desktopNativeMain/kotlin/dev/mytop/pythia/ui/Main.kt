package dev.mytop.pythia.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.ValueFormat
import dev.droidtop.lib.ui.tokens.ThemePalette
import dev.droidtop.lib.ui.tokens.defaultGamingPalette
import dev.droidtop.shell.gamepad.DroidtopTypography
import dev.droidtop.shell.gamepad.GamingModeTheme
import dev.droidtop.shell.gamepad.GamingMode
import dev.droidtop.shell.gamepad.GamingModeWindow
import dev.droidtop.shell.gamepad.ShellWindow
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.mytop.pythia.ui.backend.GetGamesResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.system.exitProcess

private data class LoadedGamingTheme(val path: String, val ratio: Float?, val appearance: PythiaThemeAppearance)

/**
 * Pythia's native front end, a skeleton that proves the path: the window connects to the running Pythia's backend
 * channel, asks `hello` and `get_system_info`, and lists what the backend pushes. `--probe` does the same without a
 * window, prints the answers and exits (0 when both are ok); the integration job runs it against the real Backend.
 */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "--probe-theme") {
        exitProcess(args.getOrNull(1)?.let { probeGamingTheme(it, expectAssets = "--expect-assets" in args) } ?: 2)
    }
    if (args.firstOrNull() == "--probe-launch") {
        val gameId = args.getOrNull(1)?.takeIf { it.isNotBlank() && !it.startsWith("-") }
        val steam = args.size == 3 && args[2] == "--steam"
        if (gameId == null || (args.size != 2 && !steam)) {
            println("Usage: pythia-ui --probe-launch <game-id> [--steam]")
            exitProcess(2)
        }
        exitProcess(probeLaunch(gameId, steam = steam))
    }
    if ("--probe" in args) exitProcess(probe())
    if ("--watch" in args) exitProcess(watch())
    val themeOption = args.indexOf("--theme-file")
    val initialThemeFile = if (themeOption >= 0) {
        args.getOrNull(themeOption + 1)
    } else {
        environmentVariable("PYTHIA_GAMING_THEME")?.takeIf(String::isNotBlank)
    }
    val bundledThemeFile = environmentVariable("PYTHIA_BUNDLED_GAMING_THEME")?.takeIf(String::isNotBlank)
    val portraitThemeFile = environmentVariable("PYTHIA_BUNDLED_PORTRAIT_THEME")?.takeIf(String::isNotBlank)
    val keyboardSmoke = "--smoke-keyboard" in args
    val smoke = "--smoke" in args || keyboardSmoke
    var smokePassed = false
    application {
        val scope = rememberCoroutineScope()
        var smokeLibraryReady by remember { mutableStateOf(false) }
        var smokeDownloadsReady by remember { mutableStateOf(false) }
        var smokeQuickGameStopNavigationReady by remember { mutableStateOf(false) }
        var smokeQuickRunningGameReady by remember { mutableStateOf(false) }
        var smokeGameReturnFocusRestored by remember { mutableStateOf(false) }
        var smokeGameLaunchObserved by remember { mutableStateOf(false) }
        var smokeGameVersionsReady by remember { mutableStateOf(false) }
        var smokeFilterFocusRestored by remember { mutableStateOf(false) }
        var smokeFiltersReady by remember { mutableStateOf(false) }
        var smokeThemeReady by remember { mutableStateOf(bundledThemeFile == null && portraitThemeFile == null) }
        val connection = remember { PythiaConnection(scope) }
        LaunchedEffect(connection) { connection.start() }
        if (smoke) {
            // CI: once the window has what a person would see (both answers and an event), say so, hold the window
            // a few seconds for the screenshot, and leave.
            LaunchedEffect(connection) {
                val seen = withTimeoutOrNull(120_000) {
                    combine(connection.state, connection.events, snapshotFlow { smokeThemeReady }) { state, events, themeReady ->
                        state is PythiaState.Ready && state.games is TypedAnswer.Ok && events.isNotEmpty() && themeReady
                    }.first { it }
                }
                if (seen == null) {
                    uiLog("smoke: timed out")
                } else {
                    uiLog("smoke: ready")
                    val navigationReached = withTimeoutOrNull(if (keyboardSmoke) 60_000 else 30_000) {
                        snapshotFlow {
                            smokeLibraryReady && (!keyboardSmoke || smokeDownloadsReady && smokeFiltersReady && smokeFilterFocusRestored && smokeGameVersionsReady && smokeGameLaunchObserved && smokeGameReturnFocusRestored && smokeQuickRunningGameReady && smokeQuickGameStopNavigationReady)
                        }.first { it }
                    } == true
                    if (navigationReached) {
                        delay(3_000)
                        uiLog("smoke: ok")
                        smokePassed = true
                    } else {
                        val expected = if (keyboardSmoke) "Library, Quick Menu Downloads, and Library filter focus restoration, game Versions, a backend-confirmed launch, focus restored to the game, and Quick Menu navigation after quitting" else "Library"
                        uiLog("smoke: timed out waiting for $expected")
                    }
                }
                exitApplication()
            }
        }
        val windowTitle = "Pythia"
        val revisions by connection.viewRevisions.collectAsState()
        Window(
            onCloseRequest = ::exitApplication,
            title = windowTitle,
            state = rememberWindowState(size = DpSize(760.dp, 640.dp)),
        ) {
            val activation = revisions["frontendActivationRequested"]
            LaunchedEffect(activation) {
                if (activation != null) raisePythiaWindow(windowTitle)
            }
            val diagnostics = "--diagnostics" in args
            val lightAppearance = !diagnostics && !isSystemInDarkTheme()
            if (diagnostics) {
                GamingModeTheme(defaultGamingPalette(lightAppearance)) { PythiaScreen(connection) }
            } else {
                var controllerLabels by remember { mutableStateOf<Map<GamepadAction, String>?>(null) }
                PythiaController { controllerLabels = it }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val ratio = (maxWidth.value / maxHeight.value).takeIf { it.isFinite() && it > 0f }
                    var themeFile by remember { mutableStateOf(initialThemeFile) }
                    var loadedTheme by remember { mutableStateOf<LoadedGamingTheme?>(null) }
                    suspend fun readTheme(path: String): PythiaThemeAppearance? = withContext(blockingDispatcher) {
                        runCatching { loadPythiaThemeAppearance(path, ratio) }
                            .onFailure { uiLog("theme: ${it.message}") }
                            .getOrNull()?.takeIf { it.views.isNotEmpty() }
                    }
                    var themeChanged by remember { mutableStateOf(false) }
                    LaunchedEffect(connection) {
                        if (initialThemeFile == null) {
                            connection.state.first { it is PythiaState.Ready }
                            val config = connection.call { getUiConfig() } as? Answer.Ok
                            if (!themeChanged) {
                                themeFile = config?.fields?.get("gaming_theme_file")?.text()
                                    ?.takeIf(String::isNotBlank)
                            }
                        }
                    }
                    val bundledDefault = if (maxHeight > maxWidth) {
                        portraitThemeFile ?: bundledThemeFile
                    } else {
                        bundledThemeFile ?: portraitThemeFile
                    }
                    val effectiveThemeFile = themeFile ?: bundledDefault
                    LaunchedEffect(effectiveThemeFile, bundledDefault, ratio) {
                        val path = effectiveThemeFile
                        if (path == null) {
                            loadedTheme = null
                        } else if (loadedTheme?.path != path || loadedTheme?.ratio != ratio) {
                            val appearance = readTheme(path)
                            if (appearance != null) {
                                loadedTheme = LoadedGamingTheme(path, ratio, appearance)
                            } else if (bundledDefault != null && bundledDefault != path &&
                                (loadedTheme?.path != bundledDefault || loadedTheme?.ratio != ratio)
                            ) {
                                readTheme(bundledDefault)?.let {
                                    loadedTheme = LoadedGamingTheme(bundledDefault, ratio, it)
                                }
                            }
                        }
                    }
                    val activeTheme = loadedTheme?.takeIf { effectiveThemeFile != null }
                    val theme = activeTheme?.appearance
                    if (smoke && bundledDefault != null) {
                        LaunchedEffect(activeTheme, bundledDefault) {
                            if (activeTheme?.path == bundledDefault &&
                                theme?.views?.keys?.containsAll(listOf("system", "gamelist")) == true
                            ) {
                                uiLog("ui: loaded bundled Gaming Mode theme")
                                smokeThemeReady = true
                            }
                        }
                    }
                    val palette = remember(theme, lightAppearance) {
                        theme?.palette?.takeIf { it.declared } ?: defaultGamingPalette(lightAppearance)
                    }
                    val geometry = ShellWindow(maxWidth.value.toInt(), maxHeight.value.toInt(), padPresent = controllerLabels != null)
                    CompositionLocalProvider(
                        LocalPythiaControllerLabels provides controllerLabels,
                    ) {
                        GamingMode(
                            theme = { body ->
                                GamingModeTheme(
                                    palette,
                                    texture = theme?.texture,
                                    typography = theme?.typography ?: DroidtopTypography,
                                    content = body,
                                )
                            },
                            window = {
                                GamingModeWindow(
                                    geometry = geometry,
                                    recoveryEnabled = LocalWindowInfo.current.isWindowFocused,
                                    hintLabels = pythiaHintLabels(),
                                    keyAction = { event -> event.gamingAction() },
                                )
                            },
                        ) {
                            LibraryScreen(
                                connection,
                                startInDiagnostics = "--error-console" in args,
                                startInLibrary = smoke && !keyboardSmoke,
                                onLibraryRendered = { smokeLibraryReady = true },
                                onQuickDownloadsRendered = if (keyboardSmoke) ({ smokeDownloadsReady = true }) else null,
                                onLibraryFiltersRendered = if (keyboardSmoke) ({ smokeFiltersReady = true }) else null,
                                onLibraryFilterFocusRestored = if (keyboardSmoke) ({ smokeFilterFocusRestored = true }) else null,
                                onGameVersionsRendered = if (keyboardSmoke) ({ smokeGameVersionsReady = true }) else null,
                                onGameLaunchObserved = if (keyboardSmoke) ({ smokeGameLaunchObserved = true }) else null,
                                onGameReturnFocusRestored = if (keyboardSmoke) ({ smokeGameReturnFocusRestored = true }) else null,
                                onQuickRunningGameRendered = if (keyboardSmoke) ({ smokeQuickRunningGameReady = true }) else null,
                                onQuickGameStopped = if (keyboardSmoke) ({ smokeQuickGameStopNavigationReady = true }) else null,
                                themeBackdrops = theme?.backdrops.orEmpty(),
                                themeViews = theme?.views.orEmpty(),
                                themeTransitions = theme?.transitions.orEmpty(),
                                themeSource = activeTheme?.let {
                                    PythiaThemeSource(it.path, it.ratio)
                                },
                                selectedThemeFile = themeFile,
                                selectThemeFile = { path ->
                                    val appearance = path?.let { readTheme(it) }
                                    if (path != null && appearance == null) {
                                        Answer.Error("Couldn't read an ES-DE theme from that file.")
                                    } else {
                                        val result = connection.call { setGamingThemeFile(path.orEmpty()) }
                                        if (result is Answer.Ok) {
                                            themeChanged = true
                                            if (path != null && appearance != null) {
                                                loadedTheme = LoadedGamingTheme(path, ratio, appearance)
                                            }
                                            themeFile = path
                                        }
                                        result
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    if (smoke && !smokePassed) exitProcess(1)
}

@Composable
private fun PythiaScreen(connection: PythiaConnection) {
    val state by connection.state.collectAsState()
    val events by connection.events.collectAsState()
    // The window's own log, which CI reads: what has been composed on screen so far.
    LaunchedEffect(events.size) {
        if (events.isNotEmpty()) uiLog("ui: rendered events=${events.size} newest=${events.first().name}")
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Pythia", style = MaterialTheme.typography.headlineMedium)
        when (val s = state) {
            is PythiaState.Connecting -> Text("Connecting to Pythia...")
            is PythiaState.Unavailable -> {
                LaunchedEffect(s.reason) { uiLog("ui: rendered unavailable: ${s.reason}") }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(ThemePalette.DEFAULT.dangerPlate)),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Pythia is not available", style = MaterialTheme.typography.titleMedium)
                        Text(s.reason)
                        Button(onClick = { connection.retryNow() }) { Text("Try again") }
                    }
                }
            }
            is PythiaState.Ready -> {
                AnswerCard("hello", s.hello)
                val info = s.systemInfo
                if (info == null) Text("Asking for the system info...") else AnswerCard("get_system_info", info)
                s.games?.let { GamesCard(it) }
            }
        }
        Text(
            "Events (${ValueFormat.count(events.size.toLong())})",
            style = MaterialTheme.typography.titleMedium,
        )
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
            items(events, key = { it.number }) { e ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("#${e.number}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(e.name, color = MaterialTheme.colorScheme.primary)
                    Text(e.args, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

/** The typed `get_games`: how many games Pythia has, read as the schema's `GetGamesResult`, or why it could not be read. */
@Composable
private fun GamesCard(games: TypedAnswer<GetGamesResult>) {
    val line = games.summary { "${ValueFormat.count(it.games.size.toLong())} games, version ${it.version}" }
    LaunchedEffect(line) { uiLog("ui: rendered get_games typed $line") }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("get_games", style = MaterialTheme.typography.titleMedium)
            Text(line, color = if (games is TypedAnswer.Ok<*>) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
        }
    }
}

/** One answer of the backend, as it came: its status and its fields, or the reason it is not ok. */
@Composable
private fun AnswerCard(title: String, answer: Answer) {
    LaunchedEffect(answer) { uiLog("ui: rendered $title status=${if (answer is Answer.Ok) "ok" else "not ok"}") }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            when (answer) {
                is Answer.Ok -> fieldRows(answer.fields)
                is Answer.Unavailable -> Text("Unavailable: ${answer.message}", color = MaterialTheme.colorScheme.error)
                is Answer.Error -> Text("Error: ${answer.message}", color = MaterialTheme.colorScheme.error)
                is Answer.Pending -> Text("Pending")
            }
        }
    }
}

@Composable
private fun fieldRows(fields: JsonObject) {
    for ((name, value) in fields) {
        val text = (value as? JsonPrimitive)?.content ?: value.toString()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text)
        }
    }
}
