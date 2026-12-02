package dev.mytop.pythia.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.ValueFormat
import dev.droidtop.shell.gamepad.rowFocus
import dev.mytop.pythia.ui.backend.Card
import dev.mytop.pythia.ui.backend.GetGameDetailResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import kotlin.math.roundToLong

private enum class LibrarySort(val label: String) {
    Title("Title"),
    RecentlyPlayed("Recently played"),
    MostPlayed("Most played"),
}

/** The native library calls the existing core; it never opens game files or guesses an action's result. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun LibraryScreen(
    connection: PythiaConnection,
    startInDiagnostics: Boolean = false,
    diagnosticsRequest: Long? = null,
) {
    val state by connection.state.collectAsState()
    val backendGeneration = (state as? PythiaState.Ready)?.generation
    val connected = backendGeneration != null
    var page by remember { mutableStateOf(if (startInDiagnostics) "Diagnostics" else "Library") }
    val pairingGeneration = (state as? PythiaState.Ready)?.generation
    var codePairingRequest by remember(connection, pairingGeneration) { mutableStateOf<Answer?>(null) }
    var submittingPairingCode by remember(connection, pairingGeneration) { mutableStateOf(false) }
    val pairingScope = key(connection, pairingGeneration) { rememberCoroutineScope() }
    var startupConfigRead by remember(connection) { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var installed by remember { mutableStateOf(false) }
    var favourites by remember { mutableStateOf(false) }
    var updatesOnly by remember { mutableStateOf(false) }
    var unidentifiedOnly by remember { mutableStateOf(false) }
    var platformFilter by remember { mutableStateOf<String?>(null) }
    var systemFilter by remember { mutableStateOf<String?>(null) }
    var storeFilter by remember { mutableStateOf<String?>(null) }
    var runnerFilter by remember { mutableStateOf<String?>(null) }
    var collectionFilter by remember(connection) { mutableStateOf<String?>(null) }
    var collections by remember(connection, backendGeneration) { mutableStateOf(emptyList<JsonObject>()) }
    var collectionError by remember(connection, backendGeneration) { mutableStateOf<Answer?>(null) }
    var loadingCollections by remember(connection, backendGeneration) { mutableStateOf(true) }
    var collectionRefresh by remember(connection) { mutableIntStateOf(0) }
    var managingCollections by remember(connection, connected) { mutableStateOf(false) }
    var sort by remember { mutableStateOf(LibrarySort.Title) }
    var sortMenu by remember { mutableStateOf(false) }
    val libraryScroll = rememberLazyListState()
    val searchFocus = remember { FocusRequester() }
    var returnFocus by remember { mutableStateOf<String?>(null) }
    var focusedLibraryGame by remember { mutableStateOf<String?>(null) }
    var focusSearchOnReturn by remember { mutableStateOf(false) }
    var saveSearch by remember { mutableStateOf("") }
    var saveKeys by remember { mutableStateOf(emptySet<String>()) }
    var downloadFolder by remember(connection, backendGeneration) { mutableStateOf("") }
    val search = query.trim()
    var automaticUpdate by remember(connection, backendGeneration) { mutableStateOf<Answer.Ok?>(null) }
    var dismissedUpdate by remember(connection, backendGeneration) { mutableStateOf<String?>(null) }
    var updateChannelRevision by remember(connection) { mutableIntStateOf(0) }
    LaunchedEffect(connection, backendGeneration, updateChannelRevision) {
        if (!connected) {
            automaticUpdate = null
            return@LaunchedEffect
        }
        delay(120_000)
        while (true) {
            val checked = connection.callForGeneration(backendGeneration) { getAppUpdate(true, timeoutMs = 180_000) } as? Answer.Ok
            automaticUpdate = checked?.takeIf { it.fields["state"]?.text() == "newer" }
            if (checked?.fields?.get("available")?.text() == "false") break
            delay(6 * 60 * 60 * 1_000L)
        }
    }
    LaunchedEffect(diagnosticsRequest) {
        if (diagnosticsRequest != null) {
            selected = null
            returnFocus = null
            page = "Diagnostics"
        }
    }
    val clearLibraryFilters = {
        query = ""
        installed = false
        favourites = false
        updatesOnly = false
        unidentifiedOnly = false
        platformFilter = null
        systemFilter = null
        storeFilter = null
        runnerFilter = null
        collectionFilter = null
    }
    val refreshCollections = {
        loadingCollections = true
        collectionRefresh++
        Unit
    }
    LaunchedEffect(connection, backendGeneration, collectionRefresh) {
        if (!connected) return@LaunchedEffect
        connection.viewRevisions
            .map { it["collectionsChanged"] }
            .distinctUntilChanged()
            .conflate()
            .collect {
                loadingCollections = true
                val loaded = connection.callForGeneration(backendGeneration) { getCollections().asAnswer() }
                if (loaded is Answer.Ok) {
                    collections = loaded.rows("collections")
                    collectionError = null
                    if (collections.none { it["id"]?.text() == collectionFilter }) collectionFilter = null
                } else collectionError = loaded
                loadingCollections = false
            }
    }
    LaunchedEffect(connection, backendGeneration) {
        if (connected && !startupConfigRead) {
            val config = connection.callForGeneration(backendGeneration) { getUiConfig() } as? Answer.Ok
            if (config != null) {
                startupConfigRead = true
                if (config.fields["error_console"]?.text() == "true" && page == "Library" && selected == null) {
                    page = "Diagnostics"
                }
            }
        }
    }
    LaunchedEffect(search, installed, favourites, updatesOnly, unidentifiedOnly, sort, systemFilter, platformFilter, storeFilter, runnerFilter, collectionFilter) {
        libraryScroll.scrollToItem(0)
    }
    Column(Modifier.fillMaxSize().padding(16.dp).onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && selected != null) {
            if (page == "Save backups") page = "Library" else selected = null
            true
        } else false
    }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LibraryNavigation(page) { destination ->
            if (destination != "Library" || selected == null) returnFocus = null
            page = destination
            selected = null
            saveSearch = ""
            saveKeys = emptySet()
        }
        val updateVersion = automaticUpdate?.fields?.get("version")?.text()
        if (connected && page != "Settings" && updateVersion != null && updateVersion != dismissedUpdate) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Pythia $updateVersion is available.",
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                TextButton(onClick = {
                    dismissedUpdate = updateVersion
                    selected = null
                    page = "Settings"
                }) { Text("Review update") }
                TextButton(onClick = { dismissedUpdate = updateVersion }) { Text("Dismiss") }
            }
        }
        when (val s = state) {
            PythiaState.Connecting -> LoadingStatus("Connecting to Pythia…")
            is PythiaState.Unavailable -> {
                Text("Pythia is disconnected", style = MaterialTheme.typography.titleMedium)
                Text(s.reason, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text("Pythia reconnects automatically.")
                Button(onClick = connection::retryNow) { Text("Try again") }
            }
            is PythiaState.Ready -> when (page) {
                "Library" -> if (selected != null) key(connection, s.generation, selected) {
                    val gameId = selected!!
                    val knownCover = remember(s.games, gameId) {
                        (s.games as? TypedAnswer.Ok)?.value?.games
                            ?.firstOrNull { it.id == gameId }?.art?.contains("cover") == true
                    }
                    GamePage(connection, s.generation, gameId, knownCover, onBack = { selected = null }, onRemoved = {
                        returnFocus = null
                        focusSearchOnReturn = true
                        selected = null
                    }, onActivity = { selected = null; page = "Activity" }, onFindBackups = { title, keys ->
                        saveSearch = title
                        saveKeys = keys
                        page = "Save backups"
                    })
                } else {
                    OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Search games") },
                        singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(searchFocus))
                    LaunchedEffect(focusSearchOnReturn) {
                        if (focusSearchOnReturn) {
                            searchFocus.requestFocus()
                            focusSearchOnReturn = false
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(installed, { installed = !installed }, label = { Text("Installed") })
                        FilterChip(favourites, { favourites = !favourites }, label = { Text("Favourites") })
                        FilterChip(updatesOnly, { updatesOnly = !updatesOnly }, label = { Text("Updates available") })
                        FilterChip(unidentifiedOnly, { unidentifiedOnly = !unidentifiedOnly }, label = { Text("Not identified") })
                        Box {
                            TextButton(onClick = { sortMenu = true }) { Text("Sort by ${sort.label}") }
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                LibrarySort.entries.forEach { choice ->
                                    DropdownMenuItem(
                                        text = { Text(choice.label) },
                                        onClick = {
                                            sort = choice
                                            sortMenu = false
                                        },
                                        modifier = Modifier.semantics { this.selected = choice == sort },
                                    )
                                }
                            }
                        }
                        TextButton(enabled = !s.refreshingGames, onClick = { connection.refreshGames(s.generation) }) {
                            Text(
                                when {
                                    s.refreshingGames -> "Refreshing…"
                                    s.games is TypedAnswer.Other -> "Retry loading games"
                                    s.gamesRefreshError != null -> "Retry refresh"
                                    else -> "Refresh"
                                },
                            )
                        }
                    }
                    s.gamesRefreshError?.let {
                        Text(
                            if (s.refreshingGames) "Retrying refresh. Showing the last loaded library."
                            else "Could not refresh. Showing the last loaded library.",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        AnswerMessage(it)
                    }
                    when (val answer = s.games) {
                        null -> LoadingStatus("Reading your library…")
                        is TypedAnswer.Other -> AnswerMessage(answer.answer)
                        is TypedAnswer.Ok -> {
                            LaunchedEffect(answer.value.version) { uiLog("ui: rendered library games=${answer.value.games.size}") }
                            val platforms = remember(answer.value) { libraryFilterOptions(answer.value.games.flatMap { it.platforms }) }
                            val systems = remember(answer.value) { libraryFilterOptions(answer.value.games.flatMap { it.systems }) }
                            var systemNames by remember(connection, s.generation) { mutableStateOf(emptyMap<String, String>()) }
                            var systemNamesFailed by remember(connection, s.generation) { mutableStateOf(false) }
                            var systemNamesRetry by remember(connection, s.generation) { mutableIntStateOf(0) }
                            LaunchedEffect(connection, s.generation, answer.value.version, systemNamesRetry) {
                                systemNamesFailed = false
                                if (systems.isEmpty()) return@LaunchedEffect
                                val loaded = connection.gameSystems(s.generation)
                                if (loaded is TypedAnswer.Ok) {
                                    systemNames = loaded.value.systems.associate { it.systemId to it.systemName }
                                } else systemNamesFailed = true
                            }
                            val stores = remember(answer.value) { libraryFilterOptions(answer.value.games.flatMap { it.stores }) }
                            val runners = remember(answer.value) { libraryFilterOptions(answer.value.games.flatMap { it.runners }) }
                            val collectionNames = remember(collections) {
                                collections.mapNotNull { row ->
                                    val id = row["id"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                                    id to row["name"]?.text().orEmpty().ifBlank { id }
                                }.toMap()
                            }
                            val collectionMembers = remember(collections, collectionFilter) {
                                collections.firstOrNull { it["id"]?.text() == collectionFilter }?.let { row ->
                                    (row["game_ids"] as? JsonArray).orEmpty().map { it.text() }.toSet()
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LibraryFilterMenu(
                                    "System", systems.sortedBy { (systemNames[it] ?: it).lowercase() }, systemFilter,
                                    optionLabel = { systemNames[it] ?: it },
                                ) { systemFilter = it }
                                LibraryFilterMenu("Platform", platforms, platformFilter) { platformFilter = it }
                                LibraryFilterMenu("Store", stores, storeFilter) { storeFilter = it }
                                LibraryFilterMenu("Runner", runners, runnerFilter) { runnerFilter = it }
                                LibraryFilterMenu(
                                    "Collection", collectionNames.keys.toList(), collectionFilter,
                                    optionLabel = { collectionNames[it] ?: it },
                                ) { collectionFilter = it }
                                TextButton(onClick = { managingCollections = true }) { Text("Manage collections…") }
                            }
                            if (systemNamesFailed) {
                                TextButton(onClick = {
                                    systemNamesFailed = false
                                    systemNamesRetry++
                                }) {
                                    Text("Retry loading system names")
                                }
                            }
                            collectionError?.takeUnless { loadingCollections }?.let {
                                AnswerMessage(it)
                                TextButton(onClick = refreshCollections) { Text("Retry loading collections") }
                            }
                            val games = remember(answer.value, search, installed, favourites, updatesOnly, unidentifiedOnly, sort, systemFilter, platformFilter, storeFilter, runnerFilter, collectionMembers) {
                                val byTitle = compareBy<Card> { it.sortName.lowercase() }.thenBy { it.id }
                                val filtered = answer.value.games.filter { game ->
                                    game.title.contains(search, ignoreCase = true) &&
                                        (!installed || game.installed) && (!favourites || game.favourite) &&
                                        (!updatesOnly || game.hasUpdate) &&
                                        (!unidentifiedOnly || game.unidentified == true) &&
                                        systemFilter?.let { it in game.systems } != false &&
                                        platformFilter?.let { it in game.platforms } != false &&
                                        storeFilter?.let { it in game.stores } != false &&
                                        runnerFilter?.let { it in game.runners } != false &&
                                        (collectionMembers == null || game.id in collectionMembers)
                                }
                                filtered.sortedWith(when (sort) {
                                    LibrarySort.Title -> byTitle
                                    LibrarySort.RecentlyPlayed -> compareByDescending<Card> { it.lastPlayed }.then(byTitle)
                                    LibrarySort.MostPlayed -> compareByDescending<Card> { it.playtimeHours }.then(byTitle)
                                })
                            }
                            val visibleGameIds = remember(games) { games.mapTo(hashSetOf()) { it.id } }
                            val removedFocus = focusedLibraryGame?.takeIf { returnFocus == null && it !in visibleGameIds }
                            LaunchedEffect(removedFocus) {
                                if (removedFocus != null && (focusedLibraryGame == null || focusedLibraryGame == removedFocus)) {
                                    focusedLibraryGame = null
                                    searchFocus.requestFocus()
                                }
                            }
                            LaunchedEffect(games, returnFocus) {
                                val target = returnFocus ?: return@LaunchedEffect
                                val index = games.indexOfFirst { it.id == target }
                                if (index < 0) {
                                    returnFocus = null
                                    searchFocus.requestFocus()
                                } else if (libraryScroll.layoutInfo.visibleItemsInfo.none { it.key == target }) {
                                    libraryScroll.scrollToItem(index)
                                }
                            }
                            val count = ValueFormat.count(games.size.toLong())
                            Text(if (games.size == 1) "$count game" else "$count games")
                            if (answer.value.games.isEmpty()) {
                                Text("Your library is empty. Add a game folder in Folders to get started.")
                                Button(onClick = { page = "Folders" }) { Text("Add a folder") }
                            } else if (games.isEmpty()) {
                                Text("No games match. Clear the search or filters to see more games.")
                                TextButton(onClick = {
                                    searchFocus.requestFocus()
                                    clearLibraryFilters()
                                }) { Text("Clear search and filters") }
                            }
                            LazyColumn(state = libraryScroll, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(games, key = { it.id }) { game ->
                                    GameRow(
                                        connection, s.generation, game, restoreFocus = returnFocus == game.id,
                                        restored = { returnFocus = null },
                                        onFocus = { focused ->
                                            if (focused) focusedLibraryGame = game.id
                                            else if (focusedLibraryGame == game.id) focusedLibraryGame = null
                                        },
                                    ) {
                                        returnFocus = game.id
                                        selected = game.id
                                    }
                                }
                            }
                        }
                    }
                }
                "Folders" -> key(connection, backendGeneration) {
                    FoldersPage(connection, backendGeneration, onActivity = { page = "Activity" })
                }
                "Downloads" -> key(connection, s.generation) {
                    DownloadsPage(
                        connection, s.generation, folder = downloadFolder, onFolderChange = { downloadFolder = it },
                        onActivity = { page = "Activity" },
                    )
                }
                "Activity" -> key(connection, s.generation) {
                    ActivityPage(connection, s.generation, onViewUpdates = {
                        clearLibraryFilters()
                        updatesOnly = true
                        selected = null
                        returnFocus = null
                        page = "Library"
                    })
                }
                "Accounts" -> key(connection, backendGeneration) { AccountsPage(connection, backendGeneration) }
                "Plugins" -> key(connection, backendGeneration) { PluginsPage(connection, backendGeneration) }
                "Devices" -> DevicesPage(
                    connection,
                    codePairingRequest = codePairingRequest,
                    submittingPairingCode = submittingPairingCode,
                    onSubmitPairingCode = { code ->
                        if (pairingGeneration != null && !submittingPairingCode) {
                            submittingPairingCode = true
                            codePairingRequest = null
                            pairingScope.launch {
                                try {
                                    codePairingRequest = connection.callForGeneration(pairingGeneration) { pairWithCode(code) }
                                } finally {
                                    submittingPairingCode = false
                                }
                            }
                        }
                    },
                    onActivity = { page = "Activity" },
                )
                "Save backups" -> key(connection, s.generation, selected) {
                    SaveBackupsPage(
                        connection, s.generation, initialQuery = saveSearch, gameKeys = saveKeys, gameId = selected,
                        onBack = if (selected != null) ({ page = "Library" }) else null,
                        onShowAll = if (selected != null) ({
                            selected = null
                            returnFocus = null
                            saveSearch = ""
                            saveKeys = emptySet()
                        }) else null,
                    )
                }
                "Settings" -> key(connection, s.generation) {
                    SettingsPage(
                        connection,
                        backendGeneration = s.generation,
                        offeredUpdate = automaticUpdate,
                        onUpdateChannelChanged = {
                            automaticUpdate = null
                            dismissedUpdate = null
                            updateChannelRevision++
                        },
                        onActivity = { page = "Activity" },
                    )
                }
                "Diagnostics" -> Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Diagnostics", style = MaterialTheme.typography.titleLarge)
                    DiagnosticActions(connection, s.generation)
                    DiagnosticLog(connection)
                    var refresh by remember(connection, s.generation) { mutableIntStateOf(0) }
                    var refreshedInfo by remember(connection, s.generation) { mutableStateOf<Answer?>(null) }
                    var openingFolder by remember(connection, s.generation) { mutableStateOf(false) }
                    var folderResult by remember(connection, s.generation) { mutableStateOf<Answer?>(null) }
                    val diagnosticsScope = key(connection, s.generation) { rememberCoroutineScope() }
                    LaunchedEffect(connection, s.generation, refresh) {
                        if (refresh > 0) refreshedInfo = connection.callForGeneration(s.generation) { getSystemInfo() }
                    }
                    val info = if (refresh == 0) s.systemInfo else refreshedInfo
                    when (info) {
                        null -> LoadingStatus("Loading system information…")
                        is Answer.Ok -> {
                            val folders = listOf("app_data_folder" to "App data folder", "sync_folder" to "Sync folder")
                            for ((key, label) in folders) {
                                val path = info.fields[key]?.text()?.takeIf(String::isNotBlank) ?: continue
                                Text(label, style = MaterialTheme.typography.labelMedium)
                                SelectionContainer { Text(path) }
                                TextButton(enabled = !openingFolder, onClick = open@{
                                    if (openingFolder) return@open
                                    openingFolder = true
                                    folderResult = null
                                    diagnosticsScope.launch {
                                        try {
                                            folderResult = connection.callForGeneration(s.generation) { openPath(path) }
                                        } finally {
                                            openingFolder = false
                                        }
                                    }
                                }) { Text(if (key == "app_data_folder") "Open app data folder" else "Open sync folder") }
                            }
                        }
                        else -> AnswerMessage(info)
                    }
                    TextButton(enabled = info != null && !openingFolder, onClick = {
                        refreshedInfo = null
                        folderResult = null
                        refresh++
                    }) {
                        Text(if (info is Answer.Ok) "Refresh system information" else "Retry loading system information")
                    }
                    folderResult?.let { AnswerMessage(it) }
                }
                else -> Unit
            }
        }
    }
    if (connected && managingCollections) {
        key(backendGeneration) {
            ManageCollectionsDialog(connection, backendGeneration, collections, collectionError, loadingCollections, onRefresh = refreshCollections) {
                managingCollections = false
            }
        }
    }
}

private fun libraryFilterOptions(values: List<String>): List<String> =
    values.filter(String::isNotBlank).distinct().sortedWith(compareBy { it.lowercase() })

@Composable
private fun LibraryFilterMenu(
    label: String,
    options: List<String>,
    value: String?,
    optionLabel: (String) -> String = { it },
    onChange: (String?) -> Unit,
) {
    if (options.isEmpty() && value == null) return
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text(value?.let { "$label: ${optionLabel(it)}" } ?: label) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            (listOf(null) + options).forEach { option ->
                DropdownMenuItem(
                    text = { Text(option?.let(optionLabel) ?: "Any ${label.lowercase()}") },
                    onClick = {
                        onChange(option)
                        expanded = false
                    },
                    modifier = Modifier.semantics { this.selected = option == value },
                )
            }
        }
    }
}

@Composable
private fun LibraryNavigation(page: String, navigate: (String) -> Unit) {
    val primary = listOf("Library", "Activity", "Devices")
    val secondary = listOf("Folders", "Downloads", "Accounts", "Plugins", "Save backups", "Settings", "Diagnostics")
    var expanded by remember { mutableStateOf(false) }
    val selected = primary.indexOf(page).takeIf { it >= 0 } ?: primary.size
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 360.dp
        Column {
            if (!compact) {
                TabRow(selectedTabIndex = selected) {
                    primary.forEach { name ->
                        Tab(selected = page == name, onClick = { expanded = false; navigate(name) }, text = { Text(name) })
                    }
                    Tab(selected = selected == primary.size, onClick = { expanded = !expanded }, text = { Text("More") })
                }
            }
            Box(Modifier.align(if (compact) Alignment.Start else Alignment.End)) {
                if (compact) TextButton(onClick = { expanded = !expanded }) { Text("Navigate · $page") }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    val destinations = if (compact) primary + secondary else secondary
                    destinations.forEach { name ->
                        DropdownMenuItem(
                            text = { Text(name) },
                            modifier = Modifier.semantics { this.selected = page == name },
                            onClick = {
                                expanded = false
                                if (name != page || name == "Library") navigate(name)
                            },
                        )
                    }
                }
            }
            if (!compact && selected == primary.size) Text(page, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun GameRow(
    connection: PythiaConnection,
    backendGeneration: Long,
    game: Card,
    restoreFocus: Boolean,
    restored: () -> Unit,
    onFocus: (Boolean) -> Unit,
    open: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val requester = remember(game.id) { FocusRequester() }
    LaunchedEffect(restoreFocus) {
        if (restoreFocus) { requester.requestFocus(); restored() }
    }
    Row(
        Modifier.fillMaxWidth().focusRequester(requester).onFocusChanged {
            focused = it.isFocused
            onFocus(focused)
        }.rowFocus(focused)
            .clickable(onClick = open).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if ("cover" in game.art) {
            Box(Modifier.size(width = 44.dp, height = 56.dp), contentAlignment = Alignment.Center) {
                GameCover(connection, backendGeneration, game.id, thumbnail = true)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(game.title, style = MaterialTheme.typography.titleMedium)
            Text(listOfNotNull(if (game.installed) "Installed" else "Not installed", game.runner,
                if (game.favourite) "Favourite" else null,
                if (game.unidentified == true) "Not identified" else null,
                if (game.hasUpdate) "Update found" else null).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GamePage(
    connection: PythiaConnection,
    detailGeneration: Long,
    id: String,
    knownCover: Boolean,
    onBack: () -> Unit,
    onRemoved: () -> Unit,
    onActivity: () -> Unit,
    onFindBackups: (String, Set<String>) -> Unit,
) {
    var detail by remember(id, detailGeneration) { mutableStateOf<TypedAnswer<GetGameDetailResult>?>(null) }
    var lastLoadedTitle by remember(id) { mutableStateOf<String?>(null) }
    var detailRetry by remember(id) { mutableIntStateOf(0) }
    var play by remember(id) { mutableStateOf<Answer?>(null) }
    var choices by remember(id) { mutableStateOf<Answer?>(null) }
    var launchChoiceResult by remember(id) { mutableStateOf<Answer?>(null) }
    var showChoices by remember(id) { mutableStateOf(false) }
    var showHistory by remember(id) { mutableStateOf(false) }
    var confirmWineSetup by remember(id) { mutableStateOf(false) }
    var choosingManager by remember(id) { mutableStateOf(false) }
    var showingCompatibility by remember(id) { mutableStateOf(false) }
    var showingScreenshots by remember(id) { mutableStateOf(false) }
    var editingCollections by remember(id, detailGeneration) { mutableStateOf(false) }
    var notesDraft by remember(id) { mutableStateOf<String?>(null) }
    var notesResult by remember(id) { mutableStateOf<Answer?>(null) }
    var savingNotes by remember(id) { mutableStateOf(false) }
    var renameDraft by remember(id) { mutableStateOf<String?>(null) }
    var renameResult by remember(id) { mutableStateOf<Answer?>(null) }
    var renaming by remember(id) { mutableStateOf(false) }
    var removeTitle by remember(id) { mutableStateOf<String?>(null) }
    var removing by remember(id) { mutableStateOf(false) }
    var removeError by remember(id) { mutableStateOf<Answer?>(null) }
    var versionResult by remember(id) { mutableStateOf<Answer?>(null) }
    var folderLinkResult by remember(connection, id) { mutableStateOf<Answer?>(null) }
    var folderVocabulary by remember(connection) { mutableStateOf<Answer?>(null) }
    var storeMetadata by remember(connection) { mutableStateOf<Answer?>(null) }
    LaunchedEffect(connection) { storeMetadata = connection.callForGeneration(detailGeneration) { describeStoreLinks() } }
    val storeFields = (storeMetadata as? Answer.Ok)?.fields
    val storeNames = storeFields?.get("stores") as? JsonObject
    val updateStores = (storeFields?.get("update_checks") as? JsonArray)?.map { it.text() }?.toSet()
    fun storeLabel(platform: String) = storeNames?.get(platform)?.text()?.takeIf(String::isNotBlank) ?: platform
    fun storeLinkLabel(platform: String, identifier: String): String {
        val updateSupport = when {
            updateStores == null -> null
            platform in updateStores -> "Update checks supported"
            storeNames?.containsKey(platform) == true -> "No update checks for this store"
            else -> null
        }
        return listOfNotNull(storeLabel(platform), identifier.takeIf(String::isNotBlank), updateSupport).joinToString(" · ")
    }
    var storeDraft by remember(id) { mutableStateOf<String?>(null) }
    var storeResult by remember(id) { mutableStateOf<Answer?>(null) }
    var storeSuccess by remember(id) { mutableStateOf<String?>(null) }
    var openingStore by remember(connection, id) { mutableStateOf(false) }
    var openStoreError by remember(connection, id) { mutableStateOf<Answer?>(null) }
    var updateLinkBusy by remember(id) { mutableStateOf(false) }
    var updateLinkError by remember(id) { mutableStateOf<Answer?>(null) }
    var savingStore by remember(id) { mutableStateOf(false) }
    var removingStore by remember(id) { mutableStateOf<String?>(null) }
    var storeFolder by remember(id) { mutableStateOf("") }
    var showFolders by remember(id) { mutableStateOf(false) }
    var folderActionError by remember(id) { mutableStateOf<Pair<String, Answer>?>(null) }
    var runningQuittable by remember(id) { mutableStateOf<Boolean?>(null) }
    var quitRequest by remember(id) { mutableStateOf<Answer.Ok?>(null) }
    var runningStatusError by remember(id) { mutableStateOf<Answer?>(null) }
    var refreshingControls by remember(id) { mutableStateOf(true) }
    var gameActionResult by remember(id) { mutableStateOf<Pair<Answer, String>?>(null) }
    var busy by remember(id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val reloadLock = remember(connection, id) { Mutex() }
    suspend fun reload(): Unit = reloadLock.withLock {
        refreshingControls = true
        choices = null
        try {
            val loadedDetail = connection.gameDetail(id, detailGeneration)
            detail = loadedDetail
            if (loadedDetail !is TypedAnswer.Ok) {
                play = null
                runningQuittable = null
                runningStatusError = null
                return@withLock
            }
            lastLoadedTitle = loadedDetail.value.fields.title
            play = connection.callForGeneration(detailGeneration) { getPlayState(id) }
            when (val active = connection.runningGames(detailGeneration)) {
                is TypedAnswer.Ok -> {
                    runningStatusError = null
                    val runningEntries = active.value.games.filter { it.gameId == id }
                    runningQuittable = runningEntries.takeIf { it.isNotEmpty() }?.any { it.quittable }
                    if (runningEntries.isEmpty()) {
                        quitRequest?.let { answer ->
                            if (gameActionResult?.first === answer) gameActionResult = answer to "Game closed."
                            quitRequest = null
                        }
                    }
                }
                is TypedAnswer.Other -> {
                    runningQuittable = null
                    runningStatusError = active.answer
                }
            }
        } finally {
            refreshingControls = false
        }
        if (showChoices) choices = connection.callForGeneration(detailGeneration) { getLaunchChoices(id) }
    }
    fun refreshLaunchChoices() {
        choices = null
        scope.launch {
            reloadLock.withLock {
                if (showChoices) choices = connection.callForGeneration(detailGeneration) { getLaunchChoices(id) }
            }
        }
    }
    fun saveLaunchChoice(executable: String, method: String) {
        if (busy || choices !is Answer.Ok) return
        busy = true
        launchChoiceResult = null
        scope.launch {
            try {
                val changed = connection.callForGeneration(detailGeneration) { setLaunch(id, executable, method) }
                launchChoiceResult = changed
                if (changed is Answer.Ok) reload()
            } finally {
                busy = false
            }
        }
    }
    fun editFolder(path: String, kind: String, language: String) {
        if (busy) return
        busy = true
        folderLinkResult = null
        scope.launch {
            try {
                val changed = connection.callForGeneration(detailGeneration) { setVariantDetails(id, path, kind, language) }
                folderLinkResult = changed
                if (changed is Answer.Ok) reload()
            } finally { busy = false }
        }
    }
    fun chooseVersion(version: String) {
        busy = true
        versionResult = null
        scope.launch {
            try {
                val changed = connection.callForGeneration(detailGeneration) { setCurrentVersion(id, version) }
                versionResult = changed
                if (changed is Answer.Ok) reload()
            } finally { busy = false }
        }
    }
    var pendingFolderAction by remember(connection, id) { mutableStateOf<Pair<String, String>?>(null) }
    fun runFolderAction(path: String, rescan: Boolean) {
        if (busy) return
        busy = true
        folderActionError = null
        pendingFolderAction = path to if (rescan) "Starting folder rescan…" else "Opening folder…"
        scope.launch {
            try {
                val answer = connection.callForGeneration(detailGeneration) { if (rescan) startOnboard(path) else openPath(path) }
                if (answer !is Answer.Ok) folderActionError = path to answer
                else if (rescan) onActivity()
            } finally {
                pendingFolderAction = null
                busy = false
            }
        }
    }

    @Composable
    fun LocalFolderActions(path: String) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !busy, onClick = { runFolderAction(path, rescan = false) }) { Text("Open folder") }
            TextButton(enabled = !busy, onClick = { runFolderAction(path, rescan = true) }) { Text("Rescan folder") }
        }
        pendingFolderAction?.takeIf { it.first == path }?.let { LoadingStatus(it.second) }
        folderActionError?.takeIf { it.first == path }?.let { AnswerMessage(it.second) }
    }
    LaunchedEffect(connection, id, detailGeneration, detailRetry) {
        connection.libraryRevision.collect { reload() }
    }
    val backFocus = remember(id) { FocusRequester() }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TextButton(onClick = onBack, modifier = Modifier.focusRequester(backFocus)) { Text("Back to library") } }
        when (val d = detail) {
            null -> item {
                lastLoadedTitle?.let { Text(it, style = MaterialTheme.typography.headlineMedium) }
                LoadingStatus("Loading game details…")
            }
            is TypedAnswer.Other -> item {
                lastLoadedTitle?.let { Text(it, style = MaterialTheme.typography.headlineMedium) }
                if ((d.answer as? Answer.Error)?.code == "no-such-game") {
                    Text("This game is no longer in your library.")
                } else {
                    AnswerMessage(d.answer)
                    TextButton(onClick = {
                        detail = null
                        detailRetry++
                    }) { Text("Try again") }
                }
            }
            is TypedAnswer.Ok -> {
                val game = d.value.fields
                item {
                    Text(game.title, style = MaterialTheme.typography.headlineMedium)
                    GameCover(connection, detailGeneration, id, imageLabel = if (knownCover) "Cover for ${game.title}" else null)
                    TextButton(onClick = { showingScreenshots = true }) { Text("Screenshots…") }
                    TextButton(enabled = !busy, onClick = {
                        renameResult = null
                        renameDraft = game.title
                    }) { Text("Rename game…") }
                }
                val systemsAndRunners = (game.platforms + game.runners).distinct()
                if (systemsAndRunners.isNotEmpty()) item { Text(systemsAndRunners.joinToString(" · ")) }
                item { TextButton(onClick = { onFindBackups(game.title, game.saveKeys.orEmpty().toSet()) }) { Text("Find save backups") } }
                item {
                    val primary = primaryAction(play)
                    val alreadyRunning = runningQuittable != null
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !busy && !refreshingControls && runningStatusError == null && !alreadyRunning && primary.enabled, onClick = launch@{
                            if (busy || refreshingControls || runningStatusError != null || runningQuittable != null) return@launch
                            busy = true
                            gameActionResult = null
                            scope.launch {
                                try {
                                    val launched = connection.callForGeneration(detailGeneration) { playGame(id) }
                                    val launchFields = (launched as? Answer.Ok)?.fields
                                    val feedback = when {
                                        (launchFields?.get("install") as? JsonPrimitive)?.booleanOrNull == true ->
                                            "Installation requested in the store launcher."
                                        launchFields?.get("via")?.text() == "steam" -> "Launch requested in Steam."
                                        else -> "Launch requested."
                                    }
                                    gameActionResult = launched to feedback
                                    if (launched is Answer.Ok) {
                                        connection.refreshGames(detailGeneration)
                                        reload()
                                    }
                                } finally { busy = false }
                            }
                        }) {
                            Text(when {
                                busy -> "Working…"
                                refreshingControls -> "Checking game status…"
                                runningStatusError != null -> "Game status unavailable"
                                alreadyRunning -> "Running"
                                else -> primary.label
                            })
                        }
                        TextButton(enabled = !busy, onClick = {
                            showChoices = !showChoices
                            if (showChoices) refreshLaunchChoices()
                        }) { Text(if (showChoices) "Hide launch options" else "How it runs") }
                    }
                    val playState = play
                    when (playState) {
                        null -> LoadingStatus("Reading launch options…")
                        is Answer.Ok -> primary.reason?.let { Text(it) }
                        else -> AnswerMessage(playState)
                    }
                    runningStatusError?.let {
                        Text("Could not check whether the game is running.")
                        AnswerMessage(it)
                    }
                    if (primary.retryable || runningStatusError != null) {
                        TextButton(enabled = !busy && !refreshingControls, onClick = {
                            refreshingControls = true
                            play = null
                            runningStatusError = null
                            detailRetry++
                        }) { Text("Retry game controls") }
                    }
                    val launch = (play as? Answer.Ok)?.fields?.get("primary") as? JsonObject
                    launch?.get("folder")?.text()?.takeIf(String::isNotBlank)?.let { folder ->
                        Text("Selected game folder: $folder", style = MaterialTheme.typography.bodySmall)
                    }
                    launch?.get("fallback_from_version")?.text()?.takeIf(String::isNotBlank)?.let { preferred ->
                        Text("Using a different folder than preferred version $preferred.", style = MaterialTheme.typography.bodySmall)
                    }
                    if (launch?.get("fix")?.text() == "wine") {
                        TextButton(enabled = !busy, onClick = { confirmWineSetup = true }) { Text("Set up Windows games…") }
                    }
                }
                if (showChoices) {
                    item {
                        if (choices == null) LoadingStatus("Reading launch options…")
                        else AnswerMessage(choices)
                        if (choices != null && choices !is Answer.Ok) {
                            TextButton(enabled = !busy, onClick = ::refreshLaunchChoices) { Text("Retry launch options") }
                        }
                        launchChoiceResult?.let { AnswerMessage(it, "Launch choice saved.") }
                    }
                    val fields = (choices as? Answer.Ok)?.fields
                    val current = fields?.get("current") as? JsonObject
                    val currentExe = current?.get("exe")?.text().orEmpty()
                    val currentVia = current?.get("via")?.text()
                    val manual = fields?.get("chose")?.text() == "true"
                    val complete = fields?.get("candidates") is JsonArray && fields["vias"] is JsonArray &&
                        (fields["windows"] as? JsonPrimitive)?.booleanOrNull != null
                    val options = if (complete) launchOptions(choices) else emptyList()
                    if (fields != null) item {
                        if (currentExe.isNotBlank()) {
                            val method = if (currentVia == "wine") "with Wine" else "natively"
                            Text("Play starts $currentExe $method.")
                            Text(if (manual) "Custom choice" else "Automatic choice")
                        }
                        if (!complete) {
                            Text("Pythia returned incomplete launch options.")
                            TextButton(enabled = !busy, onClick = ::refreshLaunchChoices) { Text("Retry launch options") }
                        } else if (options.isEmpty()) {
                            Text("No compatible launch programs were found in this folder.")
                        }
                        if (options.any { it.via == "wine" } && fields["wine"]?.text().isNullOrBlank()) {
                            Text("Wine is required for the Windows programs listed here. Pythia could not find it.")
                        }
                    }
                    items(options) { option ->
                        val currentOption = option.exe == currentExe && option.via == currentVia
                        val method = if (option.via == "wine") "with Wine" else "natively"
                        val label = when {
                            currentOption && manual -> "Selected: ${option.exe} $method"
                            currentOption -> "Keep ${option.exe} $method as my choice"
                            else -> "Choose ${option.exe} $method"
                        }
                        TextButton(enabled = !busy && !(manual && currentOption), onClick = {
                            saveLaunchChoice(option.exe, option.via)
                        }) { Text(label) }
                    }
                    if (complete && manual) item {
                        TextButton(enabled = !busy, onClick = { saveLaunchChoice("", "native") }) {
                            Text("Use automatic choice")
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !busy, onClick = {
                            busy = true
                            gameActionResult = null
                            val favourite = !game.favourite
                            scope.launch {
                                try {
                                    val changed = connection.callForGeneration(detailGeneration) { setFavourite(id, favourite) }
                                    val message = if (favourite) "Added to favourites." else "Removed from favourites."
                                    gameActionResult = changed to message
                                    if (changed is Answer.Ok) {
                                        reload()
                                        connection.refreshGames(detailGeneration)
                                    }
                                } finally { busy = false }
                            }
                        }) { Text(if (game.favourite) "Remove favourite" else "Favourite") }
                        if (runningQuittable == true) Button(enabled = !busy && !refreshingControls && runningStatusError == null, onClick = quit@{
                            if (busy || refreshingControls || runningStatusError != null || runningQuittable != true) return@quit
                            busy = true
                            gameActionResult = null
                            scope.launch {
                                try {
                                    val stopped = connection.callForGeneration(detailGeneration) { quitGame(id).asAnswer() }
                                    if (stopped is Answer.Ok) quitRequest = stopped
                                    gameActionResult = stopped to "Quit requested."
                                    reload()
                                } finally { busy = false }
                            }
                        }) { Text(if (quitRequest != null) "Request quit again" else "Quit game") }
                    }
                    if (runningQuittable == false && runningStatusError == null) {
                        Text("This game is running. Quit it from the game or its launcher.")
                    }
                    gameActionResult?.let { (answer, message) -> AnswerMessage(answer, message) }
                    TextButton(enabled = !busy, onClick = { choosingManager = true }) { Text("Open in game manager…") }
                    TextButton(enabled = !busy, onClick = { showingCompatibility = true }) { Text("Engine compatibility…") }
                    TextButton(enabled = !busy, onClick = {
                        removeError = null
                        removeTitle = game.title
                    }) { Text("Remove from library…") }
                }
                val metadata = listOf(
                    "Year" to game.year?.toString().orEmpty(),
                    "Genre" to game.genre.catalogText(),
                    "Developer" to game.developer.catalogText(),
                    "Publisher" to game.publisher.catalogText(),
                    "Rating" to game.rating.catalogText(),
                ).filter { (_, value) -> value.isNotBlank() }
                val description = game.description.catalogText()
                if (metadata.isNotEmpty() || description.isNotBlank()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("About this game", style = MaterialTheme.typography.titleMedium)
                        for ((label, value) in metadata) {
                            Text("$label · $value")
                        }
                        if (description.isNotBlank()) SelectionContainer { Text(description) }
                    }
                }
                item { Text(playHistorySummary(game.playcount.toLong(), game.playtimeHours)) }
                item {
                    TextButton(onClick = { editingCollections = true }) { Text("Edit collections…") }
                }
                val history = game.timelineEvents.orEmpty()
                if (history.isNotEmpty()) {
                    item {
                        TextButton(onClick = { showHistory = !showHistory }) {
                            Text(if (showHistory) "Hide recent history" else "Show recent history (${history.size})")
                        }
                    }
                    if (showHistory) items(history) { event ->
                        val label = event["type"].orEmpty().replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
                        Column {
                            Text(label)
                            event["timestamp"]?.takeIf(String::isNotBlank)?.let { Text(it.take(10), style = MaterialTheme.typography.bodySmall) }
                            event["detail"]?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                if (game.notes.isNotBlank()) item { Text(game.notes) }
                item {
                    TextButton(enabled = !busy, onClick = { notesResult = null; notesDraft = game.notes }) {
                        Text("Edit notes on this computer")
                    }
                }
                if (game.versions.isNotEmpty()) {
                    val currentVersion = game.currentVersion?.text().orEmpty()
                    val versions = game.versions.map { it.version.orEmpty() }.distinct()
                    val localVersions = game.localFolders?.map { it.version.orEmpty() }?.toSet()
                    val baseVersions = game.localFolders.orEmpty()
                        .filter { it.kind !in setOf("mod", "patch", "translation") }
                        .map { it.version.orEmpty() }.toSet()
                    val launchVersions = baseVersions.takeIf { it.isNotEmpty() } ?: localVersions
                    val selectableVersions = versions.filter { it.isNotBlank() && (launchVersions == null || it in launchVersions) }
                    item {
                        Text("Versions", style = MaterialTheme.typography.titleMedium)
                        versionResult?.let { AnswerMessage(it, "Version preference saved.") }
                        if (currentVersion.isNotBlank()) {
                            TextButton(enabled = !busy, onClick = { chooseVersion("") }) {
                                Text("Choose version automatically")
                            }
                        }
                    }
                    items(versions) { version ->
                        Column {
                            Text(version.ifBlank { "Version not recorded" })
                            if (localVersions != null && version !in localVersions) {
                                Text("No local folder recorded", style = MaterialTheme.typography.bodySmall)
                            }
                            if (version.isNotBlank() && version == currentVersion) {
                                val label = if (version in selectableVersions) "Preferred version" else "Saved preference unavailable"
                                Text(label, style = MaterialTheme.typography.labelMedium)
                            } else if (version in selectableVersions) {
                                TextButton(enabled = !busy, onClick = { chooseVersion(version) }) {
                                    Text("Prefer $version")
                                }
                            }
                        }
                    }
                }
                val localFolders = game.localFolders.orEmpty().distinctBy { it.path }
                val baseVersions = localFolders.filter { it.kind == "game" }.mapNotNull { it.version }
                    .filter(String::isNotBlank).distinct()
                if (localFolders.isNotEmpty()) {
                    item {
                        Text("Local folders", style = MaterialTheme.typography.titleMedium)
                        folderLinkResult?.let { AnswerMessage(it, "Folder details saved.") }
                    }
                    items(localFolders, key = { "local-folder:${it.path}" }) { folder ->
                        var expanded by remember(folder.path) { mutableStateOf(false) }
                        Column {
                            Text(folder.path)
                            folder.version?.takeIf(String::isNotBlank)?.let {
                                Text("Version: $it", style = MaterialTheme.typography.bodySmall)
                            }
                            LocalFolderActions(folder.path)
                            Box {
                                var kindMenu by remember(folder.path) { mutableStateOf(false) }
                                TextButton(enabled = !busy, onClick = { kindMenu = true }) {
                                    Text("Folder type: ${folder.kind.replaceFirstChar { it.uppercase() }}")
                                }
                                DropdownMenu(expanded = kindMenu, onDismissRequest = { kindMenu = false }) {
                                    listOf("game", "mod", "patch", "translation").forEach { kind ->
                                        DropdownMenuItem(
                                            text = { Text(kind.replaceFirstChar { it.uppercase() }) },
                                            enabled = !busy && kind != folder.kind,
                                            onClick = {
                                                kindMenu = false
                                                editFolder(folder.path, kind, "unchanged")
                                            },
                                        )
                                    }
                                }
                            }
                            Box {
                                var languageMenu by remember(folder.path) { mutableStateOf(false) }
                                val language = folder.language.orEmpty()
                                val languages = (folderVocabulary as? Answer.Ok)?.fields?.get("languages") as? JsonObject
                                val languageLabel = languages?.get(language)?.text() ?: when (language) {
                                    "" -> "Unspecified"
                                    "mtl" -> "Machine translated"
                                    else -> language
                                }
                                LaunchedEffect(connection, languageMenu) {
                                    if (languageMenu && folderVocabulary !is Answer.Ok) {
                                        folderVocabulary = null
                                        folderVocabulary = connection.callForGeneration(detailGeneration) { getFolderVocabulary() }
                                    }
                                }
                                TextButton(enabled = !busy, onClick = { languageMenu = true }) {
                                    Text("Language: $languageLabel")
                                }
                                DropdownMenu(expanded = languageMenu, onDismissRequest = { languageMenu = false }) {
                                    val vocabulary = folderVocabulary
                                    when {
                                        vocabulary == null -> LoadingStatus("Loading languages…")
                                        vocabulary !is Answer.Ok -> AnswerMessage(vocabulary)
                                        else -> {
                                            val options = listOf("" to "Unspecified", "mtl" to "Machine translated") +
                                                languages.orEmpty().map { (code, label) -> code to label.text() }.sortedBy { it.second }
                                            options.forEach { (code, label) ->
                                                DropdownMenuItem(
                                                    text = { Text(label) },
                                                    enabled = !busy && code != language,
                                                    onClick = {
                                                        languageMenu = false
                                                        editFolder(folder.path, "", code)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (folder.kind in setOf("mod", "patch", "translation")) {
                                Text(folder.baseVersion?.let { "Base version: $it" } ?: "No base version linked")
                                Box {
                                    TextButton(enabled = !busy && (baseVersions.isNotEmpty() || folder.baseVersion != null),
                                        onClick = { expanded = true }) { Text("Change base version…") }
                                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                        (listOf("") + baseVersions).forEach { version ->
                                            DropdownMenuItem(
                                                text = { Text(version.ifBlank { "Unlink base version" }) },
                                                onClick = {
                                                    expanded = false
                                                    if (!busy) {
                                                        busy = true
                                                        folderLinkResult = null
                                                        scope.launch {
                                                            try {
                                                                val changed = connection.callForGeneration(detailGeneration) { linkVariantToVersion(id, folder.path, version) }
                                                                folderLinkResult = changed
                                                                if (changed is Answer.Ok) reload()
                                                            } finally { busy = false }
                                                        }
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (game.availableUpdates.isNotEmpty()) {
                    item {
                        Text("Updates found", style = MaterialTheme.typography.titleMedium)
                        Text("Get the update from its source, then add the updated game folder.")
                        updateLinkError?.let { AnswerMessage(it) }
                    }
                    items(game.availableUpdates.distinct()) { update ->
                        val version = update["version"]?.text().orEmpty()
                        val source = update["source"]?.text()?.takeIf(String::isNotBlank)
                        val folder = update["for"]?.text()?.takeIf(String::isNotBlank)
                        val f95Update = source == "f95checker"
                        val linkedThreads = if (folder == null) game.stores else game.localStoreFolders.orEmpty()[folder].orEmpty()
                        val thread = if (f95Update) {
                            (update["thread_id"]?.text()?.takeIf(String::isNotBlank)
                                ?: linkedThreads.filter { it.platform == "f95" }.map { it.id }.distinct().singleOrNull())
                                ?.toLongOrNull()?.takeIf { it > 0 }
                        } else null
                        Column {
                            Text(if (version.isBlank()) "A newer version was reported" else "Version $version")
                            source?.let { Text("Reported by ${if (f95Update) "F95Zone" else it}", style = MaterialTheme.typography.bodySmall) }
                            folder?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            if (thread != null) TextButton(enabled = !updateLinkBusy, onClick = open@{
                                if (updateLinkBusy) return@open
                                updateLinkBusy = true
                                updateLinkError = null
                                scope.launch {
                                    try {
                                        val outcome = connection.callForGeneration(detailGeneration) { openUrl("https://f95zone.to/threads/$thread/") }
                                        if (outcome !is Answer.Ok) updateLinkError = outcome
                                    } finally { updateLinkBusy = false }
                                }
                            }) { Text("Open F95Zone thread") }
                        }
                    }
                }
                item {
                    Text("Store links", style = MaterialTheme.typography.titleMedium)
                    val localLinks = game.localStoreLinks.orEmpty()
                    game.stores.distinctBy { it.platform to it.id }.filterNot { it in localLinks }.forEach { link ->
                        Text(storeLinkLabel(link.platform, link.id))
                    }
                    localLinks.distinctBy { it.platform }.forEach { link ->
                        Text(storeLinkLabel(link.platform, link.id))
                        TextButton(enabled = !busy && !savingStore, onClick = {
                            storeResult = null
                            storeFolder = ""
                            removingStore = link.platform
                        }) { Text("Remove ${storeLabel(link.platform)} link…") }
                    }
                    val url = (play as? Answer.Ok)?.fields?.get("store_url")?.text().orEmpty()
                    if (url.isNotBlank()) {
                        TextButton(enabled = !busy && !openingStore, onClick = open@{
                            if (openingStore) return@open
                            openingStore = true
                            openStoreError = null
                            scope.launch {
                                try {
                                    val answer = connection.callForGeneration(detailGeneration) { openUrl(url) }
                                    if (answer !is Answer.Ok) openStoreError = answer
                                } finally {
                                    openingStore = false
                                }
                            }
                        }) { Text("Open store page") }
                        if (openingStore) LoadingStatus("Opening store page…")
                        openStoreError?.let { AnswerMessage(it) }
                    }
                    TextButton(enabled = !busy, onClick = {
                        storeResult = null
                        storeFolder = ""
                        storeDraft = ""
                    }) { Text("Link a store page…") }
                    if (storeDraft == null && removingStore == null) {
                        storeResult?.let { AnswerMessage(it, storeSuccess) }
                    }
                }
                val folderLinks = game.localStoreFolders.orEmpty()
                if (folderLinks.isNotEmpty()) item {
                    TextButton(onClick = { showFolders = !showFolders }) {
                        Text(if (showFolders) "Hide folder store links" else "Show folder store links")
                    }
                }
                if (showFolders) items(folderLinks.entries.toList(), key = { "store-folder:${it.key}" }) { (folder, links) ->
                    Column {
                        Text(folder)
                        if (localFolders.none { it.path == folder }) LocalFolderActions(folder)
                        TextButton(enabled = !busy && !savingStore, onClick = {
                            storeResult = null
                            storeFolder = folder
                            storeDraft = ""
                        }) { Text("Link a store page to this folder…") }
                        links.distinctBy { it.platform }.forEach { link ->
                            Text(storeLinkLabel(link.platform, link.id))
                            TextButton(enabled = !busy && !savingStore, onClick = {
                                storeResult = null
                                storeFolder = folder
                                removingStore = link.platform
                            }) { Text("Remove ${storeLabel(link.platform)} link…") }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(id) { backFocus.requestFocus() }
    removeTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { if (!removing) removeTitle = null },
            title = { Text("Remove “$title” from the library?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This removes this computer’s library record. Game files are kept.")
                    if (removing) LoadingStatus("Removing library record…")
                    removeError?.let { AnswerMessage(it) }
                }
            },
            confirmButton = {
                TextButton(enabled = !removing, onClick = {
                    removing = true
                    removeError = null
                    scope.launch {
                        try {
                            val outcome = connection.callForGeneration(detailGeneration) { forgetGame(id) }
                            if (outcome is Answer.Ok) {
                                removeTitle = null
                                connection.refreshGames(detailGeneration)
                                onRemoved()
                            } else removeError = outcome
                        } finally { removing = false }
                    }
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(enabled = !removing, onClick = { removeTitle = null }) { Text("Cancel") }
            },
        )
    }
    if (showingScreenshots) {
        GameScreenshotsDialog(connection, detailGeneration, id, onClose = { showingScreenshots = false })
    }
    if (choosingManager) {
        GameManagerDialog(connection, id, onClose = { choosingManager = false })
    }
    if (showingCompatibility) {
        EngineCompatibilityDialog(connection, id, onActivity, onClose = { showingCompatibility = false })
    }
    if (confirmWineSetup) {
        WineSetupDialog(onDismiss = { confirmWineSetup = false }, enabled = !busy) {
            confirmWineSetup = false
            busy = true
            gameActionResult = null
            scope.launch {
                try {
                    val started = connection.callForGeneration(detailGeneration) { setUpWindowsGames() }
                    if (started is Answer.Ok) onActivity()
                    else gameActionResult = started to "Windows game setup requested."
                } finally {
                    busy = false
                }
            }
        }
    }
    if (editingCollections) GameCollectionsDialog(connection, id, detailGeneration) { editingCollections = false }
    removingStore?.let { platform ->
        AlertDialog(
            onDismissRequest = { if (!savingStore) removingStore = null },
            title = { Text("Remove ${storeLabel(platform)} link?") },
            text = {
                Column {
                    Text(if (storeFolder.isBlank()) "This removes the link from this computer’s record of the game." else "Folder: $storeFolder")
                    storeResult?.let { AnswerMessage(it) }
                }
            },
            confirmButton = {
                TextButton(enabled = !savingStore, onClick = {
                    if (!savingStore) {
                        savingStore = true
                        storeResult = null
                        scope.launch {
                            try {
                                val answer = connection.callForGeneration(detailGeneration) { removeStoreLink(id, storeFolder, platform) }
                                storeResult = answer
                                if (answer is Answer.Ok) {
                                    storeSuccess = "Store link removed."
                                    reload()
                                    removingStore = null
                                }
                            } finally {
                                savingStore = false
                            }
                        }
                    }
                }) { Text(if (savingStore) "Removing…" else "Remove link") }
            },
            dismissButton = { TextButton(enabled = !savingStore, onClick = { removingStore = null }) { Text("Cancel") } },
        )
    }
    storeDraft?.let { draft ->
        @Suppress("DEPRECATION")
        val clipboard = LocalClipboardManager.current
        var clipboardEmpty by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!savingStore) { storeResult = null; storeDraft = null } },
            title = { Text("Link a store page") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (storeFolder.isNotBlank()) Text("Folder: $storeFolder")
                    OutlinedTextField(
                        value = draft, onValueChange = {
                            storeDraft = it
                            storeResult = null
                            clipboardEmpty = false
                        }, enabled = !savingStore,
                        singleLine = true, label = { Text("Store URL or DLsite work code") },
                    )
                    TextButton(enabled = !savingStore, onClick = {
                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                        clipboardEmpty = pasted.isBlank()
                        if (!clipboardEmpty) {
                            storeDraft = pasted
                            storeResult = null
                        }
                    }) { Text("Paste link") }
                    if (clipboardEmpty) {
                        Text(
                            "The clipboard has no text to paste.",
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    if (savingStore) LoadingStatus("Saving the store link…")
                    storeResult?.let { AnswerMessage(it) }
                }
            },
            confirmButton = {
                TextButton(enabled = !savingStore && draft.isNotBlank(), onClick = save@{
                    if (savingStore || draft.isBlank()) return@save
                    savingStore = true
                    storeResult = null
                    scope.launch {
                        try {
                            val linked = connection.callForGeneration(detailGeneration) { setStoreLink(id, storeFolder, draft.trim()) }
                            storeResult = linked
                            if (linked is Answer.Ok) {
                                val details = linked.fields["link"] as? JsonObject
                                val store = details?.get("store")?.text()?.takeIf(String::isNotBlank)
                                val note = details?.get("note")?.text()?.takeIf(String::isNotBlank)
                                val confirmation = if (store == null) "Store link saved." else "Linked to $store."
                                storeSuccess = listOfNotNull(confirmation, note).joinToString(" ")
                                reload()
                                storeDraft = null
                            }
                        } finally { savingStore = false }
                    }
                }) { Text(if (savingStore) "Saving…" else "Link page") }
            },
            dismissButton = {
                TextButton(enabled = !savingStore, onClick = { storeResult = null; storeDraft = null }) { Text("Cancel") }
            },
        )
    }
    renameDraft?.let { draft ->
        AlertDialog(
            onDismissRequest = { if (!renaming) renameDraft = null },
            title = { Text("Rename game") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Change the name this computer uses for the game.")
                    OutlinedTextField(
                        value = draft, onValueChange = { renameDraft = it }, enabled = !renaming,
                        singleLine = true, label = { Text("Game name") },
                    )
                    renameResult?.let { AnswerMessage(it) }
                }
            },
            confirmButton = {
                TextButton(enabled = !renaming && draft.isNotBlank(), onClick = {
                    renaming = true
                    scope.launch {
                        try {
                            val renamed = connection.callForGeneration(detailGeneration) { renameGame(id, draft.trim()) }
                            if (renamed is Answer.Ok) {
                                reload()
                                connection.refreshGames(detailGeneration)
                                renameDraft = null
                            } else renameResult = renamed
                        } finally { renaming = false }
                    }
                }) { Text(if (renaming) "Saving…" else "Save name") }
            },
            dismissButton = { TextButton(enabled = !renaming, onClick = { renameDraft = null }) { Text("Cancel") } },
        )
    }
    notesDraft?.let { draft ->
        AlertDialog(
            onDismissRequest = { if (!savingNotes) notesDraft = null },
            title = { Text("Game notes") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Saved in this computer's record of the game.")
                    OutlinedTextField(draft, { notesDraft = it }, enabled = !savingNotes,
                        label = { Text("Notes") }, minLines = 4, maxLines = 10, modifier = Modifier.fillMaxWidth())
                    notesResult?.let { AnswerMessage(it) }
                }
            },
            confirmButton = {
                TextButton(enabled = !savingNotes, onClick = {
                    scope.launch {
                        savingNotes = true
                        try {
                            val answer = connection.callForGeneration(detailGeneration) { saveNotes(id, draft) }
                            notesResult = answer
                            if (answer is Answer.Ok) {
                                notesDraft = null
                                reload()
                                connection.refreshGames(detailGeneration)
                            }
                        } finally { savingNotes = false }
                    }
                }) { Text(if (savingNotes) "Saving…" else "Save") }
            },
            dismissButton = { TextButton(enabled = !savingNotes, onClick = { notesDraft = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun GameScreenshotsDialog(connection: PythiaConnection, backendGeneration: Long, gameId: String, onClose: () -> Unit) {
    var gallery by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    var retry by remember(connection, gameId) { mutableIntStateOf(0) }
    var position by remember(connection, gameId) { mutableIntStateOf(0) }
    var requestedUri by remember(connection, gameId) { mutableStateOf<String?>(null) }
    fun screenshotRows(answer: Answer?) = answer.rows("screenshots").filter { it["index"]?.text()?.toLongOrNull() != null }
    LaunchedEffect(connection, gameId, retry) {
        val loaded = connection.callForGeneration(backendGeneration) { getGameArtList(gameId).asAnswer() }
        if (loaded is Answer.Ok) {
            val rows = screenshotRows(loaded)
            val previous = requestedUri?.let { uri -> rows.indexOfFirst { it["uri"]?.text() == uri } } ?: -1
            position = if (previous >= 0) previous else position.coerceAtMost(rows.lastIndex.coerceAtLeast(0))
            requestedUri = null
        }
        gallery = loaded
    }
    val screenshots = screenshotRows(gallery)
    val current = screenshots.getOrNull(position)
    val index = current?.get("index")?.text()?.toLongOrNull()
    fun refreshGallery() {
        if (gallery is Answer.Ok) requestedUri = current?.get("uri")?.text()?.takeIf(String::isNotBlank)
        gallery = null
        retry++
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Screenshots") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (val loaded = gallery) {
                    null -> LoadingStatus("Finding screenshots…")
                    is Answer.Ok -> if (index == null) {
                        Text("No screenshots are available on this computer.")
                    } else {
                        val label = "Screenshot ${position + 1} of ${screenshots.size}"
                        Text(label)
                        if (screenshots.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(enabled = position > 0, onClick = { position-- }) { Text("Previous") }
                            TextButton(enabled = position < screenshots.lastIndex, onClick = { position++ }) { Text("Next") }
                        }
                        GameCover(
                            connection, backendGeneration, gameId, role = "screenshot:$index", imageLabel = label,
                            expectedUri = current?.get("uri")?.text()?.takeIf(String::isNotBlank),
                            onGalleryChanged = ::refreshGallery,
                        )
                    }
                    else -> {
                        AnswerMessage(loaded)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = {
            TextButton(enabled = gallery != null, onClick = ::refreshGallery) { Text(if (gallery == null || gallery is Answer.Ok) "Refresh" else "Try again") }
        },
    )
}

@Composable
private fun EngineCompatibilityDialog(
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
        AlertDialog(
            onDismissRequest = { if (!starting) target = null },
            title = { Text("Add $platformToPrepare support?") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("The engine plugin adds runtime files to the game folder.")
                    if (path.isNotBlank()) Text(path)
                    if (starting) LoadingStatus("Starting preparation…")
                    failure?.let {
                        AnswerMessage(it)
                        TextButton(onClick = {
                            onClose()
                            onActivity()
                        }) { Text("View Activity") }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !starting, onClick = prepare@{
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
                }) { Text("Add support") }
            },
            dismissButton = {
                TextButton(enabled = !starting, onClick = { target = null }) { Text("Cancel") }
            },
        )
        return
    }
    AlertDialog(
        onDismissRequest = { if (!starting) onClose() },
        title = { Text("Engine compatibility") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (val loaded = report) {
                    null -> item { LoadingStatus("Checking engine compatibility…") }
                    is Answer.Ok -> {
                        val engine = loaded.fields["engine"]?.text()
                        val platforms = loaded.fields["platforms"] as? JsonObject
                        val path = loaded.fields["path"]?.text().orEmpty()
                        item {
                            Text(when {
                                loaded.fields["installed"]?.text() == "false" -> "This game has no install on this computer."
                                engine.isNullOrBlank() -> "No engine plugin matched this install."
                                platforms.isNullOrEmpty() -> "$engine does not provide a platform report."
                                else -> engine
                            })
                            if (engine.isNullOrBlank() && path.isNotBlank()) {
                                TextButton(enabled = !starting, onClick = rescan@{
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
                                }) { Text("Rescan game folder") }
                                if (starting) LoadingStatus("Starting rescan…")
                                failure?.let { AnswerMessage(it) }
                            }
                        }
                        items(platforms?.entries.orEmpty().toList(), key = { it.key }) { (platform, entry) ->
                            val status = entry as? JsonObject ?: return@items
                            val requirements = (status["requires"] as? JsonArray).orEmpty().map { it.text() }.filter { it.isNotBlank() }
                            Column {
                                Text(platform, style = MaterialTheme.typography.titleSmall)
                                Text(when {
                                    status["supported"]?.text() == "true" && status["native"]?.text() == "true" -> "Runs natively"
                                    status["supported"]?.text() == "true" -> "Supported"
                                    requirements.isNotEmpty() -> requirements.joinToString(", ")
                                    else -> "Unavailable for this install"
                                })
                                if (
                                    status["supported"]?.text() != "true" && status["fixable"]?.text() == "true" &&
                                    path.isNotBlank()
                                ) {
                                    TextButton(onClick = {
                                        failure = null
                                        target = platform to path
                                    }) { Text("Add $platform support…") }
                                }
                            }
                        }
                    }
                    else -> item {
                        AnswerMessage(loaded)
                        TextButton(onClick = { report = null; retry++ }) { Text("Try again") }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !starting, onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun GameManagerDialog(connection: PythiaConnection, gameId: String, onClose: () -> Unit) {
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
    AlertDialog(
        onDismissRequest = { if (!opening) onClose() },
        title = { Text("Open in game manager") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    when (val loaded = lookup) {
                        null -> LoadingStatus("Finding game managers…")
                        is Answer.Ok -> Text(if (managers.isEmpty()) {
                            "No game manager was found for this game."
                        } else {
                            "Choose a game manager to open it in a separate application."
                        })
                        else -> {
                            AnswerMessage(loaded)
                            TextButton(onClick = { lookup = null; retry++ }) { Text("Try again") }
                        }
                    }
                }
                items(managers) { manager ->
                    val managerId = manager.getValue("manager_id").text() ?: return@items
                    val name = manager["manager_name"]?.text().orEmpty().ifBlank { managerId }
                    val available = manager["available"]?.text() == "true"
                    TextButton(enabled = available && !opening && outcome !is Answer.Ok, onClick = {
                        opening = true
                        outcome = null
                        scope.launch {
                            try {
                                outcome = connection.call { openInManager(gameId, managerId) }
                            } finally { opening = false }
                        }
                    }) { Text(if (available) "Open $name" else "$name unavailable") }
                }
                item {
                    if (opening) LoadingStatus("Requesting game manager…")
                    outcome?.let { AnswerMessage(it, "Game manager launch requested.") }
                }
            }
        },
        confirmButton = { TextButton(enabled = !opening, onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun FoldersPage(connection: PythiaConnection, backendGeneration: Long?, onActivity: () -> Unit) {
    var answer by remember(connection) { mutableStateOf<Answer?>(null) }
    var lastFolders by remember(connection) { mutableStateOf<Answer.Ok?>(null) }
    var result by remember { mutableStateOf<Answer?>(null) }
    var path by remember { mutableStateOf("") }
    var roms by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var success by remember { mutableStateOf("") }
    var working by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    var reviewingDuplicates by remember { mutableStateOf(false) }
    var exportingLibrary by remember { mutableStateOf(false) }
    var reviewingStoreInstalls by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var retry by remember(connection) { mutableStateOf(0) }
    val viewRevisions by connection.viewRevisions.collectAsState()
    val foldersChanged = viewRevisions["libraryFoldersChanged"]
    val folderList = rememberLazyListState()
    fun refreshFolders() {
        answer = null
        retry++
    }
    LaunchedEffect(connection, retry, foldersChanged) {
        answer = null
        val loaded = connection.callForGeneration(backendGeneration) { getLibraryFolders() }
        if (loaded is Answer.Ok) lastFolders = loaded
        answer = loaded
    }
    LazyColumn(state = folderList, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Library folders", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { importing = true }) { Text("Add a single game…") }
            TextButton(onClick = onActivity) { Text("Review game matches in Activity") }
            TextButton(onClick = { reviewingDuplicates = true }) { Text("Find possible duplicates…") }
            TextButton(onClick = { exportingLibrary = true }) { Text("Export library report…") }
            TextButton(onClick = { reviewingStoreInstalls = true }) { Text("Review store installations…") }
            TextButton(enabled = !busy, onClick = scanStores@{
                if (busy) return@scanStores
                busy = true
                working = "Starting store scan…"
                result = null
                scope.launch {
                    try {
                        val started = connection.callForGeneration(backendGeneration) { startStoreScan() }
                        if (started is Answer.Ok) onActivity() else result = started
                    } finally { busy = false }
                }
            }) { Text("Find installed store games") }
            LibraryReview(connection, backendGeneration, onActivity)
        }
        item {
            OutlinedTextField(
                path, { path = it }, enabled = !busy, singleLine = true,
                label = { Text("Folder path on this computer") }, modifier = Modifier.fillMaxWidth(),
            )
            TextButton(enabled = !busy, onClick = {
                busy = true
                result = null
                working = "Choose a folder in the system dialog…"
                scope.launch {
                    try {
                        when (val picked = connection.callForGeneration(backendGeneration) { pickFolder("Choose a library folder", timeoutMs = 120_000) }) {
                            is Answer.Ok -> picked.fields["value"]?.text()?.takeIf { it.isNotEmpty() }?.let { path = it }
                            else -> result = picked
                        }
                    } finally { busy = false }
                }
            }) { Text("Browse…") }
        }
        item { ToggleRow("Console ROM folder", roms, enabled = !busy, change = { roms = !roms }) }
        item {
            Button(enabled = path.isNotBlank() && !busy, onClick = add@{
                if (busy || path.isBlank()) return@add
                val folderPath = path
                val folderKind = if (roms) "roms" else "games"
                busy = true
                result = null
                working = "Adding folder…"
                success = if (roms) "Console ROM folder added." else "Folder added. Games are being scanned."
                scope.launch {
                    try {
                        val added = connection.callForGeneration(backendGeneration) { addLibraryFolder(folderPath, folderKind) }
                        result = added
                        if (added is Answer.Ok) {
                            if (added.fields["already_tracked"]?.text() == "true") {
                                success = "This folder is already tracked under that type."
                            }
                            path = ""
                            refreshFolders()
                            connection.refreshGames(backendGeneration)
                        }
                    } finally { busy = false }
                }
            }) { Text("Add folder") }
        }
        if (busy && working.isNotBlank()) item { LoadingStatus(working) }
        item {
            result?.let { AnswerMessage(it, success) }
            val foldersStatus = answer
            if (foldersStatus == null) {
                LoadingStatus(if (lastFolders == null) "Loading library folders…" else "Refreshing library folders…")
            } else if (foldersStatus !is Answer.Ok) {
                AnswerMessage(foldersStatus)
                if (lastFolders.rows("folders").isNotEmpty()) Text("Showing the last loaded folders.")
            }
            if (foldersStatus != null) {
                TextButton(enabled = !busy, onClick = ::refreshFolders) {
                    Text(if (foldersStatus is Answer.Ok) "Refresh library folders" else "Retry loading folders")
                }
            }
        }
        val folders = lastFolders.rows("folders").distinctBy { row ->
            row["kind"]?.text().orEmpty() to row["path"]?.text().orEmpty()
        }
        if (answer is Answer.Ok && folders.isEmpty()) item { Text("No folders added yet.") }
        itemsIndexed(folders, key = { index, row ->
            val path = row["path"]?.text().orEmpty()
            if (path.isBlank()) "unidentified-folder:$index" else "folder:${row["kind"]?.text().orEmpty()}:$path"
        }) { _, row ->
            val folderPath = row["path"]?.text().orEmpty()
            val folderKind = row["kind"]?.text().orEmpty()
            val present = row["present"]?.text() == "true"
            var folderResult by remember(folderPath) { mutableStateOf<Answer?>(null) }
            var opening by remember(folderPath) { mutableStateOf(false) }
            var stopError by remember(folderPath, folderKind) { mutableStateOf<Answer?>(null) }
            var stopping by remember(folderPath, folderKind) { mutableStateOf(false) }
            Column {
                Text(folderPath.ifBlank { "Folder path unavailable" })
                Text(when {
                    !present -> "Folder is not available on this computer"
                    row["kind"]?.text() == "roms" -> "Console ROMs"
                    else -> "Games"
                })
                TextButton(enabled = present && folderPath.isNotBlank() && !busy && !opening, onClick = {
                    opening = true
                    folderResult = null
                    scope.launch {
                        try { folderResult = connection.callForGeneration(backendGeneration) { openPath(folderPath) } }
                        finally { opening = false }
                    }
                }) { Text("Open folder") }
                if (folderKind == "games") {
                    TextButton(enabled = present && folderPath.isNotBlank() && !busy && !opening && answer is Answer.Ok, onClick = scan@{
                        if (busy || opening || answer !is Answer.Ok) return@scan
                        busy = true
                        folderResult = null
                        working = "Checking the library folder…"
                        scope.launch {
                            try {
                                val checked = connection.callForGeneration(backendGeneration) { checkPath(folderPath, "folder") }
                                if (checked !is Answer.Ok) {
                                    folderResult = checked
                                    return@launch
                                }
                                val reason = checked.fields["reason"]?.text().orEmpty()
                                if (reason.isNotBlank()) {
                                    folderResult = Answer.Error(reason)
                                    return@launch
                                }
                                working = "Starting the library scan…"
                                val started = connection.callForGeneration(backendGeneration) { startLook(folderPath) }
                                if (started is Answer.Ok) folderList.scrollToItem(0) else folderResult = started
                            } finally { busy = false }
                        }
                    }) { Text("Scan to review games") }
                }
                folderResult?.let { AnswerMessage(it) }
                TextButton(enabled = !busy && answer is Answer.Ok && folderPath.isNotBlank() && folderKind in setOf("games", "roms"), onClick = stop@{
                    if (busy || answer !is Answer.Ok) return@stop
                    busy = true
                    stopping = true
                    working = ""
                    stopError = null
                    result = null
                    scope.launch {
                        try {
                            val removed = connection.callForGeneration(backendGeneration) { removeLibraryFolder(folderPath, folderKind) }
                            if (removed is Answer.Ok) {
                                success = "Folder is no longer tracked. Its files remain in place."
                                result = removed
                                refreshFolders()
                            } else stopError = removed
                        } finally {
                            stopping = false
                            busy = false
                        }
                    }
                }) { Text("Stop tracking folder") }
                if (stopping) LoadingStatus("Stopping tracking…")
                stopError?.let { AnswerMessage(it) }
            }
        }
        item { Text("Stopping tracking leaves the folder, its files and games already added untouched.") }
    }
    if (importing) AddGameDialog(connection, backendGeneration, onClose = { importing = false }, onActivity = onActivity)
    if (exportingLibrary) ExportReportDialog(connection, backendGeneration, diagnostics = false, onClose = { exportingLibrary = false })
    if (reviewingStoreInstalls) StoreInstallReviewDialog(connection, backendGeneration, onClose = { reviewingStoreInstalls = false })
    if (reviewingDuplicates) DuplicateReviewDialog(connection, backendGeneration, onClose = { reviewingDuplicates = false }, onActivity = onActivity)
}

@Composable
internal fun AddGameDialog(
    connection: PythiaConnection,
    backendGeneration: Long?,
    onClose: () -> Unit,
    onActivity: () -> Unit,
    detectedPath: String? = null,
) {
    var path by remember(detectedPath) { mutableStateOf(detectedPath.orEmpty()) }
    var result by remember { mutableStateOf<Answer?>(null) }
    var busy by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun browse(folder: Boolean) {
        if (busy) return
        working = if (folder) "Choose a folder in the system dialog…" else "Choose an archive in the system dialog…"
        busy = true
        result = null
        scope.launch {
            try {
                val picked = connection.callForGeneration(backendGeneration) {
                    if (folder) pickFolder("Choose a game folder", timeoutMs = 120_000)
                    else pickFile("Choose a game archive", timeoutMs = 120_000)
                }
                if (picked is Answer.Ok) {
                    picked.fields["value"]?.text()?.takeIf { it.isNotEmpty() }?.let { path = it }
                } else result = picked
            } finally { busy = false }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Add a single game") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (detectedPath == null) "Choose an installed game folder or a downloaded archive. Pythia unpacks archives beside the original file."
                    else "Review the folder or archive before adding it to your library. Pythia unpacks archives beside the original file.",
                )
                OutlinedTextField(
                    value = path, onValueChange = { path = it; result = null },
                    singleLine = detectedPath == null,
                    maxLines = if (detectedPath == null) 1 else 3,
                    enabled = !busy,
                    readOnly = detectedPath != null,
                    label = { Text("Folder or archive path") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (detectedPath == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !busy, onClick = { browse(true) }) { Text("Choose folder") }
                    TextButton(enabled = !busy, onClick = { browse(false) }) { Text("Choose archive") }
                }
                if (busy) LoadingStatus(working)
                result?.let { AnswerMessage(it) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && path.isNotBlank(), onClick = add@{
                if (busy || path.isBlank()) return@add
                val requestedPath = detectedPath ?: path.trim()
                working = "Checking the game path…"
                busy = true
                result = null
                scope.launch {
                    try {
                        val checked = connection.callForGeneration(backendGeneration) { checkPath(requestedPath, "game") }
                        if (checked !is Answer.Ok) {
                            result = checked
                            return@launch
                        }
                        val reason = checked.fields["reason"]?.text().orEmpty()
                        if (reason.isNotBlank()) {
                            result = Answer.Error(reason)
                            return@launch
                        }
                        working = "Adding game…"
                        val started = connection.callForGeneration(backendGeneration) { startOnboard(requestedPath) }
                        if (started is Answer.Ok) {
                            onClose()
                            onActivity()
                        } else result = started
                    } finally { busy = false }
                }
            }) { Text("Add game") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun ActivityPage(connection: PythiaConnection, backendGeneration: Long, onViewUpdates: () -> Unit) {
    var intake by remember(connection) { mutableStateOf<Answer?>(null) }
    var review by remember(connection) { mutableStateOf<JsonObject?>(null) }
    var submittedReview by remember(connection) { mutableStateOf<String?>(null) }
    var inspectedJob by remember(connection) { mutableStateOf<String?>(null) }
    var copiedFolderToImport by remember(connection) { mutableStateOf<String?>(null) }
    var pendingClearJobs by remember(connection) { mutableStateOf<List<String>?>(null) }
    var jobQuery by remember(connection) { mutableStateOf("") }
    var answer by remember(connection) { mutableStateOf<Answer?>(null) }
    var result by remember(connection) { mutableStateOf<Answer?>(null) }
    var working by remember(connection) { mutableStateOf<String?>(null) }
    val busy = working != null
    var jobsRefresh by remember(connection) { mutableIntStateOf(0) }
    var intakeRefresh by remember(connection) { mutableIntStateOf(0) }
    var jobsError by remember(connection) { mutableStateOf<Answer?>(null) }
    var jobFeedback by remember(connection) { mutableStateOf<Pair<String, Answer>?>(null) }
    var workingJob by remember(connection) { mutableStateOf<String?>(null) }
    var intakeError by remember(connection) { mutableStateOf<Answer?>(null) }
    var retryingJobs by remember(connection) { mutableStateOf(false) }
    var retryingIntake by remember(connection) { mutableStateOf(false) }
    val scope = androidx.compose.runtime.key(connection) { rememberCoroutineScope() }
    LaunchedEffect(connection, jobsRefresh) {
        connection.viewRevisions
            .map { it["jobsChanged"] }
            .distinctUntilChanged()
            .conflate()
            .collect {
                val snapshot = connection.callForGeneration(backendGeneration) { getJobs() }
                jobsError = snapshot.takeUnless { it is Answer.Ok }
                if (snapshot is Answer.Ok) answer = snapshot
                retryingJobs = false
            }
    }
    LaunchedEffect(connection, intakeRefresh) {
        connection.viewRevisions
            .map { it["intakeChanged"] }
            .distinctUntilChanged()
            .conflate()
            .collect {
                val snapshot = connection.callForGeneration(backendGeneration) { getIntake() }
                intakeError = snapshot.takeUnless { it is Answer.Ok }
                if (snapshot is Answer.Ok) intake = snapshot
                retryingIntake = false
            }
    }
    val (activeJobs, finishedJobs) = answer.rows("jobs").partition { it["state"]?.text() == "running" }
    val jobs = activeJobs + finishedJobs
    val decisions = intake.rows("decisions").mapNotNull { decision ->
        decision["path"]?.text()?.takeIf { it.isNotBlank() }?.let { it to decision }
    }.distinctBy { it.first }
    val decisionsByPath = decisions.toMap()
    fun statusLabel(job: JsonObject): String {
        val state = job["state"]?.text()
        return when {
            state == "failed" -> "Failed"
            job["cancelled"]?.text() == "true" -> "Cancelled"
            state == "done" -> "Completed"
            state == "running" && job["stopping"]?.text() == "true" -> "Stopping…"
            state == "running" && job["review_path"]?.text()?.isNotBlank() == true -> "Waiting for review"
            state == "running" -> "Running"
            else -> state.orEmpty()
        }
    }
    val query = jobQuery.trim()
    val visibleJobs = if (query.isEmpty()) jobs else jobs.filter { job ->
        statusLabel(job).contains(query, ignoreCase = true) || listOf("title", "detail", "summary", "state").any { field ->
            job[field]?.text()?.contains(query, ignoreCase = true) == true
        }
    }
    fun runJobAction(message: String, jobId: String? = null, action: suspend () -> Answer) {
        if (working != null) return
        working = message
        workingJob = jobId
        result = null
        jobFeedback = null
        scope.launch {
            try {
                val outcome = action()
                if (jobId == null) result = outcome else jobFeedback = jobId to outcome
                jobsRefresh++
            } finally {
                working = null
                workingJob = null
            }
        }
    }
    fun clearJobs(ids: List<String>) {
        if (ids.isEmpty()) return
        val selected = JsonArray(ids.map { JsonPrimitive(it) })
        runJobAction("Clearing finished jobs…") { connection.callForGeneration(backendGeneration) { clearSelectedFinishedJobs(selected) } }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Activity", style = MaterialTheme.typography.titleLarge) }
        item {
            val checkingUpdates = jobs.any { it["kind"]?.text() == "updates" && it["state"]?.text() == "running" }
            TextButton(enabled = !busy && !checkingUpdates && answer is Answer.Ok, onClick = {
                runJobAction("Requesting an update check…") { connection.callForGeneration(backendGeneration) { checkUpdates() } }
            }) { Text(if (checkingUpdates) "Checking F95zone for updates…" else "Check F95zone for updates") }
            TextButton(onClick = onViewUpdates) { Text("View games with updates") }
        }
        submittedReview?.let { name ->
            item {
                Text(
                    "Review submitted for $name.",
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (decisions.isNotEmpty()) {
            item { Text("Games to review", style = MaterialTheme.typography.titleMedium) }
            items(decisions, key = { "review:${it.first}" }) { (path, decision) ->
                TextButton(enabled = intakeError == null, onClick = { submittedReview = null; review = decision }) {
                    Text(decision["name"]?.text()?.takeIf { it.isNotBlank() } ?: path)
                }
            }
        }
        item { TextButton(enabled = !busy && !retryingJobs && jobsError == null && finishedJobs.any { it["state"]?.text() in listOf("done", "failed") }, onClick = {
            if (!busy && !retryingJobs && jobsError == null) {
                val ids = finishedJobs.mapNotNull { it["id"]?.text()?.takeIf(String::isNotBlank) }
                if (finishedJobs.any { it["state"]?.text() == "failed" && it["copied_imported"]?.text() != "true" && !it["copied_folder"]?.text().isNullOrBlank() }) {
                    pendingClearJobs = ids
                } else {
                    clearJobs(ids)
                }
            }
        }) { Text("Clear all finished jobs") } }
        item {
            if (workingJob == null || visibleJobs.none { it["id"]?.text() == workingJob }) {
                working?.let { LoadingStatus(it) }
            }
            jobFeedback?.takeIf { (id, _) -> visibleJobs.none { it["id"]?.text() == id } }?.let { (_, outcome) ->
                val stopping = (outcome as? Answer.Ok)?.fields?.get("stopping")?.text() == "true"
                AnswerMessage(outcome, if (stopping) "Cancellation requested." else null)
            }
            if ((answer == null && jobsError == null) || (intake == null && intakeError == null)) {
                LoadingStatus("Loading activity…")
            }
            if (jobsError != null && answer != null) Text("Showing the last loaded jobs.")
            if (intakeError != null && intake != null) Text("Showing the last loaded games to review.")
            if (retryingJobs || retryingIntake) LoadingStatus("Refreshing activity…")
            if (!retryingJobs) jobsError?.let { AnswerMessage(it) }
            if (!retryingIntake) intakeError?.let { AnswerMessage(it) }
            if (jobsError != null || intakeError != null) {
                TextButton(enabled = !busy && !retryingJobs && !retryingIntake, onClick = retry@{
                    if (retryingJobs || retryingIntake) return@retry
                    if (jobsError != null) {
                        retryingJobs = true
                        jobsRefresh++
                    }
                    if (intakeError != null) {
                        retryingIntake = true
                        intakeRefresh++
                    }
                }) { Text("Retry loading activity") }
            }
            result?.let {
                val fields = (it as? Answer.Ok)?.fields
                val cleared = fields?.get("cleared")?.text()?.toIntOrNull()
                val message = when (cleared) {
                    null -> null
                    0 -> "There were no finished jobs to clear."
                    1 -> "Cleared 1 finished job."
                    else -> "Cleared $cleared finished jobs."
                }
                AnswerMessage(it, message)
            }
        }
        if (jobs.isNotEmpty()) item {
            OutlinedTextField(
                value = jobQuery, onValueChange = { jobQuery = it }, singleLine = true,
                label = { Text("Search jobs") }, modifier = Modifier.fillMaxWidth(),
            )
        }
        if (answer is Answer.Ok && visibleJobs.isEmpty()) {
            item { Text(if (jobs.isEmpty()) "No jobs yet." else "No jobs match your search.") }
        }
        itemsIndexed(visibleJobs, key = { index, row ->
            row["id"]?.text()?.takeIf { it.isNotBlank() }?.let { "job:$it" } ?: "unidentified-job:$index"
        }) { _, row ->
            val id = row["id"]?.text().orEmpty()
            val state = row["state"]?.text()
            Column {
                Text(row["title"]?.text() ?: row["label"]?.text() ?: "Job")
                Text(statusLabel(row), color = if (state == "failed") MaterialTheme.colorScheme.error else LocalContentColor.current)
                val pendingReview = row["review_path"]?.text()?.let { decisionsByPath[it] }
                if (state == "running" && intakeError == null && pendingReview != null) {
                    TextButton(onClick = { submittedReview = null; review = pendingReview }) { Text("Review game match") }
                }
                row["detail"]?.text()?.takeIf { it.isNotBlank() }?.let { Text(it) }
                val percent = row["progress_percent"]?.text()?.toIntOrNull()?.takeIf { it in 0..100 }
                if (state == "running" && percent != null) {
                    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                }
                if (workingJob == id) working?.let { LoadingStatus(it) }
                row["summary"]?.text()?.takeIf { it.isNotBlank() }?.let { Text(it) }
                val copiedFolder = row["copied_folder"]?.text()?.takeIf(String::isNotBlank)
                if (state == "failed" && copiedFolder != null) {
                    Text("Copied to")
                    SelectionContainer { Text(copiedFolder) }
                    TextButton(enabled = !busy, onClick = {
                        runJobAction("Opening copied folder…", jobId = id) {
                            connection.callForGeneration(backendGeneration) { openPath(copiedFolder) }
                        }
                    }) { Text("Open copied folder") }
                    if (row["copied_imported"]?.text() == "true") Text("Added to the library later.")
                    else TextButton(onClick = { copiedFolderToImport = copiedFolder }) { Text("Add copied folder…") }
                }
                val hasLog = (row["log"] as? JsonArray)?.isNotEmpty() == true
                if (id.isNotBlank() && (state == "running" || state == "failed" || hasLog)) {
                    TextButton(onClick = { inspectedJob = id }) {
                        Text(if (state == "failed" && !hasLog) "View job details" else "View job log")
                    }
                }
                if (state == "running" && id.isNotBlank() && row["stopping"]?.text() != "true" && row["cancellable"]?.text() == "true") TextButton(enabled = !busy && jobsError == null && !retryingJobs, onClick = {
                    if (jobsError == null && !retryingJobs) {
                        runJobAction("Requesting cancellation…", jobId = id) { connection.callForGeneration(backendGeneration) { cancelJob(id).asAnswer() } }
                    }
                }) { Text("Cancel") }
                jobFeedback?.takeIf { it.first == id }?.let { (_, answer) ->
                    val stopping = (answer as? Answer.Ok)?.fields?.get("stopping")?.text() == "true"
                    if (!stopping || state == "running") {
                        AnswerMessage(answer, if (stopping) "Cancellation requested." else null)
                    }
                }
            }
        }
    }
    pendingClearJobs?.let { ids ->
        AlertDialog(
            onDismissRequest = { pendingClearJobs = null },
            title = { Text(if (ids.size == 1) "Clear 1 finished job?" else "Clear ${ids.size} finished jobs?") },
            text = { Text("This removes the Add copied folder shortcuts from Activity. The copied files stay on disk and can still be added from Library.") },
            confirmButton = {
                TextButton(enabled = !busy && !retryingJobs && jobsError == null, onClick = {
                    if (!busy && !retryingJobs && jobsError == null) {
                        pendingClearJobs = null
                        clearJobs(ids)
                    }
                }) { Text("Clear finished jobs") }
            },
            dismissButton = { TextButton(onClick = { pendingClearJobs = null }) { Text("Cancel") } },
        )
    }
    copiedFolderToImport?.let { folder ->
        AddGameDialog(connection, backendGeneration, onClose = { copiedFolderToImport = null }, onActivity = { jobsRefresh++ }, detectedPath = folder)
    }
    val inspected = jobs.firstOrNull { inspectedJob != null && it["id"]?.text() == inspectedJob }
    if (inspectedJob != null) {
        val lines = (inspected?.get("log") as? JsonArray).orEmpty()
        val running = inspected?.get("state")?.text() == "running"
        AlertDialog(
            onDismissRequest = { inspectedJob = null },
            title = { Text(inspected?.get("title")?.text().orEmpty().ifBlank { "Job log" }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (retryingJobs) LoadingStatus("Refreshing job log…")
                    else jobsError?.let { AnswerMessage(it) }
                    if (inspected != null) {
                        Text(statusLabel(inspected), style = MaterialTheme.typography.titleSmall)
                        inspected["summary"]?.text()?.takeIf { it.isNotBlank() }?.let { summary ->
                            SelectionContainer { Text(summary) }
                        }
                    }
                    if (inspected?.get("log_truncated")?.text() == "true") {
                        Text("Showing recent log entries. See Diagnostics for the full application log.")
                    }
                    if (inspected == null) {
                        if (!retryingJobs && jobsError == null) Text("This job is no longer in Activity.")
                    } else if (lines.isEmpty()) {
                        Text("This job has no log entries yet.")
                    } else {
                        SelectionContainer {
                            LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(lines) { line -> Text(line.text()) }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                if (running || jobsError != null || retryingJobs) {
                    TextButton(enabled = !retryingJobs, onClick = {
                        if (!retryingJobs) {
                            retryingJobs = true
                            jobsRefresh++
                        }
                    }) { Text("Refresh log") }
                }
            },
            confirmButton = { TextButton(onClick = { inspectedJob = null }) { Text("Close") } },
        )
    }
    review?.let { decision ->
        val path = decision["path"]?.text()
        val current = path?.let { decisionsByPath[it] }
        val withdrawn = intake is Answer.Ok && current == null
        IntakeDecisionDialog(
            connection, backendGeneration, current ?: decision, withdrawn,
            refreshError = intakeError,
            onRefresh = { intakeRefresh++ },
            onClose = { review = null },
            onUnavailable = { intakeRefresh++ },
            onResolved = {
                submittedReview = (current ?: decision)["name"]?.text().orEmpty().ifBlank { "this game" }
                review = null
                intakeRefresh++
                jobsRefresh++
            },
        )
    }
}

@Composable
private fun IntakeDecisionDialog(
    connection: PythiaConnection,
    backendGeneration: Long,
    decision: JsonObject,
    withdrawn: Boolean,
    refreshError: Answer?,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
    onUnavailable: () -> Unit,
    onResolved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Answer?>(null) }
    val path = decision["path"]?.text().orEmpty()
    val candidates = (decision["candidates"] as? JsonObject)?.get("suggested") as? JsonArray
    fun resolve(gameId: String? = null) {
        if (busy || withdrawn || refreshError != null) return
        busy = true
        result = null
        val choice = buildJsonObject {
            put("action", if (gameId == null) "new" else "link")
            if (gameId != null) put("game_id", gameId)
        }
        scope.launch {
            try {
                val answer = connection.callForGeneration(backendGeneration) { resolveDecision(path, choice) }
                if (answer is Answer.Ok) {
                    onResolved()
                } else {
                    result = answer
                    if (answer is Answer.Unavailable) onUnavailable()
                }
            } finally { busy = false }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Review game match") },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    decision["name"]?.text()?.takeIf(String::isNotBlank)?.let {
                        Text(it, style = MaterialTheme.typography.titleMedium)
                    }
                    Text(path)
                    decision["version_label"]?.text()?.takeIf(String::isNotBlank)?.let { Text("Detected version $it") }
                    Text(if (withdrawn) "This game no longer needs review." else "Keep this as a new game or link it as a version of an existing game.")
                    if (!withdrawn) result?.let { AnswerMessage(it) }
                    if (refreshError != null) {
                        Text("Couldn’t refresh this review.")
                        TextButton(enabled = !busy, onClick = onRefresh) { Text("Retry loading review") }
                    }
                }
                if (!withdrawn) {
                    val choices = candidates.orEmpty().mapNotNull { candidate ->
                        val row = candidate as? JsonObject ?: return@mapNotNull null
                        val id = row["game_id"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                        id to row["canonical_name"]?.text().orEmpty().ifBlank { id }
                    }.distinctBy { it.first }
                    items(choices, key = { it.first }) { (id, name) ->
                        TextButton(enabled = !busy && refreshError == null, onClick = { resolve(id) }) { Text("Link to $name") }
                    }
                }
            }
        },
        confirmButton = {
            if (busy) LoadingStatus("Submitting review…")
            else TextButton(enabled = !withdrawn && refreshError == null, onClick = { resolve() }) { Text("Keep as new") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text(if (withdrawn) "Close" else "Decide later") } },
    )
}

@Composable
internal fun AnswerMessage(answer: Answer?, success: String? = null) {
    when (answer) {
        null -> LoadingStatus("Loading…")
        is Answer.Ok -> if (success != null) Text(success, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        is Answer.Error -> Text(answer.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
        is Answer.Unavailable -> Text(answer.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        is Answer.Pending -> LoadingStatus()
    }
}

private fun JsonElement?.catalogText(): String = when (this) {
    is JsonPrimitive -> contentOrNull.orEmpty().trim()
    is JsonArray -> map { it.text().trim() }.filter { it.isNotEmpty() }.joinToString(", ")
    else -> ""
}

internal fun JsonElement.text(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun playHistorySummary(count: Long, hours: Double): String {
    val plays = when (count) {
        0L -> "No recorded launches"
        1L -> "Played once"
        else -> "Played ${ValueFormat.count(count)} times"
    }
    if (!hours.isFinite() || hours <= 0) return plays
    val minutes = (hours * 60).roundToLong()
    val time = when {
        minutes == 0L -> "under 1 min"
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} hr"
        else -> "${minutes / 60} hr ${minutes % 60} min"
    }
    return "$plays · $time"
}
