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
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import dev.droidtop.library.theme.GamingBundledThemes
import dev.droidtop.library.theme.gamingThemeDisplayName
import dev.droidtop.shell.gamepad.GamingModeWindow
import dev.droidtop.shell.gamepad.GamingSection
import dev.droidtop.shell.gamepad.ShellWindow
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.host.GamingTraceEvent
import dev.mytop.pythia.ui.backend.GetGamesResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.system.exitProcess

internal enum class GamingSmokeStep {
    LIBRARY, HOME_SEARCH_RESULT, HOME_SEARCH_CURSOR_RETURN, HOME_SEARCH_RESULT_FOCUS, SYSTEM_FOCUS, THEMED_GAME_FOCUS, QUICK_DOWNLOADS, FILTERS, FILTER_FOCUS, VERSIONS,
    QUICK_DOWNLOADS_FOCUS, OPTIONS_PRIMARY, LAUNCH, LAUNCH_FOCUS, RUNNING_QUIT_CANCELLED, GAME_FOCUS, RUNNING_GAME, AFTER_QUIT, QUICK_SYSTEM_ACTIVITY, ACTIVITY_BACK_LIBRARY, LIBRARY_BACK_HOME, DETAIL_QUICK_MENU, DETAIL_MAIN_MENU,
    EMPTY_IMPORT_RETURN,
}

internal class GamingSmoke(val keyboard: Boolean, val emptyImport: Boolean = false) {
    private val expected = when {
        emptyImport -> setOf(GamingSmokeStep.EMPTY_IMPORT_RETURN)
        keyboard -> GamingSmokeStep.entries.toSet() - GamingSmokeStep.EMPTY_IMPORT_RETURN
        else -> setOf(GamingSmokeStep.LIBRARY)
    }
    private var reached by mutableStateOf(emptySet<GamingSmokeStep>())
    val pending: Set<GamingSmokeStep> get() = expected - reached

    fun report(step: GamingSmokeStep) {
        reached = reached + step
    }
}

/** The keyboard smoke's lines and steps for what the shared game page tells its host (`GamingHost.trace`). */
internal fun GamingSmoke.traceGamePage(event: GamingTraceEvent) {
    val id = event.gameId
    when (event) {
        is GamingTraceEvent.PageTab -> {
            uiLog("ui: rendered game detail id=$id tab=${event.tab}")
            if (event.tab == "VERSIONS") report(GamingSmokeStep.VERSIONS)
        }
        is GamingTraceEvent.PrimaryFocused -> if (event.running) {
            uiLog("ui: retained game detail Play focus while running id=$id")
            report(GamingSmokeStep.LAUNCH_FOCUS)
        } else {
            uiLog("ui: focused game detail Play id=$id")
        }
        is GamingTraceEvent.OptionsOpened -> uiLog("ui: game options ready id=$id")
        is GamingTraceEvent.OptionsPrimary -> {
            uiLog("ui: activated game options primary action id=$id")
            report(GamingSmokeStep.OPTIONS_PRIMARY)
        }
        is GamingTraceEvent.LaunchFailed -> uiLog("ui: launch failure ready id=$id message=${event.message}")
        is GamingTraceEvent.QuitAsked -> uiLog("ui: game detail quit confirmation id=$id")
        is GamingTraceEvent.QuitCancelled -> {
            uiLog("ui: cancelled game detail quit id=$id")
            report(GamingSmokeStep.RUNNING_QUIT_CANCELLED)
        }
    }
}

private const val BUNDLED_THEME_PREFIX = "bundled:"

private data class LoadedGamingTheme(
    val path: String,
    val ratio: Float?,
    val appearance: PythiaThemeAppearance,
    val light: Boolean? = null,
)

/**
 * Pythia's native front end, a skeleton that proves the path: the window connects to the running Pythia's backend
 * channel, asks `hello` and `get_system_info`, and lists what the backend pushes. `--probe` does the same without a
 * window, prints the answers and exits (0 when both are ok); the integration job runs it against the real Backend.
 */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "--probe-theme") {
        val path = args.getOrNull(1) ?: exitProcess(2)
        if ("--expect-assets" !in args) exitProcess(probeGamingTheme(path))
        var result = 1
        application {
            Window(onCloseRequest = ::exitApplication, title = "Pythia theme probe") {
                LaunchedEffect(path) {
                    result = probeGamingTheme(path, expectAssets = true)
                    exitApplication()
                }
            }
        }
        exitProcess(result)
    }
    if (args.firstOrNull() == "--probe-launch") {
        val gameId = args.getOrNull(1)?.takeIf { it.isNotBlank() && !it.startsWith("-") }
        val option = args.getOrNull(2)
        if (gameId == null || args.size > 3 || option !in setOf(null, "--steam", "--steam-until-exit")) {
            println("Usage: pythia-ui --probe-launch <game-id> [--steam | --steam-until-exit]")
            exitProcess(2)
        }
        exitProcess(probeLaunch(gameId, steam = option != null, waitForSteamExit = option == "--steam-until-exit"))
    }
    if ("--probe" in args) exitProcess(probe())
    if ("--watch" in args) exitProcess(watch())
    val themeOption = args.indexOf("--theme-file")
    val initialThemeFile = if (themeOption >= 0) {
        args.getOrNull(themeOption + 1)
    } else {
        environmentVariable("PYTHIA_GAMING_THEME")?.takeIf(String::isNotBlank)
    }
    val appDirectory = pythiaApplicationDirectory()
    fun bundledAsset(overrideName: String, relativePath: String, maxBytes: Int): String? =
        environmentVariable(overrideName)?.takeIf(String::isNotBlank)
            ?: appDirectory?.let { "$it/$relativePath" }?.takeIf { path ->
                readFileBytes(path, maxBytes)?.isNotEmpty() == true
            }
    val bundledSoundDirectory = environmentVariable("PYTHIA_BUNDLED_UI_SOUNDS")?.takeIf(String::isNotBlank)
        ?: appDirectory?.let { "$it/ui-sounds" }?.takeIf {
            readFileBytes("$it/move.wav", 1024 * 1024)?.isNotEmpty() == true
        }
    val bundledThemeFile = bundledAsset(
        "PYTHIA_BUNDLED_GAMING_THEME", "themes/${GamingBundledThemes.LANDSCAPE}/theme.xml", 4 * 1024 * 1024,
    )
    val portraitThemeFile = bundledAsset(
        "PYTHIA_BUNDLED_PORTRAIT_THEME", "themes/${GamingBundledThemes.PORTRAIT}/theme.xml", 4 * 1024 * 1024,
    )
    val bundledThemePaths = mapOf(
        GamingBundledThemes.LANDSCAPE to bundledThemeFile,
        GamingBundledThemes.PORTRAIT to portraitThemeFile,
    )
    uiLog(
        "theme: application directory ${appDirectory ?: "unknown"}, " +
            "landscape theme ${bundledThemeFile ?: "not found"}, portrait theme ${portraitThemeFile ?: "not found"}",
    )
    val keyboardSmoke = "--smoke-keyboard" in args
    val emptyImportSmoke = "--smoke-empty-import" in args
    val smoke = "--smoke" in args || keyboardSmoke || emptyImportSmoke
    // --smoke-home-game is the same check with the test game's page open, for its screenshot.
    val homeSmoke = "--smoke-home" in args || "--smoke-home-game" in args || "--smoke-home-pc" in args
    var smokePassed = false
    application {
        val scope = rememberCoroutineScope()
        val gamingSmoke = remember { if (smoke) GamingSmoke(keyboardSmoke, emptyImportSmoke) else null }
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
                    val navigationReached = withTimeoutOrNull(if (keyboardSmoke) 240_000 else 30_000) {
                        snapshotFlow { gamingSmoke?.pending?.isEmpty() == true }.first { it }
                    } == true
                    if (navigationReached) {
                        delay(3_000)
                        uiLog("smoke: ok")
                        smokePassed = true
                    } else {
                        uiLog("smoke: timed out waiting for ${gamingSmoke?.pending?.joinToString()}")
                    }
                }
                exitApplication()
            }
        }
        if (homeSmoke) {
            LaunchedEffect(connection) {
                if (withTimeoutOrNull(150_000) { checkSharedHome(connection) } == true) {
                    uiLog("smoke: ok")
                    smokePassed = true
                } else {
                    uiLog("smoke: shared Home check failed")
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
            onPreviewKeyEvent = { event ->
                if (smoke && event.type == KeyEventType.KeyDown) uiLog("ui: key ${event.key}")
                false
            },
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
                LoadPythiaControllerPrefs(connection)
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val ratio = (maxWidth.value / maxHeight.value).takeIf { it.isFinite() && it > 0f }
                    var themeFile by remember { mutableStateOf(initialThemeFile) }
                    var loadedTheme by remember { mutableStateOf<LoadedGamingTheme?>(null) }
                    var unavailableThemeFile by remember { mutableStateOf<String?>(null) }
                    suspend fun readTheme(path: String): PythiaThemeAppearance? = withContext(blockingDispatcher) {
                        try {
                            loadPythiaThemeAppearance(path, ratio, lightAppearance).takeIf { it.views.isNotEmpty() }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            uiLog("theme: ${error.message}")
                            null
                        }
                    }
                    var themeChanged by remember { mutableStateOf(false) }
                    // First start: no theme was ever chosen, so the recommended theme is downloaded and offered.
                    var noThemeChosen by remember { mutableStateOf(false) }
                    LaunchedEffect(connection) {
                        if (initialThemeFile == null) {
                            connection.state.first { it is PythiaState.Ready }
                            val config = connection.call { getUiConfig() } as? Answer.Ok
                            if (!themeChanged) {
                                val saved = config?.fields?.get("gaming_theme_file")?.text()?.takeIf(String::isNotBlank)
                                noThemeChosen = config != null && saved == null
                                themeFile = when {
                                    saved == null -> null
                                    saved.startsWith(BUNDLED_THEME_PREFIX) ->
                                        bundledThemePaths[saved.removePrefix(BUNDLED_THEME_PREFIX)] ?: saved
                                    else -> saved
                                }
                            }
                        }
                    }
                    val bundledCandidates = GamingBundledThemes.ordered(portrait = maxHeight > maxWidth)
                        .mapNotNull { bundledThemePaths[it] }
                    val bundledDefault = bundledCandidates.firstOrNull()
                    val selectedFile = themeFile
                    // Keep an unavailable saved bundle selectable for reset, but never treat its ID as a file path.
                    val selectedPath = selectedFile?.takeUnless { it.startsWith(BUNDLED_THEME_PREFIX) }
                    val themeCandidates = (listOfNotNull(selectedPath) + bundledCandidates).distinct()
                    LaunchedEffect(themeCandidates, ratio, selectedFile, lightAppearance) {
                        loadedTheme = themeCandidates.firstNotNullOfOrNull { path ->
                            loadedTheme?.takeIf { it.path == path && it.ratio == ratio && it.light == lightAppearance }
                                ?: readTheme(path)?.let { LoadedGamingTheme(path, ratio, it, lightAppearance) }
                        }
                        unavailableThemeFile = selectedFile?.takeUnless { it == loadedTheme?.path }
                        if (loadedTheme == null) {
                            uiLog("theme: none of ${themeCandidates.size} candidate themes could be read; drawing the default palette")
                        }
                    }
                    val activeTheme = loadedTheme?.takeIf { it.path in themeCandidates }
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
                    val selectThemeFile: suspend (String?) -> Answer = { path ->
                        val appearance = path?.let { readTheme(it) }
                        if (path != null && appearance == null) {
                            Answer.Error("Couldn't read an ES-DE theme from that file.")
                        } else {
                            val bundledId = path?.let { selected ->
                                bundledThemePaths.entries.firstOrNull { it.value == selected }?.key
                            }
                            val setting = bundledId?.let { "$BUNDLED_THEME_PREFIX$it" } ?: path.orEmpty()
                            val result = connection.call { setGamingThemeFile(setting) }
                            if (result is Answer.Ok) {
                                themeChanged = true
                                if (path != null && appearance != null) {
                                    loadedTheme = LoadedGamingTheme(path, ratio, appearance, lightAppearance)
                                }
                                themeFile = path
                            }
                            result
                        }
                    }
                    val geometry = ShellWindow(maxWidth.value.toInt(), maxHeight.value.toInt(), padPresent = controllerLabels != null)
                    // Every theme's own navigation sounds play, as on OniiDroid; only the bundled themes' skip the check.
                    val themeCues = activeTheme?.appearance?.navigationCues.orEmpty()
                    val cuesTrusted = activeTheme?.path in bundledCandidates
                    val playThemeCue = rememberPythiaThemeCue(themeCues, bundledSoundDirectory, cuesTrusted)
                    CompositionLocalProvider(
                        LocalPythiaControllerLabels provides controllerLabels,
                        LocalPythiaThemeCue provides playThemeCue,
                    ) {
                        PythiaOverlayInputHost(logBlockedRepeats = keyboardSmoke) { modalOpen ->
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
                                        recoveryEnabled = !modalOpen && LocalWindowInfo.current.isWindowFocused,
                                        hintLabels = pythiaHintLabels(),
                                        keyAction = { event -> event.gamingAction() },
                                    )
                                },
                            ) {
                                PythiaRecommendedThemeOffer(
                                    connection,
                                    enabled = noThemeChosen && !themeChanged && !smoke && !homeSmoke,
                                    useTheme = { path -> selectThemeFile(path) },
                                    keepCurrent = { selectThemeFile(bundledDefault) },
                                )
                                // The older window checks drive Pythia's own screens from start to finish.
                                val openGame = "launch-fixture".takeIf { "--smoke-home-game" in args }
                                PythiaFrontDoor(
                                    connection,
                                    enabled = !smoke && "--error-console" !in args,
                                    openGame = openGame,
                                    startSection = if ("--smoke-home-pc" in args) GamingSection.PC_GAMES else GamingSection.HOME,
                                ) { request, home ->
                                LibraryScreen(
                                    connection,
                                    request = request,
                                    onSharedHome = home,
                                    startInDiagnostics = "--error-console" in args,
                                    startInLibrary = smoke && !keyboardSmoke,
                                    gamingSmoke = gamingSmoke,
                                    themeBackdrops = theme?.backdrops.orEmpty(),
                                    themeViews = theme?.views.orEmpty(),
                                    themeTransitions = theme?.transitions.orEmpty(),
                                    themeSource = activeTheme?.let {
                                        PythiaThemeSource(it.path, it.ratio, it.appearance.colorScheme)
                                    },
                                    selectedThemeFile = themeFile,
                                    selectedThemeLabel = if (selectedFile != null && selectedFile == unavailableThemeFile) {
                                        "Couldn’t load the selected theme. Using the default appearance."
                                    } else {
                                        activeTheme?.takeIf { it.path == selectedFile }?.appearance?.displayName
                                    },
                                    bundledThemes = buildMap {
                                        bundledThemePaths.forEach { (id, path) ->
                                            if (path != null) put(path, gamingThemeDisplayName(id))
                                        }
                                    },
                                    selectThemeFile = selectThemeFile,
                                )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if ((smoke || homeSmoke) && !smokePassed) exitProcess(1)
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
