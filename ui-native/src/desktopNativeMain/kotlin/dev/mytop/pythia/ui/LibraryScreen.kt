package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import dev.droidtop.library.theme.EsDeThemeView
import dev.droidtop.library.theme.EsDeTransitionAnimation
import dev.droidtop.library.theme.EsDeViewTransition
import dev.droidtop.library.theme.primaryListElement
import dev.droidtop.library.theme.strOrNull
import dev.droidtop.shell.gamepad.theme.EsDeAnimatedViews
import dev.droidtop.shell.gamepad.theme.EsDeSingleViewTransition
import dev.droidtop.shell.gamepad.theme.rememberEsDeViewSnapshot
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.theme.menuMoveSound
import dev.droidtop.shell.gamepad.theme.helpRowSlot
import dev.droidtop.shell.gamepad.theme.handleEsDeGameListFaceAction
import dev.droidtop.shell.gamepad.theme.gameSelectorSpecs
import dev.droidtop.shell.gamepad.theme.EsDeGameSelections
import dev.droidtop.shell.gamepad.theme.EsDeSystemContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.droidtop.shell.gamepad.theme.GameSelector
import dev.droidtop.shell.gamepad.theme.EsDeViewLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GamingSearch
import dev.droidtop.library.integrations.SearchRank
import dev.droidtop.lib.ui.format.gamingLibrarySort
import dev.droidtop.lib.ui.format.ValueFormat
import dev.droidtop.shell.gamepad.esDeHelpRowOwner
import dev.droidtop.shell.gamepad.GamingDetailSurface
import dev.droidtop.shell.gamepad.GamingDetailTransition
import dev.droidtop.shell.gamepad.blockGamingPageInput
import dev.droidtop.shell.gamepad.ActionRow
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.input.onPad
import dev.droidtop.shell.gamepad.input.ShellMenuState
import dev.droidtop.shell.gamepad.input.ShellMenus
import dev.droidtop.shell.gamepad.input.GamingShellMenuOverlays
import dev.droidtop.shell.gamepad.input.gamingShellShortcuts
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.GamingSearchPanel
import dev.droidtop.shell.gamepad.gamingSearchMove
import dev.droidtop.shell.gamepad.GamingSearchResultRow
import dev.droidtop.shell.gamepad.GamingSearchField
import dev.droidtop.shell.gamepad.QuickSection
import dev.droidtop.library.settings.ScreensaverContent
import dev.droidtop.library.settings.ScreensaverLook
import dev.droidtop.library.settings.ScreensaverMode
import dev.droidtop.shell.gamepad.GamingIdleScreensaver
import dev.droidtop.shell.gamepad.GamingIdleTimer
import dev.droidtop.shell.gamepad.observeGamingIdlePointer
import dev.droidtop.shell.gamepad.GamingScreensaver
import dev.droidtop.shell.gamepad.GamingScreensaverSettings
import dev.droidtop.shell.gamepad.GamingScreensaverSlide
import dev.droidtop.shell.gamepad.GamingShellFrame
import dev.droidtop.shell.gamepad.GamingLibraryFacet
import dev.droidtop.shell.gamepad.GamingLibraryFilters
import dev.droidtop.shell.gamepad.GamingLibrarySortSheet
import dev.droidtop.shell.gamepad.query.LibrarySortKey
import dev.droidtop.shell.gamepad.query.matchesGamingFacet
import dev.droidtop.shell.gamepad.GamingSortChoice
import dev.droidtop.shell.gamepad.HelpRowClaim
import dev.droidtop.shell.gamepad.HelpRowOwner
import dev.droidtop.shell.gamepad.gamingShellOverlayInput
import dev.droidtop.shell.gamepad.GamingLaunchPresentation
import dev.droidtop.shell.gamepad.gamingLaunchArtwork
import dev.droidtop.shell.gamepad.GamingLaunchFeedback
import dev.droidtop.shell.gamepad.GamingLaunchFeedbackState
import dev.droidtop.shell.gamepad.GamingSection
import dev.droidtop.shell.gamepad.ShellBackStack
import dev.droidtop.shell.gamepad.GamingFocusReturn
import dev.droidtop.shell.gamepad.RestoreGamingFocus
import dev.droidtop.shell.gamepad.ShellPlace
import dev.droidtop.shell.gamepad.adjacentGamingGroup
import dev.droidtop.shell.gamepad.orderGamingSystems
import dev.droidtop.shell.gamepad.Space
import dev.droidtop.shell.gamepad.ShellChip
import dev.droidtop.shell.gamepad.rememberGridPad
import dev.droidtop.shell.gamepad.gridDirection
import dev.droidtop.shell.gamepad.ShoulderStripRegistry
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.requestFocusWhenAttached
import dev.droidtop.shell.gamepad.pc.CardSize
import dev.droidtop.shell.gamepad.pc.GamingEmptyLibrary
import dev.droidtop.shell.gamepad.pc.GamingEmptyLibraryFocus
import dev.droidtop.shell.gamepad.pc.GamingLibraryLoading
import dev.droidtop.shell.gamepad.pc.GamingLibraryEmptyState
import dev.droidtop.shell.gamepad.pc.GamingLibraryControls
import dev.droidtop.shell.gamepad.pc.GamingLibraryGrid
import dev.droidtop.shell.gamepad.pc.gamingLibraryDisplayOptions
import dev.droidtop.shell.gamepad.pc.handleGamingLibraryEntryAction
import dev.droidtop.shell.gamepad.pc.GridFollow
import dev.droidtop.shell.gamepad.pc.GRID_FOLLOW_MS
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.input.activeHintPairs
import dev.droidtop.shell.gamepad.input.SystemBrowserHints
import dev.droidtop.shell.gamepad.input.themedGameListHints
import dev.mytop.pythia.ui.backend.Card
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import kotlin.math.roundToInt

private val desktopLibrarySorts = listOf(
    LibrarySortKey.NAME,
    LibrarySortKey.RECENT,
    LibrarySortKey.MOST_USED,
    LibrarySortKey.PLAYTIME,
    LibrarySortKey.ADDED,
    LibrarySortKey.YEAR,
)

/** The native library calls the existing core; it never opens game files or guesses an action's result. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun LibraryScreen(
    connection: PythiaConnection,
    startInDiagnostics: Boolean = false,
    startInLibrary: Boolean = false,
    gamingSmoke: GamingSmoke? = null,
    themeBackdrops: Map<String, List<ThemeBackdropLayer>> = emptyMap(),
    themeViews: Map<String, EsDeThemeView> = emptyMap(),
    themeSource: PythiaThemeSource? = null,
    themeTransitions: Map<EsDeViewTransition, EsDeTransitionAnimation> = emptyMap(),
    selectedThemeFile: String? = null,
    selectedThemeLabel: String? = null,
    bundledThemes: Map<String, String> = emptyMap(),
    selectThemeFile: (suspend (String?) -> Answer)? = null,
    // Set when the shared Gaming Mode's Home sent the person here: where to land, and the way back to that Home.
    request: PythiaScreenRequest? = null,
    onSharedHome: PythiaSharedReturn? = null,
) {
    var screensaverMode by remember(connection) { mutableStateOf(ScreensaverMode.OFF) }
    var screensaverLook by remember(connection) { mutableStateOf(ScreensaverLook()) }
    var screensaverSaving by remember(connection) { mutableStateOf(false) }
    var screensaverError by remember(connection) { mutableStateOf<Answer?>(null) }
    val appearance: @Composable () -> Unit = {
        if (selectThemeFile != null) {
            PythiaThemeChooser(connection, selectedThemeFile, selectedThemeLabel, bundledThemes, selectThemeFile)
        }
        val scope = rememberCoroutineScope()
        fun save(change: suspend () -> Answer, apply: () -> Unit) {
            if (screensaverSaving) return
            screensaverSaving = true
            screensaverError = null
            scope.launch {
                try {
                    val result = change()
                    if (result is Answer.Ok) apply() else screensaverError = result
                } finally {
                    screensaverSaving = false
                }
            }
        }

        GamingScreensaverSettings(
            mode = screensaverMode,
            look = screensaverLook,
            saving = screensaverSaving,
            onMode = { mode ->
                if (mode != screensaverMode) {
                    save({ connection.call { setGamingScreensaver(mode.name) } }) { screensaverMode = mode }
                }
            },
            onLook = { look ->
                if (look != screensaverLook) {
                    save({ connection.call { setGamingScreensaverLook(look.content.name, look.dim, look.showName) } }) {
                        screensaverLook = look
                    }
                }
            },
        ) { screensaverError?.let { AnswerMessage(it) } }
    }
    val state by connection.state.collectAsState()
    val libraryScope = rememberCoroutineScope()
    val quickSettings = remember(connection, libraryScope) { PythiaSettingsState(connection, libraryScope) }
    val quickCatalogHost = remember(connection, libraryScope) { pythiaCatalogRendererHost(connection, libraryScope) }
    val quickPanels = remember(connection, quickSettings, gamingSmoke) {
        val walk = gamingSmoke?.takeIf { it.emptyImport }?.let { smoke ->
            PluginCatalogWalk(
                listReady = { uiLog("ui: empty library QAM plugins ready"); smoke.report(GamingSmokeStep.EMPTY_QAM_PLUGINS) },
                detailReady = { uiLog("ui: empty library QAM plugin detail ready"); smoke.report(GamingSmokeStep.EMPTY_QAM_PLUGIN_DETAIL) },
                detailBack = { uiLog("ui: empty library QAM plugin detail back"); smoke.report(GamingSmokeStep.EMPTY_QAM_PLUGIN_BACK) },
            )
        }
        PythiaQuickPanels(connection, quickSettings, walk)
    }
    val libraryFeed = remember(connection, libraryScope) { PythiaGamingLibraryFeed(connection, libraryScope) }
    val readyGames = (state as? PythiaState.Ready)?.games
    val readyLibrary = (readyGames as? TypedAnswer.Ok)?.value
    // Read cards and connection status from the same emission so a refresh keeps the library mounted.
    val libraryCards = libraryFeed.cards(state)
    val gamesVersion = readyLibrary?.version
    val hasSystems = remember(libraryCards) { libraryCards.orEmpty().any { it.systems.isNotEmpty() } }
    var systemNames by remember(connection) { mutableStateOf(emptyMap<String, String>()) }
    var systemNamesFailed by remember(connection) { mutableStateOf(false) }
    var systemNamesRetry by remember(connection) { mutableIntStateOf(0) }
    LaunchedEffect(connection, gamesVersion, hasSystems, systemNamesRetry) {
        systemNamesFailed = false
        if (!hasSystems) return@LaunchedEffect
        val loaded = connection.gameSystems()
        if (loaded is TypedAnswer.Ok) {
            systemNames = loaded.value.systems.associate { it.systemId to it.systemName }
        } else systemNamesFailed = true
    }
    val connected = state is PythiaState.Ready
    var auxiliaryPage by remember { mutableStateOf(request?.page ?: "Diagnostics".takeIf { startInDiagnostics }) }
    var requestedActivityJob by remember(connection) { mutableStateOf<String?>(null) }
    var codePairingRequest by remember(connection, connected) { mutableStateOf<Answer?>(null) }
    var submittingPairingCode by remember(connection, connected) { mutableStateOf(false) }
    val pairingScope = key(connection, connected) { rememberCoroutineScope() }
    var startupConfigRead by remember(connection) { mutableStateOf(false) }
    val gamingNav = remember(connection) {
        ShellBackStack(if (startInLibrary) GamingSection.PC_GAMES else request?.section ?: GamingSection.HOME)
    }
    val route by remember(gamingNav) {
        derivedStateOf { PythiaShellRoute(gamingNav.place, auxiliaryPage) }
    }
    val page by remember(gamingNav) { derivedStateOf { route.page } }
    val homePlace = ShellPlace.Section(GamingSection.HOME)
    fun systemGroup(system: String?): String = system?.let { "system:$it" } ?: "collection:all"
    fun isHomeSystemGroup(key: String): Boolean = key.startsWith("system:") || key == "collection:all"
    fun hasHomeGroup(): Boolean = gamingNav.section == GamingSection.HOME && gamingNav.groupKey != null
    var homeFocusShelfId by remember(connection) { mutableStateOf<String?>(null) }
    val homeShelves = remember(connection) { PythiaHomeShelfState() }
    val selected = gamingNav.detailId
    // A queued shortcut belongs to this connection. Reconnecting must not replay Play.
    var pendingPlayId by remember(connection, connected) { mutableStateOf<String?>(null) }
    var pendingOptionsId by remember(connection, connected) { mutableStateOf<String?>(null) }
    val detailTransition = remember { GamingDetailTransition() }
    val keyboardSmoke = gamingSmoke?.takeIf { it.keyboard }
    var keyboardSystemReturnTarget by remember { mutableStateOf<String?>(null) }
    var keyboardReturnTarget by remember { mutableStateOf<String?>(null) }
    fun closeGame() {
        if (keyboardSmoke != null) keyboardReturnTarget = gamingNav.detailId
        pendingPlayId = null
        pendingOptionsId = null
        detailTransition.reset()
        gamingNav.back()
        auxiliaryPage = null
    }
    fun requestDetailBack() {
        if (detailTransition.leaving) return
        pendingPlayId = null
        pendingOptionsId = null
        detailTransition.requestClose(::closeGame)
    }
    var query by remember { mutableStateOf(TextFieldValue()) }
    var installed by remember { mutableStateOf(false) }
    var favourites by remember { mutableStateOf(false) }
    var updatesOnly by remember { mutableStateOf(false) }
    var unidentifiedOnly by remember { mutableStateOf(false) }
    var platformFilter by remember { mutableStateOf(emptySet<String>()) }
    var systemFilter by remember { mutableStateOf(emptySet<String>()) }
    var storeFilter by remember { mutableStateOf(emptySet<String>()) }
    var runnerFilter by remember { mutableStateOf(emptySet<String>()) }
    var collectionFilter by remember(connection) { mutableStateOf(emptySet<String>()) }
    var collections by remember(connection, connected) { mutableStateOf(emptyList<JsonObject>()) }
    var collectionError by remember(connection, connected) { mutableStateOf<Answer?>(null) }
    var loadingCollections by remember(connection, connected) { mutableStateOf(true) }
    var collectionRefresh by remember(connection) { mutableIntStateOf(0) }
    var managingCollections by remember(connection, connected) { mutableStateOf(false) }
    var sort by remember { mutableStateOf(LibrarySortKey.NAME) }
    var sortReversed by remember { mutableStateOf(false) }
    var filteringLibrary by remember { mutableStateOf(false) }
    var libraryOptionsOpen by remember(page, selected) { mutableStateOf(false) }
    val filterFocus = remember { FocusRequester() }
    var filterFocused by remember { mutableStateOf(false) }
    var restoreFilterFocus by remember { mutableStateOf(false) }
    LaunchedEffect(restoreFilterFocus) {
        if (restoreFilterFocus) {
            requestFocusWhenAttached(filterFocus, "Library filters")
            if (filterFocused && keyboardSmoke != null) {
                uiLog("ui: restored Library filter focus")
                keyboardSmoke?.report(GamingSmokeStep.FILTER_FOCUS)
            }
            restoreFilterFocus = false
        }
    }
    var sortingLibrary by remember { mutableStateOf(false) }
    var restoreSortFocus by remember { mutableStateOf(false) }
    val sortFocus = remember { FocusRequester() }
    fun closeSort() {
        sortingLibrary = false
        restoreSortFocus = true
    }
    LaunchedEffect(restoreSortFocus) {
        if (restoreSortFocus) {
            requestFocusWhenAttached(sortFocus, "Library sort")
            restoreSortFocus = false
        }
    }
    var cardSize by remember(connection) { mutableStateOf(CardSize.STANDARD) }
    var namesUnderImages by remember(connection) { mutableStateOf(true) }
    var savesCardSize by remember(connection) { mutableStateOf(false) }
    var savesNamesUnderImages by remember(connection) { mutableStateOf(false) }
    var savingDisplayPreference by remember(connection) { mutableStateOf(false) }
    var displayPreferenceError by remember(connection) { mutableStateOf<Answer?>(null) }
    fun changeDisplayPreference(persist: Boolean, save: suspend () -> Answer, apply: () -> Unit) {
        if (!startupConfigRead || savingDisplayPreference) return
        displayPreferenceError = null
        if (!persist) {
            apply()
            return
        }
        savingDisplayPreference = true
        pairingScope.launch {
            try {
                val result = save()
                if (result is Answer.Ok) apply() else displayPreferenceError = result
            } finally {
                savingDisplayPreference = false
            }
        }
    }
    val libraryScroll = rememberLazyGridState()
    val libraryPad = rememberGridPad(libraryScroll)
    val searchFocus = remember { FocusRequester() }
    var searchSubmitted by remember(connection) { mutableStateOf(false) }
    var searchFocusRevision by remember(connection) { mutableIntStateOf(0) }
    val emptyLibraryFocus = remember { GamingEmptyLibraryFocus() }
    var importFromEmptyLibrary by remember(connection) { mutableStateOf(false) }
    var emptyImportReturned by remember(connection) { mutableStateOf(false) }
    fun openEmptyLibraryImport() {
        importFromEmptyLibrary = true
        auxiliaryPage = "Folders"
        if (gamingSmoke?.emptyImport == true) {
            uiLog("ui: opened Import from empty library")
            if (emptyImportReturned) gamingSmoke.report(GamingSmokeStep.EMPTY_IMPORT_RETURN)
        }
    }
    var startingStoreDiscovery by remember(connection) { mutableStateOf(false) }
    var storeDiscoveryError by remember(connection) { mutableStateOf<Answer?>(null) }
    fun discoverStoreGames() {
        if (startingStoreDiscovery) return
        startingStoreDiscovery = true
        storeDiscoveryError = null
        libraryScope.launch {
            try {
                val started = connection.call { startStoreScan() }
                if (started is Answer.Ok) {
                    if (page == "Library" && gamingNav.detailId == null) {
                        gamingNav.back()
                        auxiliaryPage = "Activity"
                    }
                } else {
                    storeDiscoveryError = started
                }
            } finally {
                startingStoreDiscovery = false
            }
        }
    }
    val storeDiscoveryLabel = if (startingStoreDiscovery) "Starting store scan…" else "Find installed store games"

    var returnFocus by remember { mutableStateOf<String?>(null) }
    var keyboardSearchTarget by remember { mutableStateOf<String?>(null) }
    var focusedLibraryGame by remember { mutableStateOf<String?>(null) }
    var focusedLibraryCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    fun acknowledgeLibraryFocus(target: String?) {
        if (target == null || returnFocus != target) return
        returnFocus = null
        if (keyboardSmoke != null && keyboardSearchTarget == target) {
            keyboardSearchTarget = null
            uiLog("ui: focused library search result id=$target")
            keyboardSmoke.report(GamingSmokeStep.HOME_SEARCH_RESULT_FOCUS)
        }
        if (keyboardReturnTarget == target && keyboardSmoke != null) {
            keyboardReturnTarget = null
            uiLog("ui: restored game focus id=$target")
            keyboardSmoke?.report(GamingSmokeStep.GAME_FOCUS)
        }
    }
    fun showGameDetail(id: String, origin: Rect?, playNow: Boolean, openOptions: Boolean) {
        // With the shared Gaming Mode up, a game's page is its page there.
        if (onSharedHome != null) return onSharedHome.openGame(id, playNow)
        pendingPlayId = id.takeIf { playNow }
        pendingOptionsId = id.takeIf { openOptions }
        detailTransition.reset(origin)
        gamingNav.rememberFocus(id)
        gamingNav.openDetail(id)
        auxiliaryPage = null
    }
    fun openLibraryGame(id: String, origin: Rect?, playNow: Boolean, openOptions: Boolean = false) {
        returnFocus = id
        if (page != "Library" || !hasHomeGroup()) gamingNav.openSection(GamingSection.PC_GAMES)
        showGameDetail(id, origin, playNow, openOptions)
    }
    LaunchedEffect(request) {
        request?.gameId?.let { openLibraryGame(it, null, playNow = false) }
    }
    if (onSharedHome != null) {
        LaunchedEffect(page) { if (page == "Home") onSharedHome(GamingSection.HOME) }
    }
    // Settings is the shared Gaming Mode's (tracker #1002, Design A): from these screens it goes back to the shared
    // shell at Settings. Pythia's own Settings page is left only for when that shell is not shown (no games yet).
    fun openSettings() {
        if (onSharedHome != null) {
            onSharedHome(GamingSection.SETTINGS)
        } else {
            gamingNav.back()
            auxiliaryPage = "Settings"
        }
    }
    val browseCue = LocalPythiaThemeCue.current
    var favoriteBusy by remember(connection) { mutableStateOf(false) }
    var favoriteResult by remember(connection) { mutableStateOf<Answer?>(null) }
    fun themedGameAction(action: GamepadAction, game: Card): Boolean =
        handleEsDeGameListFaceAction(
            action,
            showInfo = { openLibraryGame(game.id, null, playNow = false) },
            showOptions = { openLibraryGame(game.id, null, playNow = false, openOptions = true) },
            toggleFavorite = toggle@{
                if (favoriteBusy) return@toggle
                favoriteBusy = true
                favoriteResult = null
                libraryScope.launch {
                    try {
                        val answer = connection.call { setFavourite(game.id, !game.favourite) }
                        if (answer is Answer.Ok) {
                            browseCue(UiSound.FAVORITE)
                            connection.refreshGames()
                        } else favoriteResult = answer
                    } finally {
                        favoriteBusy = false
                    }
                }
            },
        )
    var focusSearchOnReturn by remember { mutableStateOf(false) }
    var saveSearch by remember { mutableStateOf("") }
    var saveKeys by remember { mutableStateOf(emptySet<String>()) }
    var downloadFolder by remember(connection) { mutableStateOf("") }
    val gridFollow = remember { GridFollow() }
    val searchClock = remember { kotlin.time.TimeSource.Monotonic.markNow() }
    var search by remember { mutableStateOf("") }
    LaunchedEffect(query.text) {
        delay(GRID_FOLLOW_MS)
        gridFollow.due(searchClock.elapsedNow().inWholeMilliseconds)?.let { search = it }
    }
    var automaticUpdate by remember(connection) { mutableStateOf<Answer.Ok?>(null) }
    var dismissedUpdate by remember(connection) { mutableStateOf<String?>(null) }
    var updateChannelRevision by remember(connection) { mutableIntStateOf(0) }
    LaunchedEffect(connection, connected, updateChannelRevision) {
        if (!connected) {
            automaticUpdate = null
            return@LaunchedEffect
        }
        delay(120_000)
        while (true) {
            val checked = connection.call { getAppUpdate(true, timeoutMs = 180_000) } as? Answer.Ok
            automaticUpdate = checked?.takeIf { it.fields["state"]?.text() == "newer" }
            if (checked?.fields?.get("available")?.text() == "false") break
            delay(6 * 60 * 60 * 1_000L)
        }
    }
    val clearLibraryFilters = {
        gridFollow.flush()
        query = TextFieldValue()
        search = ""
        installed = false
        favourites = false
        updatesOnly = false
        unidentifiedOnly = false
        platformFilter = emptySet()
        systemFilter = emptySet()
        storeFilter = emptySet()
        runnerFilter = emptySet()
        collectionFilter = emptySet()
    }
    val refreshCollections = {
        loadingCollections = true
        collectionRefresh++
        Unit
    }
    LaunchedEffect(connection, connected, collectionRefresh) {
        if (!connected) return@LaunchedEffect
        connection.viewRevisions
            .map { it["collectionsChanged"] }
            .distinctUntilChanged()
            .conflate()
            .collect {
                loadingCollections = true
                val loaded = connection.call { getCollections().asAnswer() }
                if (loaded is Answer.Ok) {
                    collections = loaded.rows("collections")
                    collectionError = null
                    collectionFilter = collectionFilter.intersect(collections.mapNotNull { it["id"]?.text() }.toSet())
                } else collectionError = loaded
                loadingCollections = false
            }
    }
    LaunchedEffect(connection, connected) {
        if (connected && !startupConfigRead) {
            val config = connection.call { getUiConfig() } as? Answer.Ok
            if (config != null) {
                val savedSize = config.fields["library_card_size"]?.text()
                savesCardSize = savedSize != null
                cardSize = CardSize.entries.firstOrNull { it.name == savedSize } ?: CardSize.STANDARD
                val savedNames = (config.fields["library_names_under_images"] as? JsonPrimitive)?.booleanOrNull
                savesNamesUnderImages = savedNames != null
                namesUnderImages = savedNames ?: true
                val savedScreensaver = config.fields["gaming_screensaver"]?.text()
                screensaverMode = ScreensaverMode.entries.firstOrNull { it.name == savedScreensaver } ?: ScreensaverMode.OFF
                val savedLook = runCatching {
                    kotlinx.serialization.json.Json.parseToJsonElement(config.fields["gaming_screensaver_look"]?.text().orEmpty())
                }.getOrNull() as? JsonObject
                screensaverLook = ScreensaverLook(
                    content = ScreensaverContent.entries.firstOrNull { it.name == savedLook?.get("content")?.text() }
                        ?: ScreensaverContent.COVERS,
                    dim = (savedLook?.get("dim") as? JsonPrimitive)?.booleanOrNull ?: false,
                    showName = (savedLook?.get("show_name") as? JsonPrimitive)?.booleanOrNull ?: true,
                )
                startupConfigRead = true
                if (config.fields["error_console"]?.text() == "true" && page == "Library" && selected == null) {
                    auxiliaryPage = "Diagnostics"
                }
            }
        }
    }
    LaunchedEffect(gamingNav.groupKey, search, installed, favourites, updatesOnly, unidentifiedOnly, sort, sortReversed, systemFilter, platformFilter, storeFilter, runnerFilter, collectionFilter) {
        libraryScroll.scrollToItem(0)
    }
    val shellFocusAnchor = remember { FocusRequester() }
    val pageFocus = remember { FocusRequester() }
    val menuButtonFocus = remember { FocusRequester() }
    val menus = remember { ShellMenuState() }
    val focusRoute = route
    var menuReturn by remember { mutableStateOf<GamingFocusReturn<PythiaShellRoute>?>(null) }
    var detailMenuReturn by remember(connection, focusRoute) { mutableStateOf<String?>(null) }
    val shellMenuOpen = menus.leftOpen || (connected && (menus.quickOpen || libraryOptionsOpen || managingCollections))
    fun saveMenuReturn() {
        if (shellMenuOpen) return
        detailMenuReturn = null
        menuReturn = GamingFocusReturn(focusRoute, pageFocus.saveFocusedChild())
    }
    fun openLeftMenu() {
        saveMenuReturn()
        menus.leftOpen = true
    }
    fun openQuickMenuAt(section: QuickSection?) {
        saveMenuReturn()
        menus.openQuick(section)
    }
    fun openQuickMenu() = openQuickMenuAt(null)
    fun openQuickDownloads() = openQuickMenuAt(QuickSection.DOWNLOADS)
    val shoulderStrips = remember { ShoulderStripRegistry() }
    val shellMenus = ShellMenus(::openLeftMenu, ::openQuickMenu)
    fun openGameUpdates() {
        clearLibraryFilters()
        updatesOnly = true
        gamingNav.openSection(GamingSection.PC_GAMES)
        returnFocus = null
        auxiliaryPage = null
    }

    fun openDownloads() {
        gamingNav.back()
        auxiliaryPage = "Downloads"
    }
    fun openActivity(job: String? = null) {
        requestedActivityJob = job
        gamingNav.back()
        auxiliaryPage = "Activity"
    }
    val systemViewTransition = remember { EsDeSingleViewTransition() }
    val systemViewFade = systemViewTransition.fade
    val systemViewSlide = systemViewTransition.slide
    val captureLayer = rememberGraphicsLayer()
    val systemViewTransitionRunning = systemViewTransition.running
    fun switchSystemView(transition: EsDeViewTransition, changeView: () -> Unit) {
        if (systemViewTransition.running) return
        val themed = themeViews["system"]?.primaryListElement() != null && themeViews["gamelist"] != null
        val animation = themeTransitions[transition].takeIf { themed } ?: EsDeTransitionAnimation.INSTANT
        if (animation == EsDeTransitionAnimation.INSTANT) {
            changeView()
            return
        }
        libraryScope.launch {
            systemViewTransition.swap(
                animation = animation,
                transition = transition,
                captureLayer = captureLayer,
                onCaptureError = { uiLog("theme: could not retain the outgoing view: ${it.message}") },
                changeView = changeView,
                onFadedSwap = { if (keyboardSmoke != null) uiLog("ui: swapped themed view at full fade=${transition.tag}") },
                onSlideComplete = { if (keyboardSmoke != null) uiLog("ui: completed themed slide=${transition.tag}") },
            )
        }
    }
    fun goBackFromLibrary(): Boolean {
        if (auxiliaryPage != null) {
            // Acquisition opened the existing Activity page from the shared PC overview.
            // Its Back returns directly to that shared section, not this legacy library.
            if (auxiliaryPage == "Activity" && request?.returnSection != null && onSharedHome != null) {
                onSharedHome(request.returnSection)
                return true
            }
            val closingActivity = auxiliaryPage == "Activity"
            val closingEmptyImport = auxiliaryPage == "Folders" && importFromEmptyLibrary
            importFromEmptyLibrary = false
            auxiliaryPage = null
            if (gamingSmoke?.emptyImport == true && closingEmptyImport) {
                emptyImportReturned = true
                uiLog("ui: returned from Import to empty library")
            }
            if (keyboardSmoke != null && closingActivity && page == "Library") {
                uiLog("ui: returned from Activity to Library")
                keyboardSmoke.report(GamingSmokeStep.ACTIVITY_BACK_LIBRARY)
            }
        } else if (gamingNav.detailId != null) {
            requestDetailBack()
        } else if (page == "Library" && hasHomeGroup()) {
            switchSystemView(EsDeViewTransition.GAMELIST_TO_SYSTEM) {
                if (keyboardSmoke != null) keyboardSystemReturnTarget = gamingNav.groupKey
                gamingNav.back()
                systemFilter = emptySet()
                returnFocus = null
                auxiliaryPage = null
            }
        } else if (gamingNav.backToHome()) {
            returnFocus = null
            if (keyboardSmoke != null && gamingNav.place == homePlace) {
                uiLog("ui: returned from Library to Home")
                keyboardSmoke.report(GamingSmokeStep.LIBRARY_BACK_HOME)
            }
        } else {
            return false
        }
        return true
    }
    // Keep the latest snapshot warm for the rest of the shell, and refresh on demand in the Quick Menu.
    var runningRefresh by remember(connection) { mutableIntStateOf(0) }
    val runningSnapshot by produceState(PythiaRunningGamesSnapshot(), connection, connected) {
        value = PythiaRunningGamesSnapshot()
        if (!connected) return@produceState
        combine(connection.libraryRevision, snapshotFlow { runningRefresh }) { _, _ -> Unit }.conflate().collect {
            value = when (val result = connection.runningGames()) {
                is TypedAnswer.Ok -> PythiaRunningGamesSnapshot(
                    games = result.value.games.groupBy { it.gameId }
                        .mapValues { (_, records) -> records.any { it.quittable } },
                    loaded = true,
                )
                is TypedAnswer.Other -> value.copy(error = result.answer)
            }
        }
    }
    val runningGames = runningSnapshot.games
    // Keep the in-flight quit when the Quick Menu closes and reopens.
    val runningGameActions = remember(connection, libraryScope) {
        PythiaRunningGameActions(connection, libraryScope) { runningRefresh++ }
    }
    LaunchedEffect(runningGameActions, runningGameActions.result, runningSnapshot) {
        runningGameActions.reconcile(runningSnapshot)
    }
    var quickQuitAccepted by remember(connection) { mutableStateOf<String?>(null) }
    if (keyboardSmoke != null) {
        LaunchedEffect(quickQuitAccepted, runningSnapshot) {
            val gameId = quickQuitAccepted
            if (gameId != null && runningSnapshot.current && gameId !in runningGames) {
                uiLog("ui: Quick Menu stopped game id=$gameId")
            }
        }
    }
    val confirmedRunningIds = if (runningSnapshot.current) runningGames.keys else emptySet()
    val launchFeedback = remember(connection, selected, connected) {
        GamingLaunchFeedbackState<GamingLaunchPresentation>()
    }
    val launchPresentation = launchFeedback.current
    val homeSystems = remember(libraryCards, systemNames) {
        val ids = libraryCards.orEmpty().flatMap { it.systems }.filter(String::isNotBlank).distinct()
        orderGamingSystems(ids) { systemNames.systemDisplayName(it) }
    }
    val homeSystemGroups = remember(homeSystems) { (listOf(null) + homeSystems).map(::systemGroup) }
    fun stepSystem(direction: Int): Boolean {
        if (menus.leftOpen || menus.quickOpen || !hasHomeGroup()) return false
        val current = gamingNav.groupKey ?: return false
        val next = adjacentGamingGroup(homeSystemGroups, current, direction) ?: return false
        clearLibraryFilters()
        gamingNav.openGroup(next)
        returnFocus = gamingNav.focusHere
        focusedLibraryGame = null
        focusedLibraryCoordinates = null
        browseCue(UiSound.TAB)
        return true
    }
    val themeGroup = gamingNav.groupKey?.takeIf { hasHomeGroup() }
    val themeSystem = themeGroup?.takeIf { it.startsWith("system:") }?.removePrefix("system:")
    val themeSystemName = systemNames.systemDisplayName(themeSystem)
    val systemCards = remember(libraryCards, themeSystem) {
        val cards = libraryCards.orEmpty()
        if (themeSystem == null) cards else cards.filter { themeSystem in it.systems }
    }
    val collectionMembers = remember(collections, collectionFilter) {
        if (collectionFilter.isEmpty()) null else collections
            .filter { it["id"]?.text()?.let(collectionFilter::contains) == true }
            .flatMap { (it["game_ids"] as? JsonArray).orEmpty().map { id -> id.text() } }
            .toSet()
    }
    val sortedLibraryCards = remember(page, systemCards, installed, favourites, updatesOnly, unidentifiedOnly, sort, sortReversed, systemFilter, platformFilter, storeFilter, runnerFilter, collectionMembers) {
        if (page != "Library") return@remember emptyList()
        val byTitle = compareBy<Card> { it.sortName.lowercase() }.thenBy { it.id }
        val filtered = systemCards.filter { game ->
            (!installed || game.installed) && (!favourites || game.favourite) &&
                (!updatesOnly || game.hasUpdate) &&
                (!unidentifiedOnly || game.unidentified == true) &&
                systemFilter.matchesGamingFacet { game.systems } &&
                platformFilter.matchesGamingFacet { game.platforms } &&
                storeFilter.matchesGamingFacet { game.stores } &&
                runnerFilter.matchesGamingFacet { game.runners } &&
                (collectionMembers == null || game.id in collectionMembers)
        }
        fun inOrder(order: Comparator<Card>) = if (sortReversed) order.reversed() else order
        filtered.sortedWith(when (sort) {
            LibrarySortKey.NAME -> inOrder(byTitle)
            LibrarySortKey.RECENT -> gamingLibrarySort(
                byTitle, inOrder(compareByDescending<Card> { it.lastPlayed }),
            ) { it.lastPlayed != null }
            LibrarySortKey.MOST_USED -> gamingLibrarySort(
                byTitle, inOrder(compareByDescending<Card> { it.playcount }),
            ) { it.playcount > 0 }
            LibrarySortKey.PLAYTIME -> gamingLibrarySort(
                byTitle, inOrder(compareByDescending<Card> { it.playtimeHours }),
            ) { it.playtimeHours.isFinite() && it.playtimeHours > 0 }
            LibrarySortKey.ADDED -> {
                val added = filtered.associate { it.id to it.addedAtMillis() }
                gamingLibrarySort(byTitle, inOrder(compareByDescending<Card> { added[it.id] })) { added[it.id] != null }
            }
            LibrarySortKey.YEAR -> gamingLibrarySort(
                byTitle, inOrder(compareBy<Card> { it.year }),
            ) { it.year != null }
            else -> byTitle
        })
    }
    val visibleLibraryCards = remember(sortedLibraryCards, search) {
        val filter = GamingSearch(search, normalize = ::normalizeSearchText)
        sortedLibraryCards.filter { filter.matches(it.title) }
    }
    val focusedVisibleCard = visibleLibraryCards.firstOrNull { it.id == focusedLibraryGame }
    fun activateLibraryCard(action: GamepadAction, card: Card): Boolean {
        val origin = focusedLibraryCoordinates.visibleBoundsInRoot()
        return handleGamingLibraryEntryAction(
            action,
            onOpen = { openLibraryGame(card.id, origin, playNow = false) },
            onPlay = if (card.canPlayFromLibrary(confirmedRunningIds)) {
                { openLibraryGame(card.id, origin, playNow = true) }
            } else null,
            onOptions = { openLibraryGame(card.id, origin, playNow = false, openOptions = true) },
        )
    }
    val systemAppearance by key(themeSource, themeGroup, themeSystemName) {
        produceState<PythiaGamelistAppearance?>(null) {
            if (themeGroup != null && themeSource != null) {
                value = withContext(Dispatchers.Default) {
                    themeSource.gamelistAppearance(themeSystem, themeSystemName)
                }
            }
        }
    }
    val libraryTheme = (systemAppearance?.view ?: themeViews["gamelist"])?.takeIf { it.elements.isNotEmpty() }
    val libraryPrimary = libraryTheme?.primaryListElement()
    val themedGroupList = connected && page == "Library" && selected == null &&
        hasHomeGroup() && libraryTheme != null && libraryCards != null
    var gameSearchOpen by remember(page, themedGroupList) { mutableStateOf(false) }
    var homeSearchFocusLogged by remember { mutableStateOf(false) }
    var restoreGroupedFocus by remember(themedGroupList, gamingNav.groupKey) { mutableStateOf(false) }
    if (keyboardSmoke != null) {
        val group = gamingNav.groupKey?.takeIf { themedGroupList }
        LaunchedEffect(focusedLibraryGame, group, page, selected, systemViewTransitionRunning) {
            val game = focusedLibraryGame ?: return@LaunchedEffect
            if (page != "Library" || selected != null || systemViewTransitionRunning) return@LaunchedEffect
            if (group != null) {
                uiLog("ui: focused themed library game=$game group=$group")
                keyboardSmoke.report(GamingSmokeStep.THEMED_GAME_FOCUS)
            } else if (!hasHomeGroup()) {
                uiLog("ui: focused library game=$game")
            }
        }
    }


    fun openLibraryOptions() {
        saveMenuReturn()
        libraryOptionsOpen = true
    }

    fun openLibrarySearch() {
        if (page == "Home" || themedGroupList) {
            saveMenuReturn()
            gameSearchOpen = true
        } else {
            menuReturn = null
            focusSearchOnReturn = true
        }
    }

    val homePrimary = themeViews["system"]?.primaryListElement()
    val themedHome = page == "Home" && homePrimary != null && libraryCards != null &&
        readyGames !is TypedAnswer.Other && connected
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    if (gamingSmoke != null) LaunchedEffect(windowFocused) { uiLog("ui: window focused=$windowFocused") }
    val fallbackFocus = if (themedHome || themedGroupList) shellFocusAnchor else menuButtonFocus
    if (filteringLibrary || sortingLibrary) {
        SideEffect { menuReturn = null }
    } else {
        RestoreGamingFocus(
            menuReturn, focusRoute,
            ready = !shellMenuOpen && !gameSearchOpen && windowFocused,
            group = pageFocus,
            fallback = fallbackFocus,
            label = "Gaming Mode menu",
            onConsumed = {
                // The shell fallback can be the navigation button outside the detail shortcut scope.
                if (menuReturn?.route == focusRoute) detailMenuReturn = selected
                menuReturn = null
            },
        )
    }
    val idleTimer = remember { GamingIdleTimer() }
    var screensaverShowing by remember { mutableStateOf(false) }
    var screensaverReturn by remember { mutableStateOf<GamingFocusReturn<PythiaShellRoute>?>(null) }
    fun dismissScreensaver() {
        screensaverShowing = false
        idleTimer.noteInput()
    }
    RestoreGamingFocus(
        screensaverReturn, focusRoute,
        ready = !screensaverShowing && windowFocused && !shellMenuOpen,
        group = pageFocus,
        fallback = fallbackFocus,
        label = "Gaming Mode after screensaver",
        onConsumed = { screensaverReturn = null },
    )
    val screensaverAllowed = windowFocused && connected && runningGames.isEmpty() && !shellMenuOpen &&
        launchPresentation == null && selected == null && !filteringLibrary && !sortingLibrary && !libraryOptionsOpen && !gameSearchOpen &&
        !managingCollections && (page == "Home" || page == "Library")
    GamingIdleScreensaver(
        timer = idleTimer,
        mode = screensaverMode,
        allowed = screensaverAllowed,
        onIdle = {
            if (!screensaverShowing) {
                screensaverReturn = GamingFocusReturn(focusRoute, pageFocus.saveFocusedChild())
                screensaverShowing = true
            }
        },
        onUnavailable = { screensaverShowing = false },
    )
    val captureSystemView = systemViewSlide.running || (
        (page == "Home" || (page == "Library" && hasHomeGroup() && selected == null)) &&
            themeViews["system"]?.primaryListElement() != null &&
            (themeTransitions[EsDeViewTransition.SYSTEM_TO_GAMELIST] == EsDeTransitionAnimation.SLIDE ||
                themeTransitions[EsDeViewTransition.GAMELIST_TO_SYSTEM] == EsDeTransitionAnimation.SLIDE)
        )
    val slideSurface = if (captureSystemView) with(systemViewSlide) { Modifier.slideSurface(captureLayer) } else Modifier
    var detailHints by remember(selected) { mutableStateOf<List<Pair<GamepadAction, String>>>(emptyList()) }
    var pressDetailHint by remember(selected) { mutableStateOf<((GamepadAction) -> Unit)?>(null) }
    var editingDetailText by remember(selected) { mutableStateOf(false) }
    var shellOrigin by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { shellOrigin = it.positionInRoot() }
        .blockGamingPageInput(systemViewTransitionRunning).onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.gamingAction() != null) PadModality.padDriving()
        if (screensaverMode != ScreensaverMode.OFF) idleTimer.noteInput()
        false
    }.observeGamingIdlePointer(idleTimer, enabled = screensaverMode != ScreensaverMode.OFF) { event ->
        if (event.type == PointerEventType.Press) PadModality.touched()
        if (screensaverShowing && event.type == PointerEventType.Move &&
            event.changes.any { it.position != it.previousPosition }
        ) {
            event.changes.forEach { it.consume() }
            dismissScreensaver()
        }
    }.gamingShellOverlayInput(
        screensaverShowing = screensaverShowing,
        dismissScreensaver = ::dismissScreensaver,
        launchShowing = launchPresentation != null,
        dismissLaunch = { launchFeedback.dismiss() },
    ).gamingShellShortcuts(
        shellMenus,
        shoulderStrips,
        detailOpen = selected != null,
        enabled = !screensaverShowing && !menus.leftOpen && !menus.quickOpen && !editingDetailText && !detailTransition.leaving,
        quickAvailable = connected,
    ).onPad(preview = true) { press ->
        if (detailTransition.leaving) return@onPad true
        if (screensaverShowing || menus.leftOpen || menus.quickOpen || editingDetailText) return@onPad false
        when (press.action) {
            GamepadAction.SELECT -> {
                if (page != "Library" || selected != null || libraryCards == null) return@onPad false
                openLibraryOptions()
            }
            GamepadAction.X, GamepadAction.Y, GamepadAction.L2 -> {
                if (page == "Home" && press.action == GamepadAction.Y && connected && libraryCards != null) {
                    openLibrarySearch()
                    return@onPad true
                }
                if (page != "Library" || selected != null) return@onPad false
                if (!themedGroupList && press.action == GamepadAction.Y) {
                    openLibrarySearch()
                    return@onPad true
                }
                val game = focusedVisibleCard ?: return@onPad false
                return@onPad when {
                    themedGroupList -> themedGameAction(press.action, game)
                    libraryTheme != null -> activateLibraryCard(press.action, game)
                    else -> false // The shared grid dispatches its own card actions.
                }
            }
            GamepadAction.B, GamepadAction.BACK -> return@onPad goBackFromLibrary()
            else -> return@onPad false
        }
        true
    }) {
        val themeView = when (page) {
            "Home" -> "system"
            "Library" -> "gamelist"
            else -> null
        }
        var homeWindowLayers by remember(themedHome, themeSource) { mutableStateOf(emptyList<ThemeBackdropLayer>()) }
        var homeWindowBounds by remember(themedHome, themeSource) { mutableStateOf<Pair<Offset, DpSize>?>(null) }
        val themeLayers = if (themeView == "gamelist" && systemAppearance != null) {
            systemAppearance?.layers.orEmpty()
        } else themeView?.let(themeBackdrops::get).orEmpty()
        val themeSystemContext = if (themeView == "gamelist" && libraryTheme != null) {
            remember(systemCards, themeSystemName) {
                EsDeSystemContext(themeSystemName, systemCards.size, systemCards.count { it.favourite }, countsOnly = false)
            }
        } else null
        val themeGeometry = LocalShellWindow.current
        val themeGame = if (themeView != "gamelist") null else {
            selected?.let { id -> libraryCards?.firstOrNull { it.id == id } } ?: focusedVisibleCard.takeIf { selected == null }
        }
        val themeGameId = themeGame?.id
        val detailedThemeFields = setOf("description", "developer", "publisher", "genre")
        val readsGameMetadata = remember(themeLayers) {
            themeLayers.any { layer ->
                val metadata = layer.element.strOrNull("metadata")
                when (layer.element.type) {
                    "rating" -> true
                    "text" -> metadata in detailedThemeFields
                    "datetime" -> metadata == "releasedate"
                    else -> false
                }
            }
        }
        val metadataGameId = themeGameId?.takeIf { selected == null && readsGameMetadata }
        val metadataRevision by connection.libraryRevision.collectAsState()
        val themeMetadata by produceState<ThemeGameMetadata?>(null, connection, metadataGameId, metadataRevision) {
            value = null
            val id = metadataGameId ?: return@produceState
            delay(120)
            val answer = connection.gameDetail(id) as? TypedAnswer.Ok ?: return@produceState
            val fields = answer.value.fields
            value = ThemeGameMetadata(
                id,
                mapOf(
                    "description" to fields.description.catalogText(),
                    "developer" to fields.developer.catalogText(),
                    "publisher" to fields.publisher.catalogText(),
                    "genre" to fields.genre.catalogText(),
                ).filterValues(String::isNotBlank),
                rating = fields.rating.catalogText().toFloatOrNull()?.takeIf { it in 0f..1f },
                releaseYear = fields.year?.toString()?.toIntOrNull(),
            )
        }
        val librarySelectors = remember(libraryTheme) { libraryTheme?.gameSelectorSpecs().orEmpty() }
        val themeGames = if (themeView == "gamelist" && librarySelectors.isNotEmpty()) {
            remember(systemCards, systemFilter, librarySelectors) {
                GameSelector.selectForView(
                    systemCards.filter { card -> systemFilter.matchesGamingFacet { card.systems } },
                    librarySelectors,
                    lastPlayed = Card::lastPlayed,
                    playCount = Card::playcount,
                )
            }
        } else EsDeGameSelections(listOfNotNull(themeGame))
        val backdrop = ThemedBackdropSnapshot(themeLayers, themeGames, themeSystemContext, themeMetadata)
        val animateLibraryBackdrop = page == "Library" && selected == null && libraryTheme != null
        val backdropGroup = gamingNav.groupKey.orEmpty()
        Box(Modifier.fillMaxSize().then(slideSurface)) {
            if (!themedHome) {
                PythiaLibraryBackdropPass(
                    backdrop, EsDeViewLayer.BELOW_PRIMARY, backdropGroup, animateLibraryBackdrop,
                    themeTransitions, themeGeometry, connection, shellMenuOpen,
                )
            }
            Column(
                Modifier.fillMaxSize().focusRequester(pageFocus).focusGroup()
                    .padding(if (themedHome || themedGroupList) 0.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!themedHome && !themedGroupList) {
                    PythiaGamingNavigationButton(page, ::openLeftMenu, Modifier.focusRequester(menuButtonFocus)) {
                        if (connected && page != "Home" && (page != "Library" || libraryTheme == null)) {
                            PythiaGamingStatus(rememberPythiaActiveJobs(connection), ::openQuickMenu, ::openQuickDownloads)
                        }
                    }
                }
                val updateVersion = automaticUpdate?.fields?.get("version")?.text()
                if (connected && !themedHome && !themedGroupList && page != "Settings" && updateVersion != null && updateVersion != dismissedUpdate) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Pythia $updateVersion is available.",
                            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        TextButton(onClick = {
                            dismissedUpdate = updateVersion
                            openSettings()
                        }) { Text("Review update") }
                        TextButton(onClick = { dismissedUpdate = updateVersion }) { Text("Dismiss") }
                    }
                }
                val window = LocalShellWindow.current
                val helpTheme = when {
                    page == "Library" && selected == null -> libraryTheme
                    themedHome -> themeViews["system"]
                    else -> null
                }
                val helpClaim = when {
                    helpTheme != null -> HelpRowClaim.THEME
                    page == "Home" -> HelpRowClaim.SCREEN
                    else -> HelpRowClaim.NONE
                }
                val focusedCard = focusedVisibleCard.takeIf { page == "Library" && selected == null }
                fun openHomeSystem(system: String?) {
                    switchSystemView(EsDeViewTransition.SYSTEM_TO_GAMELIST) {
                        clearLibraryFilters()
                        gamingNav.openSection(GamingSection.HOME)
                        gamingNav.openGroup(systemGroup(system))
                        returnFocus = gamingNav.focusHere
                        auxiliaryPage = null
                    }
                }
                val focusedHomeSystem = gamingNav.focusIn(homePlace)?.takeIf { it.startsWith("system:") }
                    ?.removePrefix("system:")
                val showingDetail = page == "Library" && selected != null
                val hints = when {
                    themedHome -> activeHintPairs(SystemBrowserHints) + (GamepadAction.Y to "Search")
                    themedGroupList ->
                        activeHintPairs(themedGameListHints(
                            gameUnderCursor = { focusedCard != null },
                            backAvailable = { hasHomeGroup() },
                        ))
                    else -> buildList {
                        if (showingDetail) addAll(detailHints.filter { it.first != GamepadAction.B })
                        if (selected == null && focusedCard != null) {
                            add(GamepadAction.A to "Open")
                            add(GamepadAction.L2 to "Game options")
                        }
                        if (selected == null && focusedCard?.canPlayFromLibrary(confirmedRunningIds) == true) add(GamepadAction.X to "Play now")
                        if (page == "Library" && selected == null) {
                            add(GamepadAction.Y to "Search")
                            add(GamepadAction.SELECT to "List options")
                        }
                        add(GamepadAction.R2 to "Quick Menu")
                        if (selected != null || page != "Home") add(GamepadAction.B to "Back")
                    }
                }
                val pressHint: (GamepadAction) -> Unit = pressHint@{ action ->
                    if (detailTransition.leaving) return@pressHint
                    when (action) {
                        GamepadAction.A -> when {
                            selected != null -> pressDetailHint?.invoke(action)
                            themedHome -> openHomeSystem(focusedHomeSystem)
                            else -> focusedCard?.let { activateLibraryCard(action, it) }
                        }
                        GamepadAction.X, GamepadAction.Y, GamepadAction.L2 -> if (action == GamepadAction.Y && themedHome) {
                            openLibrarySearch()
                        } else if (selected != null) {
                            pressDetailHint?.invoke(action)
                        } else if (action == GamepadAction.Y && !themedGroupList && page == "Library") {
                            openLibrarySearch()
                        } else if (focusedCard != null && themedGroupList) {
                            themedGameAction(action, focusedCard)
                        } else if (action == GamepadAction.X || action == GamepadAction.L2) {
                            focusedCard?.let { activateLibraryCard(action, it) }
                        }
                        GamepadAction.SELECT -> openLibraryOptions()
                        GamepadAction.START, GamepadAction.R2 -> shellMenus.handle(action, quickAvailable = connected)
                        GamepadAction.B -> {
                            val detailBack = pressDetailHint.takeIf { showingDetail && detailHints.any { it.first == action } }
                            if (detailBack != null) detailBack(action) else goBackFromLibrary()
                        }
                        else -> Unit
                    }
                }
                GamingShellFrame(
                    screenKey = focusRoute,
                    focusAnchor = shellFocusAnchor,
                    helpOwner = if (connected) {
                        esDeHelpRowOwner(showHints = true, touchFirst = window.touchFirst, claim = helpClaim)
                    } else HelpRowOwner.NONE,
                    helpClaim = helpClaim,
                    helpSlot = helpTheme?.helpRowSlot(vertical = window.portrait, dimmed = shellMenuOpen),
                    helpRow = { background -> GamingHintBar(hints = hints, press = pressHint, background = background) },
                    themedHelpRow = if (helpTheme == null) null else {
                        { PythiaThemedHelp(helpTheme, shellMenuOpen, hints, pressHint) }
                    },
                    status = {},
                    // Home and Library share unkeyed selection state. Their detail transition already animates navigation.
                    animateScreenChanges = false,
                    menus = shellMenus,
                    shoulderStrips = shoulderStrips,
                ) { screenRoute ->
                    val screenDetailId = (screenRoute.place as? ShellPlace.Detail)?.entryId
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (val s = state) {
                            PythiaState.Connecting -> LoadingStatus("Connecting to Pythia…")
                            is PythiaState.Unavailable -> {
                                Text("Pythia is disconnected", style = MaterialTheme.typography.titleMedium)
                                Text(s.reason, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                Text("Pythia reconnects automatically.")
                                val retryFocus = remember { FocusRequester() }
                                ShellChip("Try again", modifier = Modifier.focusRequester(retryFocus), onClick = connection::retryNow)
                                LaunchedEffect(retryFocus, windowFocused) {
                                    if (windowFocused) requestFocusWhenAttached(retryFocus, "Reconnect to Pythia")
                                }
                            }
                            is PythiaState.Ready -> when (screenRoute.page) {
                                "Home" -> {
                                    val games = s.games
                                    if (games is TypedAnswer.Other) {
                                        AnswerMessage(games.answer)
                                        TextButton(onClick = connection::refreshGames) { Text("Retry loading games") }
                                    } else if (homePrimary != null && libraryCards != null) {
                                        key(homeSystems) {
                                            PythiaThemedHome(
                                                primary = homePrimary,
                                                connection = connection,
                                                cards = libraryCards,
                                                rootLayers = themeLayers,
                                                rootSelectors = themeViews["system"]?.gameSelectorSpecs().orEmpty(),
                                                menuOpen = shellMenuOpen,
                                                canPlaceInitialFocus = windowFocused && !shellMenuOpen && !gameSearchOpen &&
                                                    !screensaverShowing && menuReturn == null && screensaverReturn == null,
                                                systems = homeSystems,
                                                systemNames = systemNames,
                                                themeSource = themeSource,
                                                systemTransition = themeTransitions[EsDeViewTransition.SYSTEM_TO_SYSTEM]
                                                    ?: EsDeTransitionAnimation.INSTANT,
                                                currentSystem = focusedHomeSystem,
                                                onFocusSystem = {
                                                    if (page == "Home" && gamingNav.place == homePlace) {
                                                        gamingNav.rememberFocus(systemGroup(it))
                                                    }
                                                },
                                                drawWindow = { layers, width, height ->
                                                    SideEffect { homeWindowLayers = layers }
                                                    Box(Modifier.size(width, height).onGloballyPositioned {
                                                        homeWindowBounds = it.positionInRoot() to DpSize(width, height)
                                                    })
                                                },
                                                onInitialSystemFocus = { system ->
                                                    if (keyboardSmoke != null) {
                                                        val group = systemGroup(system)
                                                        uiLog("ui: focused Home system=$group")
                                                        if (keyboardSystemReturnTarget == group) libraryScope.launch {
                                                            snapshotFlow { systemViewTransition.running }.first { !it }
                                                            if (page == "Home" && keyboardSystemReturnTarget == group) {
                                                                keyboardSystemReturnTarget = null
                                                                uiLog("ui: restored Home system focus=$group")
                                                                keyboardSmoke.report(GamingSmokeStep.SYSTEM_FOCUS)
                                                            }
                                                        }
                                                    }
                                                },
                                                onOpenSystem = ::openHomeSystem,
                                            )
                                        }
                                    } else {
                                        PythiaGamingHome(
                                            connection, libraryCards, confirmedRunningIds, cardSize, namesUnderImages, systemNames,
                                            shelfState = homeShelves,
                                            canPlaceInitialFocus = windowFocused && !shellMenuOpen && !gameSearchOpen &&
                                                !screensaverShowing && menuReturn == null && screensaverReturn == null,
                                            restoreFocus = gamingNav.focusHere?.takeUnless(::isHomeSystemGroup),
                                            restoreShelfId = homeFocusShelfId,
                                            onFocusRestored = { gamingNav.rememberFocus(null) },
                                            onOpenGame = { gameId, shelfId, origin, action ->
                                                homeFocusShelfId = shelfId
                                                gamingNav.openSection(GamingSection.HOME)
                                                showGameDetail(
                                                    gameId,
                                                    origin,
                                                    playNow = action == PythiaHomeGameAction.PLAY,
                                                    openOptions = action == PythiaHomeGameAction.OPTIONS,
                                                )
                                            },
                                            onSearch = ::openLibrarySearch,
                                            onOpenQuickMenu = ::openQuickMenu,
                                            onOpenQuickDownloads = ::openQuickDownloads,
                                            onOpenDownloads = ::openDownloads,
                                            onOpenJob = ::openActivity,
                                            onOpenUpdates = ::openGameUpdates,
                                            onOpenSystem = ::openHomeSystem,
                                            onOpenLibrary = {
                                                gamingNav.openSection(GamingSection.PC_GAMES)
                                                auxiliaryPage = null
                                            },
                                        )
                                    }
                                }
                                "Library" -> if (screenDetailId != null) key(screenDetailId) {
                                    val gameId = screenDetailId
                                    val artworkRoles = remember(libraryCards, gameId) {
                                        libraryCards?.firstOrNull { it.id == gameId }?.art.orEmpty()
                                    }
                                    GamingDetailSurface(
                                        from = detailTransition.origin,
                                        leaving = detailTransition.leaving,
                                        onLeft = ::closeGame,
                                        screenOrigin = { it.positionInRoot() },
                                    ) {
                                        GamePage(connection, gameId, artworkRoles,
                                            shellMenuOpen = shellMenuOpen,
                                            restoreAfterMenu = detailMenuReturn == gameId && windowFocused &&
                                                !gameSearchOpen && !screensaverShowing && !detailTransition.leaving,
                                            onMenuFocusRestored = { detailMenuReturn = null },
                                            runningGameActions = runningGameActions,
                                            onEditingText = { editingDetailText = it },
                                            publishHints = { hints, press ->
                                                detailHints = hints
                                                pressDetailHint = press
                                            },
                                            keyboardSmoke = keyboardSmoke,
                                            observedRunning = gameId in confirmedRunningIds,
                                            playOnOpen = pendingPlayId == gameId && !detailTransition.leaving,
                                            playOnOpenOrigin = detailTransition.origin,
                                            onPlayOnOpenHandled = { pendingPlayId = null },
                                            optionsOnOpen = pendingOptionsId == gameId && !detailTransition.leaving,
                                            onOptionsOnOpenHandled = { pendingOptionsId = null },
                                            launchFeedback = launchFeedback,
                                            onBack = ::requestDetailBack, backLabel = if (gamingNav.section == GamingSection.HOME && !hasHomeGroup()) "Back to Home" else "Back to library", onRemoved = {
                                            returnFocus = null
                                            focusSearchOnReturn = true
                                            closeGame()
                                        }, onActivity = { gamingNav.back(); auxiliaryPage = "Activity" }, onFindBackups = { title, keys ->
                                            saveSearch = title
                                            saveKeys = keys
                                            auxiliaryPage = "Save backups"
                                        })
                                    }
                                } else {
                                    favoriteResult?.let { AnswerMessage(it) }
                                    val displayOptions = gamingLibraryDisplayOptions(
                                        namesUnderImages,
                                        cardSize,
                                        onNamesUnderImages = { next ->
                                            changeDisplayPreference(
                                                savesNamesUnderImages,
                                                save = { connection.call { setLibraryNamesUnderImages(next) } },
                                            ) { namesUnderImages = next }
                                        },
                                        onCardSize = { next ->
                                            changeDisplayPreference(
                                                savesCardSize,
                                                save = { connection.call { setLibraryCardSize(next.name) } },
                                            ) { cardSize = next }
                                        },
                                    )
                                    val displayOptionsEnabled = startupConfigRead && !savingDisplayPreference
                                    val refreshLabel = when {
                                        s.refreshingGames -> "Refreshing…"
                                        s.games is TypedAnswer.Other -> "Retry loading games"
                                        s.gamesRefreshError != null -> "Retry refresh"
                                        else -> "Refresh"
                                    }
                                    val refreshLibrary: () -> Unit = {
                                        val group = gamingNav.groupKey
                                        libraryScope.launch {
                                            libraryFeed.observeGames(rescan = true)
                                            if (keyboardSmoke != null && group != null && gamingNav.groupKey == group) {
                                                val refreshed = connection.state.value as? PythiaState.Ready
                                                if (refreshed != null && refreshed.games is TypedAnswer.Ok && refreshed.gamesRefreshError == null) {
                                                    uiLog("ui: refreshed themed library group=$group")
                                                }
                                            }
                                        }
                                    }
                                    if (!themedGroupList) {
                                        GamingSearchField(
                                            value = query,
                                            onValueChange = {
                                                if (it.text != query.text) {
                                                    gridFollow.typed(it.text.trim(), searchClock.elapsedNow().inWholeMilliseconds)
                                                }
                                                query = it
                                            },
                                            placeholder = "Search games",
                                            modifier = Modifier
                                                .focusRequester(searchFocus)
                                                .onFocusChanged {
                                                    if (!it.isFocused) gridFollow.flush()?.let { pending -> search = pending }
                                                },
                                            onSubmit = {
                                                gridFollow.flush()?.let { search = it }
                                                searchSubmitted = true
                                            },
                                        )
                                        LaunchedEffect(focusSearchOnReturn, windowFocused, libraryOptionsOpen) {
                                            if (focusSearchOnReturn && windowFocused && !libraryOptionsOpen) {
                                                val focused = requestFocusWhenAttached(searchFocus, "Library search shortcut")
                                                if (focused && keyboardSmoke != null) {
                                                    uiLog("ui: focused ungrouped library search")
                                                }
                                                focusSearchOnReturn = false
                                            }
                                        }
                                        val filterCount = listOf(installed, favourites, updatesOnly, unidentifiedOnly).count { it } +
                                            listOf(platformFilter, systemFilter, storeFilter, runnerFilter, collectionFilter).sumOf { it.size }
                                        GamingLibraryControls(
                                            filterCount = filterCount,
                                            sortLabel = sort.label,
                                            displayOptions = displayOptions,
                                            displayOptionsEnabled = displayOptionsEnabled,
                                            refreshLabel = refreshLabel,
                                            refreshing = s.refreshingGames,
                                            onFilter = { filteringLibrary = true },
                                            onSort = { sortingLibrary = true },
                                            onRefresh = refreshLibrary,
                                            filterModifier = Modifier.focusRequester(filterFocus)
                                                .onFocusChanged { filterFocused = it.isFocused },
                                            sortModifier = Modifier.focusRequester(sortFocus),
                                        ) {
                                            if (!libraryCards.isNullOrEmpty()) {
                                                ShellChip(
                                                    storeDiscoveryLabel,
                                                    enabled = !startingStoreDiscovery,
                                                    onClick = ::discoverStoreGames,
                                                )
                                            }
                                            if (libraryCards != null) {
                                                ShellChip("Manage collections…", onClick = {
                                                    saveMenuReturn()
                                                    managingCollections = true
                                                })
                                            }
                                        }
                                    }
                                    if (!libraryCards.isNullOrEmpty()) storeDiscoveryError?.let { AnswerMessage(it) }
                                    s.gamesRefreshError?.let {
                                        Text(
                                            if (s.refreshingGames) "Retrying refresh. Showing the last loaded library."
                                            else "Could not refresh. Showing the last loaded library.",
                                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                        )
                                        AnswerMessage(it)
                                    }
                                    when (val answer = s.games) {
                                        null -> GamingLibraryLoading()
                                        is TypedAnswer.Other -> AnswerMessage(answer.answer)
                                        is TypedAnswer.Ok -> if (libraryCards == null) {
                                            GamingLibraryLoading()
                                        } else {
                                            val cards = libraryCards
                                            LaunchedEffect(answer.value.version, systemViewTransitionRunning) {
                                                if (systemViewTransitionRunning) return@LaunchedEffect
                                                uiLog("ui: rendered library games=${cards.size}")
                                                if (keyboardSmoke != null) {
                                                    if (hasHomeGroup()) uiLog("ui: opened Home system list=${gamingNav.groupKey}")
                                                    else uiLog("ui: rendered ungrouped library")
                                                }
                                                gamingSmoke?.report(GamingSmokeStep.LIBRARY)
                                            }
                                            if (filteringLibrary) {
                                                // Keep selected values visible so they can be removed after a backend refresh.
                                                val platforms = remember(systemCards, platformFilter) {
                                                    libraryFilterOptions(systemCards.flatMap { it.platforms } + platformFilter)
                                                }
                                                val systems = remember(systemCards, systemFilter) {
                                                    libraryFilterOptions(systemCards.flatMap { it.systems } + systemFilter)
                                                }
                                                val stores = remember(systemCards, storeFilter) {
                                                    libraryFilterOptions(systemCards.flatMap { it.stores } + storeFilter)
                                                }
                                                val runners = remember(systemCards, runnerFilter) {
                                                    libraryFilterOptions(systemCards.flatMap { it.runners } + runnerFilter)
                                                }
                                                val collectionNames = remember(collections) {
                                                    collections.mapNotNull { row ->
                                                        val id = row["id"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                                                        id to row["name"]?.text().orEmpty().ifBlank { id }
                                                    }.toMap()
                                                }
                                                if (keyboardSmoke != null) LaunchedEffect(Unit) {
                                                    uiLog("ui: reached Library filters")
                                                    keyboardSmoke?.report(GamingSmokeStep.FILTERS)
                                                }
                                                GamingLibraryFilters(
                                                    facets = listOf(
                                                        GamingLibraryFacet(
                                                            "System", orderGamingSystems(systems) { systemNames.systemDisplayName(it) },
                                                            systemFilter, label = { systemNames.systemDisplayName(it) },
                                                        ) { selection ->
                                                            systemFilter = selection
                                                            if (keyboardSmoke != null) {
                                                                uiLog("ui: changed System filter selected=${selection.isNotEmpty()}")
                                                            }
                                                        },
                                                        GamingLibraryFacet("Platform", platforms, platformFilter) { platformFilter = it },
                                                        GamingLibraryFacet("Store", stores, storeFilter) { storeFilter = it },
                                                        GamingLibraryFacet("Runner", runners, runnerFilter) { runnerFilter = it },
                                                        GamingLibraryFacet(
                                                            "Collection", collectionNames.keys.toList(), collectionFilter,
                                                            label = { collectionNames[it] ?: it },
                                                        ) { collectionFilter = it },
                                                    ),
                                                    toggles = listOf(
                                                        Triple("Installed", installed) { installed = !installed },
                                                        Triple("Favourites", favourites) { favourites = !favourites },
                                                        Triple("Updates available", updatesOnly) { updatesOnly = !updatesOnly },
                                                        Triple("Not identified", unidentifiedOnly) { unidentifiedOnly = !unidentifiedOnly },
                                                    ),
                                                    onClear = clearLibraryFilters,
                                                    onDismiss = {
                                                        filteringLibrary = false
                                                        if (themedGroupList) restoreGroupedFocus = true else restoreFilterFocus = true
                                                    },
                                                    dialog = { back, content -> PythiaGamingDialog(onDismissRequest = back) { content() } },
                                                )
                                            }
                                            if (systemNamesFailed) {
                                                TextButton(onClick = {
                                                    systemNamesFailed = false
                                                    systemNamesRetry++
                                                }) {
                                                    Text("Retry loading system names")
                                                }
                                            }
                                            displayPreferenceError?.let { AnswerMessage(it) }
                                            collectionError?.takeUnless { loadingCollections }?.let {
                                                AnswerMessage(it)
                                                TextButton(onClick = refreshCollections) { Text("Retry loading collections") }
                                            }
                                            val games = visibleLibraryCards
                                            if (libraryOptionsOpen) {
                                                PythiaListOptions(
                                                    games = games,
                                                    displayOptions = displayOptions.takeIf { libraryTheme == null }.orEmpty(),
                                                    displayOptionsEnabled = displayOptionsEnabled,
                                                    displayPreferenceError = displayPreferenceError,
                                                    refresh = ActionRow(
                                                        refreshLabel,
                                                        onSelect = if (s.refreshingGames) null else ({
                                                            libraryOptionsOpen = false
                                                            refreshLibrary()
                                                        }),
                                                    ),
                                                    smoke = keyboardSmoke != null,
                                                    onDismiss = { libraryOptionsOpen = false },
                                                    onFilter = { filteringLibrary = true },
                                                    onSort = { sortingLibrary = true },
                                                    onSearch = ::openLibrarySearch,
                                                    onJumpTo = { game ->
                                                        menuReturn = null
                                                        returnFocus = game.id
                                                        searchFocusRevision++
                                                    },
                                                )
                                            }
                                            LaunchedEffect(themedGroupList, focusSearchOnReturn) {
                                                if (themedGroupList && focusSearchOnReturn) {
                                                    focusSearchOnReturn = false
                                                    searchSubmitted = true
                                                }
                                            }
                                            val canRestoreLibraryFocus = windowFocused && !gameSearchOpen &&
                                                !shellMenuOpen && !filteringLibrary && !sortingLibrary
                                            LaunchedEffect(searchSubmitted, restoreGroupedFocus, games, canRestoreLibraryFocus) {
                                                if (!searchSubmitted && !restoreGroupedFocus) return@LaunchedEffect
                                                if (!canRestoreLibraryFocus) return@LaunchedEffect
                                                if (focusedLibraryGame != null && games.none { it.id == focusedLibraryGame }) {
                                                    focusedLibraryGame = null
                                                    focusedLibraryCoordinates = null
                                                }
                                                val rememberedGame = gamingNav.focusHere.takeIf { restoreGroupedFocus && !searchSubmitted }
                                                val target = games.firstOrNull { it.id == rememberedGame } ?: games.firstOrNull()
                                                if (target != null) {
                                                    returnFocus = target.id
                                                    if (keyboardSmoke != null && searchSubmitted && !hasHomeGroup()) {
                                                        keyboardSearchTarget = target.id
                                                    }
                                                    searchFocusRevision++
                                                } else {
                                                    returnFocus = null
                                                    requestFocusWhenAttached(emptyLibraryFocus.primary, "Library search empty state")
                                                }
                                                searchSubmitted = false
                                                restoreGroupedFocus = false
                                            }
                                            val gameIndices = remember(games) { games.withIndex().associate { (index, game) -> game.id to index } }
                                            val removedFocus = focusedLibraryGame?.takeIf { returnFocus == null && it !in gameIndices }
                                            LaunchedEffect(removedFocus, searchSubmitted, restoreGroupedFocus) {
                                                if (searchSubmitted || restoreGroupedFocus) return@LaunchedEffect
                                                if (removedFocus != null && (focusedLibraryGame == null || focusedLibraryGame == removedFocus)) {
                                                    if (themedGroupList) searchSubmitted = true
                                                    else {
                                                        val target = if (games.isEmpty()) {
                                                            emptyLibraryFocus.primary
                                                        } else searchFocus
                                                        requestFocusWhenAttached(target, "Library after game removal")
                                                    }
                                                    if (focusedLibraryGame == removedFocus) {
                                                        focusedLibraryGame = null
                                                        focusedLibraryCoordinates = null
                                                    }
                                                }
                                            }
                                            LaunchedEffect(games, returnFocus, s.refreshingGames, searchSubmitted, restoreGroupedFocus) {
                                                if (searchSubmitted || restoreGroupedFocus) return@LaunchedEffect
                                                val target = returnFocus ?: return@LaunchedEffect
                                                val index = libraryReturnFocusIndex(gameIndices[target], s.refreshingGames)
                                                    ?: return@LaunchedEffect
                                                if (index < 0) {
                                                    returnFocus = null
                                                    if (themedGroupList) searchSubmitted = true
                                                    else {
                                                        val fallback = if (games.isEmpty()) {
                                                            emptyLibraryFocus.primary
                                                        } else searchFocus
                                                        requestFocusWhenAttached(fallback, "Library after game removal")
                                                    }
                                                } else if (libraryTheme == null && libraryScroll.layoutInfo.visibleItemsInfo.none { it.key == target }) {
                                                    libraryScroll.scrollToItem(index)
                                                }
                                            }
                                            if (!themedGroupList) {
                                                val count = ValueFormat.count(games.size.toLong())
                                                Text(if (games.size == 1) "$count game" else "$count games")
                                            }
                                            if (cards.isEmpty()) {
                                                GamingEmptyLibrary(
                                                    message = "Your library is empty.",
                                                    actionLabel = "Import games",
                                                    onAction = ::openEmptyLibraryImport,
                                                    focus = emptyLibraryFocus,
                                                    canPlaceInitialFocus = windowFocused && !shellMenuOpen && !gameSearchOpen &&
                                                        !filteringLibrary && !sortingLibrary && !screensaverShowing &&
                                                        launchPresentation == null,
                                                    secondaryAction = { modifier ->
                                                        ShellChip(
                                                            storeDiscoveryLabel,
                                                            modifier = modifier,
                                                            enabled = !startingStoreDiscovery,
                                                            onClick = ::discoverStoreGames,
                                                        )
                                                    },
                                                    feedback = { storeDiscoveryError?.let { AnswerMessage(it) } },
                                                )
                                            } else if (libraryTheme != null) {
                                                val activeGroup = gamingNav.groupKey.orEmpty()
                                                val currentList = ThemedGameListSnapshot(
                                                    libraryPrimary, games, focusedLibraryGame, searchFocusRevision,
                                                )
                                                EsDeAnimatedViews(
                                                    group = activeGroup,
                                                    animations = themeTransitions,
                                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                                ) { shownGroup, transition ->
                                                    val list = rememberEsDeViewSnapshot(currentList, transition.outgoing)
                                                    val restoreTarget = returnFocus.takeUnless { transition.outgoing }
                                                    fun ownsLibraryFocus() = !transition.outgoing && page == "Library" &&
                                                        gamingNav.detailId == null && gamingNav.groupKey.orEmpty() == shownGroup
                                                    if (list.games.isEmpty()) {
                                                        val actionFocus = if (transition.outgoing) Modifier
                                                            else Modifier.focusRequester(emptyLibraryFocus.primary)
                                                        Box(Modifier.fillMaxSize().blockGamingPageInput(transition.outgoing)) {
                                                            GamingLibraryEmptyState(
                                                                message = "No games match this view",
                                                                actionLabel = "Clear search and filters",
                                                                actionModifier = actionFocus.onPad(preview = true) { press ->
                                                                    if (!ownsLibraryFocus()) return@onPad false
                                                                    when (press.action) {
                                                                        GamepadAction.LEFT -> stepSystem(-1)
                                                                        GamepadAction.RIGHT -> stepSystem(1)
                                                                        else -> false
                                                                    }
                                                                },
                                                                onAction = {
                                                                    if (ownsLibraryFocus()) {
                                                                        if (!themedGroupList) searchFocus.requestFocus()
                                                                        clearLibraryFilters()
                                                                        if (themedGroupList) searchSubmitted = true
                                                                    }
                                                                },
                                                            )
                                                        }
                                                    } else {
                                                        PythiaThemedGamelist(
                                                            element = list.element,
                                                            connection = connection,
                                                            games = list.games,
                                                            inCollection = shownGroup.isNullOrEmpty() || shownGroup?.startsWith("collection:") == true,
                                                            initialGame = list.focusedGame,
                                                            restoreFocus = restoreTarget,
                                                            onFocusRestored = {
                                                                if (ownsLibraryFocus()) acknowledgeLibraryFocus(restoreTarget)
                                                            },
                                                            onFocusGame = {
                                                                if (ownsLibraryFocus()) {
                                                                    focusedLibraryGame = it
                                                                    focusedLibraryCoordinates = null
                                                                    if (it != null && hasHomeGroup()) gamingNav.rememberFocus(it)
                                                                }
                                                            },
                                                            onOpenGame = {
                                                                if (ownsLibraryFocus()) openLibraryGame(it, null, playNow = false)
                                                            },
                                                            onStepSystem = { ownsLibraryFocus() && stepSystem(it) },
                                                            focusOnOpen = !transition.outgoing && (hasHomeGroup() || list.element == null),
                                                            focusRevision = list.focusRevision,
                                                            modifier = Modifier.blockGamingPageInput(transition.outgoing),
                                                        )
                                                    }
                                                }
                                            } else if (games.isEmpty()) {
                                                GamingLibraryEmptyState(
                                                    message = "No games match this view",
                                                    actionLabel = "Clear search and filters",
                                                    actionModifier = Modifier.focusRequester(emptyLibraryFocus.primary),
                                                    onAction = {
                                                        searchFocus.requestFocus()
                                                        clearLibraryFilters()
                                                    },
                                                )
                                            } else {
                                                GamingLibraryGrid(
                                                    entries = games,
                                                    state = libraryScroll,
                                                    cardSize = cardSize,
                                                    gridTop = Space.Sm,
                                                    entryKey = { it.id },
                                                    modifier = Modifier.onPad(preview = true) { press ->
                                                        val direction = gridDirection(press.action) ?: return@onPad false
                                                        val focusedId = focusedLibraryGame ?: return@onPad false
                                                        libraryPad.focused = gameIndices[focusedId] ?: return@onPad false
                                                        PadModality.padDriving()
                                                        // Up at the top returns to the filter controls.
                                                        libraryPad.move(direction) || direction != FocusDirection.Up
                                                    },
                                                ) { index, game, width ->
                                                    LibraryCapsule(
                                                        connection, game, width, requester = libraryPad.requester(index),
                                                        running = game.id in confirmedRunningIds,
                                                        canPlay = game.canPlayFromLibrary(confirmedRunningIds),
                                                        namesUnderImages = namesUnderImages,
                                                        restoreFocus = returnFocus == game.id,
                                                        restored = { acknowledgeLibraryFocus(game.id) },
                                                        openOptions = { origin ->
                                                            openLibraryGame(game.id, origin, playNow = false, openOptions = true)
                                                        },
                                                        onFocus = { focused, coordinates ->
                                                            if (focused) {
                                                                focusedLibraryGame = game.id
                                                                focusedLibraryCoordinates = coordinates
                                                            } else if (focusedLibraryGame == game.id) {
                                                                focusedLibraryGame = null
                                                                focusedLibraryCoordinates = null
                                                            }
                                                        },
                                                    ) { origin, playNow ->
                                                        openLibraryGame(game.id, origin, playNow)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                "Folders" -> FoldersPage(
                                    connection,
                                    focusImportOnEntry = importFromEmptyLibrary,
                                    onActivity = {
                                        importFromEmptyLibrary = false
                                        auxiliaryPage = "Activity"
                                    },
                                )
                                "Downloads" -> DownloadsPage(
                                    connection, folder = downloadFolder, onFolderChange = { downloadFolder = it },
                                    onActivity = { auxiliaryPage = "Activity" },
                                )
                                "Activity" -> {
                                    if (keyboardSmoke != null) LaunchedEffect(Unit) {
                                        uiLog("ui: rendered Activity")
                                        keyboardSmoke.report(GamingSmokeStep.QUICK_SYSTEM_ACTIVITY)
                                    }
                                    ActivityPage(
                                        connection,
                                        onViewUpdates = ::openGameUpdates,
                                        requestedJob = requestedActivityJob,
                                        onJobOpened = { requestedActivityJob = null },
                                    )
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
            if (animateLibraryBackdrop) {
                PythiaLibraryBackdropPass(
                    backdrop, EsDeViewLayer.ABOVE_PRIMARY, backdropGroup, true,
                    themeTransitions, themeGeometry, connection, shellMenuOpen,
                )
            }
        }
        val windowLayers = remember(themeLayers) { themeLayers.filter { it.pass == EsDeViewLayer.WINDOW } }
        if (themedHome) {
            homeWindowBounds?.let { (origin, size) ->
                val offset = origin - shellOrigin
                Box(
                    Modifier.absoluteOffset { IntOffset(offset.x.roundToInt(), offset.y.roundToInt()) }
                        .size(size.width, size.height)
                        .clipToBounds(),
                ) {
                    PythiaThemeWindow(homeWindowLayers, size.width, size.height, shellMenuOpen)
                }
            }
        } else if (windowLayers.isNotEmpty()) {
            PythiaThemeWindow(windowLayers, themeGeometry.widthDp.dp, themeGeometry.heightDp.dp, shellMenuOpen)
        }
        if (systemViewFade.running) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = systemViewFade.opacity }.background(Color.Black))
        }
        val runningCards = remember(connected, runningGames, libraryCards) {
            if (!connected) emptyList() else {
                val byId = libraryCards.orEmpty().associateBy(Card::id)
                runningGames.keys.mapNotNull(byId::get)
            }
        }
        fun openRunningGameControls(game: Card) {
            gamingNav.openSection(GamingSection.PC_GAMES)
            openLibraryGame(game.id, null, playNow = false, openOptions = true)
        }
        GamingShellMenuOverlays(
            menus = menus,
            quickAvailable = connected,
            mainMenu = { dismiss ->
                if (keyboardSmoke != null && selected != null) {
                    LaunchedEffect(selected) {
                        uiLog("ui: opened Main Menu over game detail id=$selected")
                        keyboardSmoke.report(GamingSmokeStep.DETAIL_MAIN_MENU)
                    }
                }
                val runningCard = runningCards.firstOrNull()
                PythiaGamingNavigation(
                    current = pythiaMenuSection(auxiliaryPage, gamingNav.section),
                    dismiss = dismiss,
                    openQuickMenu = if (connected) ::openQuickMenu else null,
                    runningTitle = runningCard?.title,
                    openRunningGame = { runningCard?.let(::openRunningGameControls) },
                ) { section ->
                    if (hasHomeGroup()) systemFilter = emptySet()
                    pendingPlayId = null
                    pendingOptionsId = null
                    if (section != GamingSection.PC_GAMES || selected == null) returnFocus = null
                    when (section) {
                        GamingSection.DOWNLOADS -> {
                            gamingNav.back()
                            auxiliaryPage = "Downloads"
                        }
                        GamingSection.SETTINGS -> openSettings()
                        GamingSection.GAMES -> if (onSharedHome != null) {
                            onSharedHome(GamingSection.GAMES)
                        } else {
                            gamingNav.openSection(GamingSection.PC_GAMES)
                            auxiliaryPage = null
                        }
                        else -> {
                            gamingNav.openSection(section)
                            auxiliaryPage = null
                        }
                    }
                    saveSearch = ""
                    saveKeys = emptySet()
                }
            },
            quickMenu = { startSection, requestId, dismiss ->
                if (keyboardSmoke != null && selected != null) {
                    LaunchedEffect(selected) {
                        uiLog("ui: opened Quick Menu over game detail id=$selected")
                        keyboardSmoke.report(GamingSmokeStep.DETAIL_QUICK_MENU)
                    }
                }
                var jobsRetry by remember(connection) { mutableIntStateOf(0) }
                val jobs = rememberPythiaJobs(connection, jobsRetry)
                PythiaQuickMenu(
                    onDismiss = dismiss,
                    openLeftMenu = ::openLeftMenu,
                    downloadsActive = jobs.pythiaActiveJobs().isNotEmpty(),
                    startSection = startSection,
                    startRequestId = requestId,
                    panels = quickPanels,
                    catalogHost = quickCatalogHost,
                ) { section, close ->
                    if (section == QuickSection.DOWNLOADS && keyboardSmoke != null) {
                        LaunchedEffect(Unit) {
                            uiLog("ui: reached Quick Menu Downloads")
                            keyboardSmoke.report(GamingSmokeStep.QUICK_DOWNLOADS)
                        }
                        val stoppedGame = quickQuitAccepted?.takeIf { runningSnapshot.current && it !in runningGames }
                        LaunchedEffect(stoppedGame) {
                            if (stoppedGame != null) {
                                uiLog("ui: Quick Menu returned to Downloads after stopping id=$stoppedGame")
                                keyboardSmoke.report(GamingSmokeStep.AFTER_QUIT)
                            }
                        }
                    }

                    when (section) {
                        QuickSection.APPS -> {
                            LaunchedEffect(Unit) { runningRefresh++ }
                            PythiaRunningGamesPane(
                                connection, runningCards, runningSnapshot, runningGameActions, keyboardSmoke,
                                onRetry = { runningRefresh++ },
                                onQuitAccepted = { if (keyboardSmoke != null) quickQuitAccepted = it },
                                onOpen = { game ->
                                    openRunningGameControls(game)
                                    close()
                                },
                            )
                        }
                        QuickSection.DOWNLOADS -> PythiaQuickDownloadsPane(
                            jobs = jobs,
                            onRetry = { jobsRetry++ },
                            onDismiss = close,
                            keyboardSmoke = keyboardSmoke,
                            onActivity = { openActivity(); close() },
                            onOpenJob = { job -> openActivity(job); close() },
                            onViewUpdates = {
                                openGameUpdates()
                                close()
                            },
                            onManage = {
                                openDownloads()
                                close()
                            },
                        )
                        QuickSection.SYSTEM -> PythiaQuickSystemPane(
                            onSettings = {
                                openSettings()
                                close()
                            },
                            onActivity = { openActivity(); close() },
                            keyboardSmoke = keyboardSmoke != null,
                        )
                        else -> Unit
                    }
                }
            },
        )
        if (screensaverShowing && screensaverAllowed) {
            val content = screensaverLook.content
            val candidates = remember(libraryCards, content) {
                libraryCards.orEmpty().mapNotNull { card ->
                    val hasArtwork = when (content) {
                        ScreensaverContent.COVERS -> "cover" in card.art
                        ScreensaverContent.SCREENSHOTS -> "steam" in card.stores
                        else -> false
                    }
                    if (hasArtwork) GamingScreensaverSlide(card.title, card.id) else null
                }
            }
            val slides by produceState<List<GamingScreensaverSlide>?>(null, connection, candidates, content) {
                value = if (content != ScreensaverContent.SCREENSHOTS) candidates else buildList {
                    for (candidate in candidates.shuffled()) {
                        val art = connection.call { getGameArtList(candidate.media).asAnswer() }
                        if (art.rows("screenshots").isNotEmpty()) add(candidate)
                        if (size >= 200) break
                    }
                }
            }
            GamingScreensaver(
                look = screensaverLook,
                slides = slides,
                nowMillis = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
                formatClock = { formatPythiaEsDeDate(it / 1000L, "%H:%M") },
                onDismiss = ::dismissScreensaver,
            ) { gameId, modifier, onUnavailable ->
                val role = if (content == ScreensaverContent.SCREENSHOTS) "screenshot" else "cover"
                GameCover(connection, gameId, role = role, imageModifier = modifier, onImageUnavailable = onUnavailable)
            }
        }
        launchPresentation?.let { launch ->
            val gameId = launch.id
            val artwork = libraryCards?.firstOrNull { it.id == gameId }?.art.orEmpty()
            GamingLaunchFeedback(
                presentation = launch,
                attempt = launchFeedback.attempt,
                screenOrigin = { it.positionInRoot() },
                artworkCandidates = gamingLaunchArtwork(
                    wide = wideGameArtworkRoles.filter { it in artwork },
                    cover = "cover".takeIf { it in artwork },
                ),
            ) { role, modifier, scale, onUnavailable ->
                GameCover(
                    connection, gameId,
                    role = role,
                    imageModifier = modifier,
                    contentScale = scale,
                    onImageUnavailable = onUnavailable,
                )
            }
        }
    }
    if (gameSearchOpen && (page == "Home" || themedGroupList)) {
        val searchingFromHome = page == "Home"
        val searchCards = if (searchingFromHome) libraryCards.orEmpty() else sortedLibraryCards
        var draft by remember { mutableStateOf(if (searchingFromHome) TextFieldValue() else query) }
        val matches = remember(searchCards, draft.text) {
            if (draft.text.isBlank()) emptyList()
            else {
                val text = draft.text.trim()
                val filter = GamingSearch(text, normalize = ::normalizeSearchText)
                val normalizedQuery = normalizeSearchText(text)
                searchCards.asSequence()
                    .filter { filter.matches(it.title) }
                    .map { it to SearchRank.score(normalizeSearchText(it.title), normalizedQuery) }
                    .sortedBy { it.second }
                    .take(12)
                    .map { it.first }
                    .toList()
            }
        }
        var selectedResultId by remember { mutableStateOf<String?>(null) }
        val result = matches.indexOfFirst { it.id == selectedResultId }
        LaunchedEffect(matches) {
            if (result < 0) selectedResultId = null
        }
        fun applySearch(game: Card? = null) {
            if (searchingFromHome) {
                clearLibraryFilters()
                gamingNav.openSection(GamingSection.PC_GAMES)
            }
            gridFollow.typed(draft.text.trim(), searchClock.elapsedNow().inWholeMilliseconds)
            gridFollow.flush()?.let { search = it }
            query = draft
            menuReturn = null
            searchSubmitted = game == null
            gameSearchOpen = false
            if (game != null) openLibraryGame(game.id, origin = null, playNow = false)
        }
        val focus = remember { FocusRequester() }
        PythiaGamingDialog(onDismissRequest = { gameSearchOpen = false }) {
            val searchWindow = LocalWindowInfo.current
            GamingSearchPanel(
                title = "Search",
                modifier = Modifier.onPad(preview = true) { press ->
                    when (press.action) {
                        GamepadAction.DOWN, GamepadAction.UP -> {
                            val next = gamingSearchMove(result, matches.size, press.action) ?: return@onPad false
                            menuMoveSound(next != result, press.repeat)?.let(browseCue)
                            selectedResultId = matches.getOrNull(next)?.id
                        }
                        GamepadAction.A -> applySearch(matches.getOrNull(result))
                        GamepadAction.B, GamepadAction.BACK -> gameSearchOpen = false
                        else -> return@onPad false
                    }
                    true
                },
            ) {
                GamingSearchField(
                    value = draft,
                    onValueChange = {
                        if (it.text != draft.text) selectedResultId = null
                        draft = it
                    },
                    placeholder = "Search games",
                    modifier = Modifier.padding(top = 12.dp).focusRequester(focus),
                    onSubmit = { applySearch(matches.getOrNull(result)) },
                    submitWithConfirm = false,
                    cursorOnField = result < 0,
                )
                ShellChip("Search", onClick = { applySearch() })
                if (draft.text.isNotBlank() && matches.isEmpty()) {
                    Text("No games match your search", color = MenuTokens.OnSurfaceMuted)
                }
                matches.forEach { game -> key(game.id) {
                    val system = game.systems.firstOrNull(String::isNotBlank)?.let { systemNames.systemDisplayName(it) }
                    val availability = if (game.installed) ValueFormat.State.INSTALLED else ValueFormat.State.NOT_INSTALLED
                    GamingSearchResultRow(
                        action = ActionRow(
                            game.title,
                            detail = listOfNotNull(system, availability.label).joinToString(" · "),
                            onSelect = { applySearch(game) },
                        ),
                        selected = game.id == selectedResultId,
                        cover = if ("cover" in game.art) {
                            { modifier ->
                                GameCover(
                                    connection,
                                    game.id,
                                    thumbnail = true,
                                    imageModifier = modifier,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                )
                            }
                        } else null,
                    )
                } }
            }
            LaunchedEffect(focus) {
                if (requestFocusWhenAttached(focus, "Gaming Mode search") && searchingFromHome && keyboardSmoke != null) {
                    snapshotFlow { searchWindow.isWindowFocused }.first { it }
                    uiLog(if (homeSearchFocusLogged) "ui: focused Home search again" else "ui: focused Home search")
                    homeSearchFocusLogged = true
                }
            }
            if (searchingFromHome && keyboardSmoke != null) {
                var selectedFixture by remember { mutableStateOf(false) }
                LaunchedEffect(selectedResultId) {
                    when {
                        selectedResultId == "launch-fixture" -> {
                            selectedFixture = true
                            uiLog("ui: Home search selected game id=launch-fixture")
                        }
                        selectedFixture && selectedResultId == null -> {
                            uiLog("ui: Home search returned cursor to field")
                            keyboardSmoke.report(GamingSmokeStep.HOME_SEARCH_CURSOR_RETURN)
                        }
                    }
                }
                LaunchedEffect(matches) {
                    if (matches.any { it.id == "launch-fixture" }) {
                        uiLog("ui: Home search found game id=launch-fixture")
                        keyboardSmoke.report(GamingSmokeStep.HOME_SEARCH_RESULT)
                    }
                }
            }
        }
    }
    if (connected && sortingLibrary && page == "Library" && selected == null) {
        val dismissSort = {
            if (themedGroupList) {
                sortingLibrary = false
                restoreGroupedFocus = true
            } else closeSort()
        }
        PythiaGamingDialog(onDismissRequest = dismissSort) {
            GamingLibrarySortSheet(
                choices = desktopLibrarySorts.map { choice ->
                    GamingSortChoice(choice.label, choice.orderLabel(choice == sort && sortReversed))
                },
                current = desktopLibrarySorts.indexOf(sort),
                onChoose = { index ->
                    val next = desktopLibrarySorts[index]
                    sortReversed = next == sort && !sortReversed
                    sort = next
                },
                onDismiss = dismissSort,
                onMove = { _, _ -> PadModality.padDriving() },
            )
        }
    }
    if (connected && managingCollections) {
        ManageCollectionsDialog(connection, collections, collectionError, loadingCollections, onRefresh = refreshCollections) {
            managingCollections = false
        }
    }
}

private data class PythiaShellRoute(val place: ShellPlace, val auxiliaryPage: String?) {
    val page: String
        get() = auxiliaryPage ?: if (place == ShellPlace.Section(GamingSection.HOME)) "Home" else "Library"
}
