package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import dev.droidtop.library.theme.EsDeThemeElement
import dev.droidtop.library.theme.EsDeThemeView
import dev.droidtop.library.theme.EsDeTransitionAnimation
import dev.droidtop.library.theme.EsDeViewTransition
import dev.droidtop.library.theme.primaryListElement
import dev.droidtop.library.theme.strOrNull
import dev.droidtop.shell.gamepad.theme.EsDeAnimatedViews
import dev.droidtop.shell.gamepad.theme.EsDeSingleViewTransition
import dev.droidtop.shell.gamepad.theme.rememberEsDeViewSnapshot
import dev.droidtop.shell.gamepad.theme.EsDeTransitionContext
import dev.droidtop.shell.gamepad.theme.EsDeLayerMotion
import dev.droidtop.shell.gamepad.theme.esDeStationaryLayer
import dev.droidtop.shell.gamepad.theme.motionIn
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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GameAction
import dev.droidtop.lib.ui.format.GamingSearch
import dev.droidtop.library.integrations.SearchRank
import dev.droidtop.lib.ui.format.gamingLibrarySort
import dev.droidtop.lib.ui.format.ValueFormat
import dev.droidtop.shell.gamepad.esDeHelpRowOwner
import dev.droidtop.shell.gamepad.GamingDetailSurface
import dev.droidtop.shell.gamepad.GamingDetailTransition
import dev.droidtop.shell.gamepad.blockGamingPageInput
import dev.droidtop.shell.gamepad.Corners
import dev.droidtop.shell.gamepad.GamingLaunchFailure
import dev.droidtop.shell.gamepad.ActionRow
import dev.droidtop.shell.gamepad.ActionTextRow
import dev.droidtop.shell.gamepad.GamingActionSheetItems
import dev.droidtop.shell.gamepad.GamingInPlaceTextField
import dev.droidtop.shell.gamepad.GamingSheetActionRow
import dev.droidtop.shell.gamepad.gamingFavouriteActionLabel
import dev.droidtop.shell.gamepad.GamingActionSheet
import dev.droidtop.shell.gamepad.AnchorRect
import dev.droidtop.shell.gamepad.GamingLibraryJumpMenu
import dev.droidtop.shell.gamepad.GamingLibraryOptionsBody
import dev.droidtop.shell.gamepad.gamingLibraryLetterTargets
import dev.droidtop.shell.gamepad.gamingLibraryQueryActions
import dev.droidtop.shell.gamepad.GamingGameActionMenu
import dev.droidtop.shell.gamepad.GamingMenuPanel
import dev.droidtop.shell.gamepad.gamingMenuMove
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
import dev.droidtop.shell.gamepad.GamingMediaViewer
import dev.droidtop.shell.gamepad.gamingMetadataFacts
import dev.droidtop.library.settings.GamingQuitPrompt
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
import dev.droidtop.shell.gamepad.ShellProgressBar
import dev.droidtop.shell.gamepad.HelpRowClaim
import dev.droidtop.shell.gamepad.HelpRowOwner
import dev.droidtop.shell.gamepad.gamingShellOverlayInput
import dev.droidtop.shell.gamepad.GamingLaunchPresentation
import dev.droidtop.shell.gamepad.gamingLaunchArtwork
import dev.droidtop.shell.gamepad.GamingLaunchFeedback
import dev.droidtop.shell.gamepad.GamingLaunchFeedbackState
import dev.droidtop.shell.gamepad.gamingThemeGround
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
import dev.droidtop.shell.gamepad.input.PadPress
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.requestFocusWhenAttached
import dev.droidtop.shell.gamepad.pc.CardSize
import dev.droidtop.shell.gamepad.pc.GamingEmptyLibrary
import dev.droidtop.shell.gamepad.pc.GamingEmptyLibraryFocus
import dev.droidtop.shell.gamepad.pc.GamingLibraryLoading
import dev.droidtop.shell.gamepad.pc.GamingLibraryEmptyState
import dev.droidtop.shell.gamepad.pc.GamingLibraryControls
import dev.droidtop.shell.gamepad.pc.GamingLibraryGrid
import dev.droidtop.shell.gamepad.pc.GamingLibraryDisplayOption
import dev.droidtop.shell.gamepad.pc.gamingLibraryDisplayOptions
import dev.droidtop.shell.gamepad.pc.handleGamingLibraryEntryAction
import dev.droidtop.shell.gamepad.pc.GridFollow
import dev.droidtop.shell.gamepad.pc.GRID_FOLLOW_MS
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.ShellWindow
import dev.droidtop.shell.gamepad.pc.GamingPrimaryAction
import dev.droidtop.shell.gamepad.QuickGlyph
import dev.droidtop.shell.gamepad.QuickGlyphIcon
import dev.droidtop.shell.gamepad.pc.GamingPageHero
import dev.droidtop.shell.gamepad.pc.gamingPageStatus
import dev.droidtop.shell.gamepad.pc.gamingPageReadiness
import dev.droidtop.shell.gamepad.pc.PageStatusTone
import dev.droidtop.shell.gamepad.pc.GamingPageFolderActions
import dev.droidtop.shell.gamepad.pc.GamingPageFolderControls
import dev.droidtop.shell.gamepad.pc.GamingPageLaunchStatus
import dev.droidtop.shell.gamepad.pc.GamingPageRunningStatus
import dev.droidtop.shell.gamepad.pc.GamingGamePageUnavailable
import dev.droidtop.shell.gamepad.pc.GamingFocusedGamePage
import dev.droidtop.shell.gamepad.pc.gamingFocusedGameDetails
import dev.droidtop.shell.gamepad.pc.GamingPagePositions
import dev.droidtop.shell.gamepad.pc.PageButton
import dev.droidtop.shell.gamepad.pc.rememberGamingPageFocus
import dev.droidtop.shell.gamepad.pc.GamingPageActions
import dev.droidtop.shell.gamepad.pc.GamingEditableStoreLink
import dev.droidtop.shell.gamepad.pc.gamingPageStoreLinks
import dev.droidtop.shell.gamepad.pc.gamingSourceLinkFact
import dev.droidtop.shell.gamepad.pc.gamingFocusedDetailFacts
import dev.droidtop.shell.gamepad.pc.gamingExtraFact
import dev.droidtop.shell.gamepad.pc.gamingActivityFact
import dev.droidtop.shell.gamepad.pc.gamingPageActivity
import dev.droidtop.shell.gamepad.pc.gamingPlayHistoryFacts
import dev.droidtop.shell.gamepad.pc.gamingPlayTime
import dev.droidtop.shell.gamepad.pc.gamingPageVersions
import dev.droidtop.shell.gamepad.pc.gamingVersionUpdateFact
import dev.droidtop.shell.gamepad.pc.gamingVersionPreferenceFacts
import dev.droidtop.shell.gamepad.pc.gamingOverviewFacts
import dev.droidtop.shell.gamepad.input.activeHintPairs
import dev.droidtop.shell.gamepad.input.SystemBrowserHints
import dev.droidtop.shell.gamepad.input.themedGameListHints
import dev.droidtop.shell.gamepad.pc.PageTab
import dev.droidtop.shell.gamepad.pc.rememberGamingPageTabsState
import dev.droidtop.shell.gamepad.pc.StripFact
import dev.mytop.pythia.ui.backend.Card
import dev.mytop.pythia.ui.backend.GetGameDetailResult
import dev.mytop.pythia.ui.backend.GetLaunchChoicesResult
import dev.mytop.pythia.ui.backend.GetPlayStateResult
import dev.mytop.pythia.ui.backend.GameFields
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    onSharedHome: (() -> Unit)? = null,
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
        LaunchedEffect(page) { if (page == "Home") onSharedHome() }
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
    val shellMenuOpen = menus.leftOpen || (connected && (menus.quickOpen || libraryOptionsOpen || managingCollections))
    fun saveMenuReturn() {
        if (shellMenuOpen) return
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
            onConsumed = { menuReturn = null },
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
                            gamingNav.back()
                            auxiliaryPage = "Settings"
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
                                "Accounts" -> AccountsPage(connection)
                                "Plugins" -> PluginsPage(connection)
                                "Devices" -> DevicesPage(
                                    connection,
                                    codePairingRequest = codePairingRequest,
                                    submittingPairingCode = submittingPairingCode,
                                    onSubmitPairingCode = { code ->
                                        if (!submittingPairingCode) {
                                            submittingPairingCode = true
                                            codePairingRequest = null
                                            pairingScope.launch {
                                                try {
                                                    codePairingRequest = connection.call { pairWithCode(code) }
                                                } finally {
                                                    submittingPairingCode = false
                                                }
                                            }
                                        }
                                    },
                                    onActivity = { auxiliaryPage = "Activity" },
                                )
                                "Save backups" -> key(selected) {
                                    SaveBackupsPage(
                                        connection, initialQuery = saveSearch, gameKeys = saveKeys, gameId = selected,
                                        onBack = if (selected != null) ({ auxiliaryPage = null }) else null,
                                        onShowAll = if (selected != null) ({
                                            gamingNav.back()
                                            returnFocus = null
                                            saveSearch = ""
                                            saveKeys = emptySet()
                                        }) else null,
                                    )
                                }
                                "Settings" -> SettingsPage(
                                    connection,
                                    offeredUpdate = automaticUpdate,
                                    onUpdateChannelChanged = {
                                        automaticUpdate = null
                                        dismissedUpdate = null
                                        updateChannelRevision++
                                    },
                                    onActivity = { auxiliaryPage = "Activity" },
                                    appearance = appearance,
                                )
                                "Diagnostics" -> Column(
                                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("Diagnostics", style = MaterialTheme.typography.titleLarge)
                                    DiagnosticActions(connection)
                                    DiagnosticLog(connection)
                                    var refresh by remember(connection) { mutableIntStateOf(0) }
                                    var refreshedInfo by remember(connection) { mutableStateOf<Answer?>(null) }
                                    var openingFolder by remember(connection) { mutableStateOf(false) }
                                    var folderResult by remember(connection) { mutableStateOf<Answer?>(null) }
                                    val diagnosticsScope = rememberCoroutineScope()
                                    LaunchedEffect(connection, refresh) {
                                        if (refresh > 0) refreshedInfo = connection.call { getSystemInfo() }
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
                                                            folderResult = connection.call { openPath(path) }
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
                "Settings" -> SettingsPage(
                    connection,
                    offeredUpdate = automaticUpdate,
                    onUpdateChannelChanged = {
                        automaticUpdate = null
                        dismissedUpdate = null
                        updateChannelRevision++
                    },
                    onActivity = { page = "Activity" },
                )
                "Diagnostics" -> Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Diagnostics", style = MaterialTheme.typography.titleLarge)
                    DiagnosticActions(connection)
                    DiagnosticLog(connection)
                    var refresh by remember(connection) { mutableIntStateOf(0) }
                    var refreshedInfo by remember(connection) { mutableStateOf<Answer?>(null) }
                    var openingFolder by remember(connection) { mutableStateOf(false) }
                    var folderResult by remember(connection) { mutableStateOf<Answer?>(null) }
                    val diagnosticsScope = rememberCoroutineScope()
                    LaunchedEffect(connection, refresh) {
                        if (refresh > 0) refreshedInfo = connection.call { getSystemInfo() }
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
                                            folderResult = connection.call { openPath(path) }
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
        ManageCollectionsDialog(connection, collections, collectionError, loadingCollections, onRefresh = refreshCollections) {
            managingCollections = false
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
                    section = gamingNav.section,
                    auxiliaryPage = auxiliaryPage,
                    dismiss = dismiss,
                    openQuickMenu = if (connected) ::openQuickMenu else null,
                    runningTitle = runningCard?.title,
                    openRunningGame = { runningCard?.let(::openRunningGameControls) },
                ) { destination ->
                    if (hasHomeGroup()) systemFilter = emptySet()
                    pendingPlayId = null
                    pendingOptionsId = null
                    val section = destination.section
                    if (section != GamingSection.PC_GAMES || selected == null) returnFocus = null
                    if (section != null) {
                        gamingNav.openSection(section)
                        auxiliaryPage = null
                    } else {
                        gamingNav.back()
                        auxiliaryPage = destination.page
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
                        QuickSection.PLUGINS -> PluginsPage(connection)
                        QuickSection.SYSTEM -> PythiaQuickSystemPane(
                            onSettings = {
                                gamingNav.back()
                                auxiliaryPage = "Settings"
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

@Composable
private fun PythiaListOptions(
    games: List<Card>,
    displayOptions: List<GamingLibraryDisplayOption>,
    displayOptionsEnabled: Boolean,
    displayPreferenceError: Answer?,
    refresh: ActionRow,
    smoke: Boolean,
    onDismiss: () -> Unit,
    onFilter: () -> Unit,
    onSort: () -> Unit,
    onSearch: () -> Unit,
    onJumpTo: (Card) -> Unit,
) {
    val jumpMenu = remember { GamingLibraryJumpMenu() }
    val firstByLetter = remember(games) { gamingLibraryLetterTargets(games, Card::title) }
    val back: () -> Unit = { jumpMenu.back(onDismiss) }
    val jump: (Int) -> Unit = { onJumpTo(games[it]) }
    PythiaGamingDialog(onDismissRequest = back) {
        if (smoke) {
            val dialogWindow = LocalWindowInfo.current
            LaunchedEffect(dialogWindow) {
                snapshotFlow { dialogWindow.isWindowFocused }.first { it }
                withFrameNanos { }
                uiLog("ui: reached Library list options")
            }
        }
        val actions = buildList {
            addAll(gamingLibraryQueryActions(
                onDismiss, onSort, onFilter,
                search = ActionRow("Search", onSelect = {
                    onDismiss()
                    onSearch()
                }),
            ))
            addAll(jumpMenu.gameActions(games.size, jump, onDismiss))
            for (option in displayOptions) {
                add(ActionRow(
                    title = option.label,
                    switchOn = option.checked,
                    onSelect = option.onSelect.takeIf { displayOptionsEnabled },
                ))
            }
            add(refresh)
            add(ActionRow("Close", onSelect = onDismiss))
        }
        val title = if (jumpMenu.pickingLetter) "Jump to letter" else "List options"
        if (smoke) {
            var visitedLetters by remember { mutableStateOf(false) }
            val selectedAction = actions.getOrNull(jumpMenu.focus.intValue)?.title
            LaunchedEffect(jumpMenu.pickingLetter, selectedAction) {
                if (jumpMenu.pickingLetter && !visitedLetters) {
                    visitedLetters = true
                    uiLog("ui: reached Library letter picker")
                } else if (!jumpMenu.pickingLetter && visitedLetters && selectedAction == "Jump to letter") {
                    uiLog("ui: restored Library letter action focus")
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
        GamingLibraryOptionsBody(
            menu = jumpMenu,
            actions = actions,
            letters = jumpMenu.letterActions(firstByLetter, jump, onDismiss),
            onDismiss = onDismiss,
            displayOptions = displayOptions,
            selectOnHover = true,
            panel = { onPad, content ->
                GamingMenuPanel(
                    modifier = Modifier.width(LocalShellWindow.current.panelWidth(520.dp)),
                    focusLabel = title,
                    title = title,
                    onPad = onPad,
                ) {
                    content()
                    if (!jumpMenu.pickingLetter) displayPreferenceError?.let { AnswerMessage(it) }
                }
            },
        )
    }
}

private fun libraryFilterOptions(values: List<String>): List<String> =
    values.filter(String::isNotBlank).distinct().sortedWith(compareBy { it.lowercase() })

@Composable
private fun LibraryCapsule(
    connection: PythiaConnection,
    game: Card,
    width: androidx.compose.ui.unit.Dp,
    requester: FocusRequester,
    running: Boolean,
    canPlay: Boolean,
    namesUnderImages: Boolean,
    restoreFocus: Boolean,
    restored: () -> Unit,
    onFocus: (Boolean, LayoutCoordinates?) -> Unit,
    openOptions: (Rect?) -> Unit,
    open: (Rect?, Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    LaunchedEffect(restoreFocus, requester) {
        if (restoreFocus) {
            if (requestFocusWhenAttached(requester, "Library game")) restored()
        }
    }
    val caption = listOfNotNull(
        if (running) "Running" else if (game.installed) "Installed" else "Not installed",
        "Not identified".takeIf { game.unidentified == true },
        "Update found".takeIf { game.hasUpdate },
    ).joinToString(" · ")
    PythiaGameCapsule(
        connection = connection,
        game = game,
        caption = caption,
        selected = focused,
        width = width,
        onOpen = { origin -> open(origin, false) },
        onOptions = openOptions,
        onPlay = if (canPlay) {
            { origin -> open(origin, true) }
        } else null,
        modifier = Modifier.focusRequester(requester)
            .onGloballyPositioned {
                coordinates = it
                if (focused) onFocus(true, it)
            }
            .onFocusChanged {
                focused = it.isFocused
                onFocus(focused, coordinates)
            },
        nameUnder = namesUnderImages,
        thumbnail = true,
    )
}

private fun LayoutCoordinates?.visibleMenuAnchor(): AnchorRect? =
    this?.takeIf { it.isAttached }?.boundsInWindow()
        ?.takeIf { it.width > 0f && it.height > 0f }?.let {
            AnchorRect(it.left.roundToInt(), it.top.roundToInt(), it.right.roundToInt(), it.bottom.roundToInt())
        }

@Composable
private fun PythiaRunWithMenu(
    anchor: AnchorRect?,
    choices: TypedAnswer<GetLaunchChoicesResult>?,
    result: Answer?,
    busy: Boolean,
    refreshing: Boolean,
    retry: () -> Unit,
    save: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val fields = (choices as? TypedAnswer.Ok)?.value
    val currentExe = fields?.current?.exe.orEmpty()
    val currentVia = fields?.current?.via
    val manual = fields?.chose == true
    val options = fields?.let(::launchOptions).orEmpty()
    val canChoose = !busy && !refreshing
    val actions = buildList<ActionRow> {
        if (choices is TypedAnswer.Other) {
            add(ActionRow("Retry launch options", onSelect = retry.takeIf { canChoose }))
        }
        options.distinct().forEach { option ->
            val currentOption = option.exe == currentExe && option.via == currentVia
            val method = if (option.via == "wine") "with Wine" else "natively"
            if (!manual || !currentOption) {
                val label = if (currentOption) "Keep ${option.exe} $method as my choice" else "Choose ${option.exe} $method"
                add(ActionRow(label, onSelect = if (canChoose) ({ save(option.exe, option.via) }) else null))
            }
        }
        if (manual) add(ActionRow("Use automatic choice", onSelect = if (canChoose) ({ save("", "native") }) else null))
    }
    GamingGameActionMenu(
        title = dev.droidtop.shell.gamepad.pc.RUN_WITH,
        anchor = anchor,
        actions = actions,
        onDismiss = onDismiss,
        popup = { at, content -> PythiaMenuPopup(onDismiss, at) { content() } },
        dialog = { content -> PythiaGamingDialog(onDismissRequest = onDismiss) { content() } },
    ) {
        when {
            busy -> LoadingStatus("Saving launch choice…")
            choices == null || refreshing -> LoadingStatus("Reading launch options…")
            choices is TypedAnswer.Other -> AnswerMessage(choices.answer)
            options.isEmpty() -> Text("No compatible launch programs were found in this folder.")
        }
        if (currentExe.isNotBlank()) {
            val method = if (currentVia == "wine") "with Wine" else "natively"
            Text("Play starts $currentExe $method.")
            Text(if (manual) "Custom choice" else "Automatic choice")
        }
        if (options.any { it.via == "wine" } && fields?.wine.isNullOrBlank()) {
            Text("Wine is required for the Windows programs listed here. Pythia could not find it.")
        }
        result?.let { AnswerMessage(it, "Launch choice saved.") }
    }
}

private data class PythiaShellRoute(val place: ShellPlace, val auxiliaryPage: String?) {
    val page: String
        get() = auxiliaryPage ?: if (place == ShellPlace.Section(GamingSection.HOME)) "Home" else "Library"
}

private data class ThemedBackdropSnapshot(
    val layers: List<ThemeBackdropLayer>,
    val games: EsDeGameSelections<Card>,
    val system: EsDeSystemContext?,
    val metadata: ThemeGameMetadata?,
)

@Composable
private fun PythiaLibraryBackdropPass(
    snapshot: ThemedBackdropSnapshot,
    pass: EsDeViewLayer,
    group: String,
    animate: Boolean,
    animations: Map<EsDeViewTransition, EsDeTransitionAnimation>,
    geometry: ShellWindow,
    connection: PythiaConnection,
    menuOpen: Boolean,
) {
    val draw: @Composable (ThemedBackdropSnapshot, EsDeTransitionContext?) -> Unit = { view, transition ->
        val layers = remember(view.layers, pass) { view.layers.filter { it.pass == pass } }
        if (layers.isNotEmpty()) {
            Box(Modifier.fillMaxSize()) {
                layers.forEach { layer ->
                    val motion = layer.element.motionIn(transition)
                    if (motion != EsDeLayerMotion.HIDDEN) {
                        val position = Modifier.esDeStationaryLayer(motion, transition)
                        key(layer.element.key) {
                            PythiaThemeBackdrop(
                                listOf(layer), geometry.widthDp.dp, geometry.heightDp.dp,
                                connection, view.games, menuOpen, view.system, position, gameMetadata = view.metadata,
                            )
                        }
                    }
                }
            }
        }
    }
    if (animate) {
        EsDeAnimatedViews(group, animations, Modifier.fillMaxSize()) { _, transition ->
            draw(rememberEsDeViewSnapshot(snapshot, transition.outgoing), transition)
        }
    } else {
        draw(snapshot, null)
    }
}

private data class ThemedGameListSnapshot(
    val element: EsDeThemeElement?,
    val games: List<Card>,
    val focusedGame: String?,
    val focusRevision: Int,
)

private data class PendingGameLaunch(val answer: Answer.Ok, val via: String, val feedbackAttempt: Int, val afterEvent: Long)

private fun Answer.withLaunchActivityWarning(message: String): String =
    listOfNotNull(message, (this as? Answer.Ok)?.fields?.get("activity_warning")?.text()).joinToString(" ")


private val wideGameArtworkRoles = listOf("background", "banner")

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun GamePage(
    connection: PythiaConnection,
    id: String,
    artworkRoles: List<String>,
    runningGameActions: PythiaRunningGameActions,
    observedRunning: Boolean,
    keyboardSmoke: GamingSmoke? = null,
    onEditingText: (Boolean) -> Unit,
    publishHints: (List<Pair<GamepadAction, String>>, (GamepadAction) -> Unit) -> Unit,
    playOnOpen: Boolean,
    playOnOpenOrigin: Rect?,
    onPlayOnOpenHandled: () -> Unit,
    optionsOnOpen: Boolean,
    onOptionsOnOpenHandled: () -> Unit,
    launchFeedback: GamingLaunchFeedbackState<GamingLaunchPresentation>,
    backLabel: String,
    onBack: () -> Unit,
    onRemoved: () -> Unit,
    onActivity: () -> Unit,
    onFindBackups: (String, Set<String>) -> Unit,
) {
    var detail by remember(id) { mutableStateOf<TypedAnswer<GetGameDetailResult>?>(null) }
    var lastLoadedTitle by remember(id) { mutableStateOf<String?>(null) }
    var detailRetry by remember(id) { mutableIntStateOf(0) }
    var play by remember(id) { mutableStateOf<TypedAnswer<GetPlayStateResult>?>(null) }
    var choices by remember(id) { mutableStateOf<TypedAnswer<GetLaunchChoicesResult>?>(null) }
    var launchChoiceResult by remember(id) { mutableStateOf<Answer?>(null) }
    var showChoices by remember(id) { mutableStateOf(false) }
    var runningControlsOpen by remember(id) { mutableStateOf(false) }
    var gameOptionsOpen by remember(id) { mutableStateOf(false) }
    var returnToOptionsButton by remember(id) { mutableStateOf(false) }
    var showHistory by remember(id) { mutableStateOf(false) }
    var confirmWineSetup by remember(id) { mutableStateOf(false) }
    var choosingManager by remember(id) { mutableStateOf(false) }
    var showingCompatibility by remember(id) { mutableStateOf(false) }
    var showingScreenshots by remember(id) { mutableStateOf(false) }
    var editingCollections by remember(id) { mutableStateOf(false) }
    val screenshotsFocus = remember(id) { FocusRequester() }
    val collectionsFocus = remember(id) { FocusRequester() }
    var returnExtrasFocus by remember(id) { mutableStateOf<FocusRequester?>(null) }
    var editingNotes by remember(id) { mutableStateOf(false) }
    var notesDraft by remember(id) { mutableStateOf<String?>(null) }
    DisposableEffect(id) { onDispose { onEditingText(false) } }
    var notesResult by remember(id) { mutableStateOf<Answer?>(null) }
    var savingNotes by remember(id) { mutableStateOf(false) }
    var renameDraft by remember(id) { mutableStateOf<String?>(null) }
    var renameResult by remember(id) { mutableStateOf<Answer?>(null) }
    var renaming by remember(id) { mutableStateOf(false) }
    val editingText = editingNotes || renameDraft != null
    SideEffect { onEditingText(editingText) }
    var removeTitle by remember(id) { mutableStateOf<String?>(null) }
    var removing by remember(id) { mutableStateOf(false) }
    var removeError by remember(id) { mutableStateOf<Answer?>(null) }
    var versionResult by remember(id) { mutableStateOf<Answer?>(null) }
    var folderLinkResult by remember(connection, id) { mutableStateOf<Answer?>(null) }
    var folderVocabulary by remember(connection) { mutableStateOf<Answer?>(null) }
    var storeMetadata by remember(connection) { mutableStateOf<Answer?>(null) }
    LaunchedEffect(connection) { storeMetadata = connection.call { describeStoreLinks() } }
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
    var launchStatusChecks by remember(connection, id) { mutableIntStateOf(0) }
    var pendingLaunch by remember(connection, id) { mutableStateOf<PendingGameLaunch?>(null) }
    var ownedFeedbackAttempt by remember(connection, id, launchFeedback) { mutableStateOf<Int?>(null) }
    DisposableEffect(connection, id, launchFeedback) {
        onDispose { ownedFeedbackAttempt?.let { launchFeedback.dismiss(it) } }
    }
    var confirmQuit by remember(id) { mutableStateOf(false) }
    var returnToOptionsAfterQuit by remember(id) { mutableStateOf(false) }
    var quitRequest by remember(id) { mutableStateOf<Answer.Ok?>(null) }
    var confirmedLaunch by remember(connection, id) { mutableStateOf<Answer.Ok?>(null) }
    var runningStatusError by remember(id) { mutableStateOf<Answer?>(null) }
    var refreshingControls by remember(id) { mutableStateOf(true) }
    var launchFailure by remember(connection, id) { mutableStateOf<Answer?>(null) }
    var failedStoreRequest by remember(connection, id) { mutableStateOf<PythiaLaunchRequest?>(null) }
    var gameActionResult by remember(id) { mutableStateOf<Pair<Answer, String>?>(null) }
    var busy by remember(id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val gameLauncher = remember(connection) { PythiaGameLauncher(connection) }
    val reloadLock = remember(connection, id) { Mutex() }
    fun finishLaunchCheck(message: String, failed: Boolean = false) {
        val request = pendingLaunch ?: return
        pendingLaunch = null
        launchStatusChecks = 0
        launchFeedback.dismiss(request.feedbackAttempt)
        if (failed) {
            launchFailure = Answer.Error(request.answer.withLaunchActivityWarning(message))
            if (gameActionResult?.first === request.answer) gameActionResult = null
        } else if (gameActionResult?.first === request.answer) {
            gameActionResult = request.answer to request.answer.withLaunchActivityWarning(message)
        }
    }
    suspend fun refreshRunningStatus() {
        val launch = pendingLaunch
        val expectedVia = launch?.via
        val active = connection.runningGames()
        when (active) {
            is TypedAnswer.Ok -> {
                runningStatusError = null
                val runningEntries = active.value.games.filter { it.gameId == id }
                runningQuittable = runningEntries.takeIf { it.isNotEmpty() }?.any { it.quittable }
                if (runningEntries.isEmpty()) {
                    val ended = quitRequest ?: confirmedLaunch
                    if (ended != null && gameActionResult?.first === ended) {
                        gameActionResult = ended to ended.withLaunchActivityWarning("Game closed.")
                    }
                    quitRequest = null
                    confirmedLaunch = null
                }
            }
            is TypedAnswer.Other -> {
                runningQuittable = null
                runningStatusError = active.answer
            }
        }
        if (launch == null || pendingLaunch !== launch) return
        if (active is TypedAnswer.Ok && active.value.confirmsLaunch(id, expectedVia)) {
            confirmedLaunch = launch.answer
            finishLaunchCheck("Game is running.")
            if (keyboardSmoke != null) {
                uiLog("ui: backend reports running game id=$id")
                uiLog("ui: launch feedback cleared id=$id")
                keyboardSmoke.report(GamingSmokeStep.LAUNCH)
            }
            return
        }

        // A matching stop event settles this attempt even if the running-list read failed.
        val stopped = connection.launchStop(id, launch.afterEvent, expectedVia)
        val code = stopped?.exitCode
        when {
            code != null && code != 0L -> finishLaunchCheck("Game exited during startup (code $code).", failed = true)
            stopped != null ->
                finishLaunchCheck("Game started and is no longer running.")
        }
    }
    // Game start and stop events refresh the details through libraryRevision.
    // Probe only during the handoff to a launcher, before a start is known.
    val waitingForLaunch = launchStatusChecks > 0
    LaunchedEffect(connection, id, waitingForLaunch) {
        if (!waitingForLaunch) return@LaunchedEffect
        while (launchStatusChecks > 0) {
            delay(2_000)
            reloadLock.withLock {
                if (launchStatusChecks > 0) {
                    refreshRunningStatus()
                    if (launchStatusChecks == 1) {
                        // Read the current Play state before removing the local pending guard.
                        play = connection.playState(id)
                        val launch = pendingLaunch
                        val via = launch?.via
                        val message = when {
                            runningStatusError != null -> "Launch requested. Pythia couldn’t verify whether the game started."
                            launch != null && connection.sawGameStart(id, launch.afterEvent, via) ->
                                "Game started. Pythia couldn’t confirm how it exited."
                            via == "steam" -> "Launch requested in Steam. The game hasn’t appeared yet."
                            else -> "Launch requested. The game hasn’t appeared yet."
                        }
                        finishLaunchCheck(message)
                    } else if (launchStatusChecks > 1) {
                        launchStatusChecks--
                    }
                }
            }
        }
    }
    suspend fun reload(): Unit = reloadLock.withLock {
        refreshingControls = true
        try {
            // The backend handles requests in arrival order. Confirm a launch before asking for details.
            refreshRunningStatus()
            val loadedDetail = connection.gameDetail(id)
            detail = loadedDetail
            if (loadedDetail !is TypedAnswer.Ok) {
                play = null
                if (showChoices) choices = TypedAnswer.Other(loadedDetail.asAnswer())
                return@withLock
            }
            lastLoadedTitle = loadedDetail.value.fields.title
            play = connection.playState(id)
            if (showChoices) choices = connection.launchChoices(id)
        } finally {
            refreshingControls = false
        }
    }
    fun refreshLaunchChoices() {
        choices = null
        scope.launch {
            reloadLock.withLock {
                if (showChoices) choices = connection.launchChoices(id)
            }
        }
    }
    fun saveLaunchChoice(executable: String, method: String) {
        if (busy || refreshingControls) return
        val folder = (choices as? TypedAnswer.Ok)?.value?.folder ?: return
        busy = true
        launchChoiceResult = null
        scope.launch {
            try {
                val changed = connection.call { setLaunch(id, executable, method, expectedFolder = folder) }
                launchChoiceResult = changed
                if (changed is Answer.Ok || (changed as? Answer.Error)?.code == "launch_folder_changed") reload()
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
                val changed = connection.call { setVariantDetails(id, path, kind, language) }
                folderLinkResult = changed
                if (changed is Answer.Ok) reload()
            } finally { busy = false }
        }
    }
    fun linkFolderBaseVersion(path: String, version: String) {
        if (busy) return
        busy = true
        folderLinkResult = null
        scope.launch {
            try {
                val changed = connection.call { linkVariantToVersion(id, path, version) }
                folderLinkResult = changed
                if (changed is Answer.Ok) reload()
            } finally { busy = false }
        }
    }
    suspend fun loadFolderLanguages() {
        if (folderVocabulary is Answer.Ok) return
        folderVocabulary = null
        folderVocabulary = connection.call { getFolderVocabulary() }
    }
    fun openVersionUpdate(thread: Long) {
        if (updateLinkBusy) return
        updateLinkBusy = true
        updateLinkError = null
        scope.launch {
            try {
                val outcome = connection.call { openUrl("https://f95zone.to/threads/$thread/") }
                if (outcome !is Answer.Ok) updateLinkError = outcome
            } finally { updateLinkBusy = false }
        }
    }
    fun updateGameNotes(previous: String, text: String) {
        editingNotes = false
        if (text == previous) {
            notesDraft = null
            return
        }
        notesDraft = text
        savingNotes = true
        scope.launch {
            try {
                val answer = connection.call { saveNotes(id, text) }
                notesResult = answer
                if (answer is Answer.Ok) {
                    notesDraft = null
                    reload()
                    connection.refreshGames()
                }
            } finally {
                savingNotes = false
            }
        }
    }
    fun chooseVersion(version: String) {
        busy = true
        versionResult = null
        scope.launch {
            try {
                val changed = connection.call { setCurrentVersion(id, version) }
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
                val answer = connection.call { if (rescan) startOnboard(path) else openPath(path) }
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
        GamingPageFolderActions(
            enabled = !busy,
            onOpen = { runFolderAction(path, rescan = false) },
            onRescan = { runFolderAction(path, rescan = true) },
        ) {
            pendingFolderAction?.takeIf { it.first == path }?.let { LoadingStatus(it.second) }
            folderActionError?.takeIf { it.first == path }?.let { AnswerMessage(it.second) }
        }
    }
    LaunchedEffect(connection, id, detailRetry) {
        connection.libraryRevision.collect { reload() }
    }
    val detailTabs = rememberGamingPageTabsState(id)
    val detailTab = detailTabs.selected
    val detailPageState = rememberLazyListState()
    val pagePositions = remember { GamingPagePositions(hasLeadingControl = true, hasActionStatus = true) }
    fun selectTab(index: Int) {
        detailTabs.select(index, detailPageState, pagePositions)
    }
    val configuredRunners = (detail as? TypedAnswer.Ok)?.value?.fields?.runners.orEmpty()
    val detailPlayState = play
    val primary = primaryAction(detailPlayState, configuredRunners)
    val alreadyRunning = primary.running || observedRunning || runningQuittable != null
    val recoveringLaunchHandoff = primary.starting && launchStatusChecks == 0 && !alreadyRunning
    LaunchedEffect(connection, id, recoveringLaunchHandoff) {
        if (!recoveringLaunchHandoff) return@LaunchedEffect
        while (primaryAction(play).starting) {
            delay(2_000)
            reloadLock.withLock {
                if (primaryAction(play).starting) {
                    refreshRunningStatus()
                    play = connection.playState(id)
                }
            }
        }
    }
    fun canLaunch() = !busy && !refreshingControls && runningStatusError == null && !alreadyRunning && launchStatusChecks == 0 && primary.enabled
    val menuOrDialogOpen = showChoices || runningControlsOpen || gameOptionsOpen || choosingManager ||
        showingCompatibility || showingScreenshots || editingCollections || confirmQuit || confirmWineSetup ||
        removeTitle != null || launchFailure != null || storeDraft != null || removingStore != null
    LaunchedEffect(returnExtrasFocus, menuOrDialogOpen, detailTab, detail is TypedAnswer.Ok) {
        val requester = returnExtrasFocus ?: return@LaunchedEffect
        if (menuOrDialogOpen) return@LaunchedEffect
        if (detailTab == PageTab.EXTRAS && detail is TypedAnswer.Ok) {
            requestFocusWhenAttached(requester, "Game Extras")
        }
        returnExtrasFocus = null
    }
    val playAvailable = canLaunch()
    val readyToFocusPlay = detail is TypedAnswer.Ok && primary.action == GameAction.PLAY && playAvailable
    val pageFocus = rememberGamingPageFocus(
        id, detailPageState, pagePositions,
        pageReady = detail is TypedAnswer.Ok,
        primaryAvailable = playAvailable,
        runWithAvailable = primary.canChooseLaunch,
        preferPrimary = readyToFocusPlay,
        restoreAllowed = !menuOrDialogOpen && !busy && !refreshingControls,
    )
    LaunchedEffect(play, primary.canChooseLaunch) {
        if (play is TypedAnswer.Ok && !primary.canChooseLaunch && showChoices) {
            showChoices = false
            pageFocus.restoreTo(PageButton.RUN_WITH)
        }
    }
    val cue = LocalPythiaThemeCue.current
    fun currentLaunchRequest(): PythiaLaunchRequest? {
        val target = (detailPlayState as? TypedAnswer.Ok)?.value?.primary ?: return null
        return PythiaLaunchRequest(id, primary.action, target.via, target.appid)
    }
    fun launchGame(game: GameFields, shortcutOrigin: Rect? = null, retry: PythiaLaunchRequest? = null) {
        if (!canLaunch()) return
        val request = currentLaunchRequest() ?: return
        if (retry != null && !retry.canRetryWith(request)) return
        failedStoreRequest = null
        busy = true
        gameActionResult = null
        val feedbackAttempt = if (primary.action == GameAction.PLAY) {
            cue(UiSound.LAUNCH)
            val origin = shortcutOrigin ?: pageFocus.primaryCoordinates.visibleBoundsInRoot()
            launchFeedback.show(GamingLaunchPresentation(id, game.title, primary.runnerName, origin))
                .also { ownedFeedbackAttempt = it }
        } else null
        scope.launch {
            try {
                val afterEvent = connection.events.value.firstOrNull()?.number ?: 0L
                val launch = gameLauncher.launch(request)
                val launched = launch.asAnswer()
                val launchResult = (launch as? TypedAnswer.Ok)?.value
                val installing = launchResult?.install == true
                val feedback = when {
                    installing -> "Installation requested in the store launcher."
                    launchResult?.via == "steam" -> "Launch requested in Steam."
                    else -> "Launch requested."
                }
                when (launched) {
                    is Answer.Error, is Answer.Unavailable -> {
                        failedStoreRequest = request.takeIf { (launched as? Answer.Error)?.code == "store_handoff_failed" }
                        launchFailure = launched
                    }
                    else -> gameActionResult = launched to launched.withLaunchActivityWarning(feedback)
                }
                if (feedbackAttempt != null) {
                    if (launch is TypedAnswer.Ok && !installing) {
                        pendingLaunch = PendingGameLaunch(launch.answer, launch.value.via, feedbackAttempt, afterEvent)
                        // Steam may be starting its client or preparing the game before it reports an active app.
                        launchStatusChecks = if (launch.value.via == "steam") 30 else 5
                    } else {
                        launchFeedback.dismiss(feedbackAttempt)
                    }
                }
                if (launched is Answer.Ok) connection.refreshGames()
                // A rejected or interrupted request may reflect backend state that changed since Play was enabled.
                reload()
            } finally {
                if (feedbackAttempt != null && pendingLaunch == null) launchFeedback.dismiss(feedbackAttempt)
                busy = false
            }
        }
    }
    LaunchedEffect(playOnOpen, refreshingControls, detail, busy) {
        if (!playOnOpen || refreshingControls || detail == null || busy) return@LaunchedEffect
        onPlayOnOpenHandled()
        val game = (detail as? TypedAnswer.Ok)?.value?.fields ?: return@LaunchedEffect
        if (primary.action == GameAction.PLAY && canLaunch()) {
            launchGame(game, shortcutOrigin = playOnOpenOrigin)
        } else {
            launchFailure = Answer.Error(when {
                runningStatusError != null -> "Could not check whether the game is running."
                alreadyRunning -> "This game is already running."
                !primary.reason.isNullOrBlank() -> primary.reason.orEmpty()
                primary.action == GameAction.INSTALL -> "Install this game before playing."
                primary.action == GameAction.UPDATE -> "Update this game before playing."
                else -> "This game is not ready to play."
            })
        }
    }
    fun toggleFavourite(game: GameFields) {
        if (busy) return
        busy = true
        gameActionResult = null
        val favourite = !game.favourite
        scope.launch {
            try {
                val changed = connection.call { setFavourite(id, favourite) }
                val message = if (favourite) "Added to favourites." else "Removed from favourites."
                gameActionResult = changed to message
                if (changed is Answer.Ok) {
                    reload()
                    connection.refreshGames()
                }
            } finally { busy = false }
        }
    }
    fun saveGameTitle(original: String, input: String) {
        renameDraft = null
        val title = input.trim()
        if (renaming || title.isEmpty() || title == original.trim()) return
        renaming = true
        scope.launch {
            try {
                val renamed = connection.call { renameGame(id, title) }
                if (renamed is Answer.Ok) {
                    reload()
                    connection.refreshGames()
                } else renameResult = renamed
            } finally {
                renaming = false
            }
        }
    }
    fun retryGameControls() {
        if (busy || refreshingControls) return
        refreshingControls = true
        play = null
        runningStatusError = null
        detailRetry++
    }
    fun requestGameQuit() {
        if (busy || refreshingControls || runningStatusError != null || runningQuittable != true || runningGameActions.stopping != null) return
        busy = true
        gameActionResult = null
        scope.launch {
            try {
                val stopped = runningGameActions.requestStop(id) ?: return@launch
                if (stopped is Answer.Ok) quitRequest = stopped
                gameActionResult = stopped to "Quit requested."
                reload()
            } finally {
                busy = false
            }
        }
    }
    fun openGameOptions(fromButton: Boolean = false) {
        if (busy || detail !is TypedAnswer.Ok) return
        returnToOptionsButton = fromButton
        if (alreadyRunning) runningControlsOpen = true else gameOptionsOpen = true
    }
    LaunchedEffect(optionsOnOpen, refreshingControls, detail, busy) {
        if (!optionsOnOpen || refreshingControls || detail == null || busy) return@LaunchedEffect
        onOptionsOnOpenHandled()
        openGameOptions(fromButton = true)
    }
    val pageActions = (detail as? TypedAnswer.Ok)?.value?.fields?.let { game ->
        GamingPageActions(
            onPrimary = { launchGame(game) },
            primaryAvailable = playAvailable,
            secondaryAvailable = !busy,
            onFavourite = { toggleFavourite(game) },
            onOptions = { openGameOptions(fromButton = true) },
            onRunWith = {
                showChoices = !showChoices
                if (showChoices) refreshLaunchChoices()
            },
        )
    }
    if (keyboardSmoke != null && detail is TypedAnswer.Ok) {
        LaunchedEffect(id, detailTab) {
            uiLog("ui: rendered game detail id=$id tab=${detailTab.name}")
            if (detailTab == PageTab.VERSIONS) keyboardSmoke.report(GamingSmokeStep.VERSIONS)
        }
    }
    if (keyboardSmoke != null) {
        LaunchedEffect(id, readyToFocusPlay, pageFocus.primaryFocused) {
            if (readyToFocusPlay && pageFocus.primaryFocused) uiLog("ui: focused game detail Play id=$id")
        }
        LaunchedEffect(id, alreadyRunning, playAvailable, pageFocus.primaryFocused) {
            if (alreadyRunning && !playAvailable && pageFocus.primaryFocused) {
                uiLog("ui: retained game detail Play focus while running id=$id")
                keyboardSmoke.report(GamingSmokeStep.LAUNCH_FOCUS)
            }
        }
    }
    val game = (detail as? TypedAnswer.Ok)?.value?.fields
    val launchPending = !alreadyRunning && (primary.starting || launchStatusChecks > 0)
    GamingFocusedGamePage(
        pageState = detailPageState,
        pageTabs = detailTabs,
        focus = pageFocus,
        primary = GamingPrimaryAction(
            verb = when {
                busy -> "Working…"
                refreshingControls -> "Checking game status…"
                alreadyRunning -> "Running"
                runningStatusError != null -> "Game status unavailable"
                launchPending -> "Starting…"
                else -> primary.label
            },
            detailText = primary.reason.orEmpty(),
            pressable = playAvailable,
            look = dev.droidtop.library.settings.JobLook.CHECKING.takeIf { launchPending },
        ),
        favourite = game?.favourite == true,
        hasRunWith = primary.canChooseLaunch,
        strip = listOfNotNull(primary.runnerName?.let { StripFact("Runs with", it) }),
        actions = pageActions,
        shortcutsEnabled = !menuOrDialogOpen && !editingText,
        backLabel = backLabel,
        onBack = onBack,
        onSelectTab = ::selectTab,
        onOptionsShortcut = { openGameOptions() },
        publishHints = publishHints,
        modifier = Modifier.gamingThemeGround(),
        hero = {
            if (game != null) {
                val roles by produceState(artworkRoles.toSet(), connection, id, artworkRoles) {
                    val answer = connection.call { getGameArtList(id).asAnswer() }
                    val listed = (answer as? Answer.Ok)?.fields?.get("roles") as? JsonObject
                    value = listed?.filterValues { it is JsonObject }?.keys ?: artworkRoles.toSet()
                }
                val statuses = buildList {
                    if (play is TypedAnswer.Ok && !refreshingControls && runningStatusError == null) {
                        val readiness = gamingPageReadiness(
                            ready = primary.enabled && primary.action == GameAction.PLAY,
                            runner = primary.runnerName,
                            reason = primary.reason,
                            running = alreadyRunning,
                        )
                        add(gamingPageStatus(readiness.label, readiness.tone, QuickGlyph.GAMEPAD))
                    }
                    if (game.availableUpdates.isNotEmpty()) {
                        add(gamingPageStatus("Update available", PageStatusTone.GOOD, QuickGlyph.UPDATE))
                    }
                }
                GamingPageHero(
                    title = game.title,
                    heroCandidates = wideGameArtworkRoles.filter { it in roles },
                    cover = "cover".takeIf { it in roles },
                    logo = "logo".takeIf { it in roles },
                    statuses = statuses,
                ) { role, label, scale, alignment, modifier, onWidth, onUnavailable ->
                    GameCover(
                        connection, id,
                        role = role,
                        imageLabel = label,
                        imageModifier = modifier,
                        contentScale = scale,
                        alignment = alignment,
                        onImageWidth = onWidth,
                        onImageUnavailable = onUnavailable,
                    )
                }
            }
        },
        launchStatus = {
            val playState = play
            val launch = (playState as? TypedAnswer.Ok)?.value?.primary
            GamingPageLaunchStatus(
                checking = playState == null,
                runningStatusUnavailable = runningStatusError != null,
                selectedFolder = launch?.folder?.takeIf(String::isNotBlank),
                preferredVersion = launch?.fallbackFromVersion?.takeIf(String::isNotBlank),
                canRetry = !busy && !refreshingControls,
                canSetUpRunner = !busy,
                onRetry = if (primary.retryable || runningStatusError != null) ::retryGameControls else null,
                onSetUpRunner = if (launch?.fix == "wine") ({ confirmWineSetup = true }) else null,
                launchError = { if (playState is TypedAnswer.Other) AnswerMessage(playState.answer) },
                runningError = { runningStatusError?.let { AnswerMessage(it) } },
            )
        },
        actionStatus = {
            GamingPageRunningStatus(
                runningQuittable = runningQuittable,
                runningStatusUnavailable = runningStatusError != null,
                quitRequested = quitRequest != null,
                canQuit = !busy && !refreshingControls && runningGameActions.stopping == null,
                onQuit = { confirmQuit = true },
                result = { gameActionResult?.let { (answer, message) -> AnswerMessage(answer, message) } },
            )
        },
        unavailable = {
            val state = detail
            val error = (state as? TypedAnswer.Other)?.answer
            GamingGamePageUnavailable(
                title = lastLoadedTitle,
                loading = state == null,
                removed = (error as? Answer.Error)?.code == "no-such-game",
                onRetry = {
                    detail = null
                    detailRetry++
                },
                errorMessage = { error?.let { AnswerMessage(it) } },
            )
        },
    ) tabContent@{ detailTab ->
        val game = game ?: return@tabContent
        val localFolders = game.localFolders.orEmpty().distinctBy { it.path }
        when (detailTab) {
            PageTab.OVERVIEW -> gamingFocusedDetailFacts(
                detailTab,
                gamingOverviewFacts(
                    game.description.catalogText(),
                    installed = if (primary.action == GameAction.INSTALL) false else null,
                    platformsAndRunners = game.platforms + game.runners,
                ),
                showFullDescription = true,
            )
            PageTab.VERSIONS -> {
                val localVersions = game.localFolders?.map { it.version.orEmpty() }?.toSet()
                val launchVersions = game.localFolders.orEmpty()
                    .filter { it.kind !in setOf("mod", "patch", "translation") }
                    .map { it.version.orEmpty() }.toSet()
                    .takeIf { it.isNotEmpty() } ?: localVersions
                val versionFacts = if (game.versions.isEmpty()) emptyList() else gamingVersionPreferenceFacts(
                    game.versions.map { it.version.orEmpty() }.distinct(),
                    game.currentVersion?.text().orEmpty(),
                    localVersions,
                    launchVersions,
                    choose = if (busy) null else ::chooseVersion,
                )
                val updates = game.availableUpdates.distinct().map { update ->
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
                    gamingVersionUpdateFact(
                        version = version,
                        source = if (f95Update) "F95Zone" else source,
                        folder = folder,
                        actionLabel = thread?.let { "Open F95Zone thread" },
                        onOpen = thread?.takeUnless { updateLinkBusy }?.let { { openVersionUpdate(it) } },
                    )
                }
                val baseVersions = localFolders.filter { it.kind == "game" }.mapNotNull { it.version }
                    .filter(String::isNotBlank).distinct()
                gamingPageVersions(
                    versions = versionFacts,
                    folders = localFolders,
                    folderKey = { it.path },
                    updates = updates,
                    versionStatus = { versionResult?.let { AnswerMessage(it, "Version preference saved.") } },
                    folderStatus = { folderLinkResult?.let { AnswerMessage(it, "Folder details saved.") } },
                    updateStatus = { updateLinkError?.let { AnswerMessage(it) } },
                ) { folder ->
                    val vocabulary = folderVocabulary
                    val languages = (vocabulary as? Answer.Ok)?.let {
                        (it.fields["languages"] as? JsonObject).orEmpty().mapValues { (_, label) -> label.text() }
                    }
                    GamingPageFolderControls(
                        path = folder.path,
                        version = folder.version,
                        kind = folder.kind,
                        language = folder.language.orEmpty(),
                        baseVersion = folder.baseVersion,
                        baseVersions = baseVersions,
                        enabled = !busy,
                        languages = languages,
                        loadLanguages = ::loadFolderLanguages,
                        onKind = { editFolder(folder.path, it, "unchanged") },
                        onLanguage = { editFolder(folder.path, "", it) },
                        onBaseVersion = { linkFolderBaseVersion(folder.path, it) },
                        folderActions = { LocalFolderActions(folder.path) },
                        languageStatus = {
                            if (vocabulary == null) LoadingStatus("Loading languages…")
                            else AnswerMessage(vocabulary)
                        },
                    )
                }
            }
            PageTab.ACTIVITY -> {
                val facts = gamingPlayHistoryFacts(
                    nowMillis = kotlin.time.Clock.System.now().toEpochMilliseconds(),
                    lastPlayedMillis = game.lastPlayed?.toLong()?.times(1000L),
                    playTime = gamingPlayTime(game.playtimeHours),
                    playCount = game.playcount.toLong(),
                )
                val history = game.timelineEvents.orEmpty().map { event ->
                    gamingActivityFact(
                        title = event["type"].orEmpty().replace('_', ' ').replaceFirstChar { it.uppercaseChar() },
                        value = event["timestamp"]?.takeIf(String::isNotBlank)?.take(10),
                        subtitle = event["detail"]?.takeIf(String::isNotBlank),
                    )
                }
                gamingPageActivity(
                    facts, history, showHistory,
                    onToggleHistory = { showHistory = !showHistory },
                    onFindBackups = { onFindBackups(game.title, game.saveKeys.orEmpty().toSet()) },
                )
            }
            PageTab.EXTRAS -> gamingFocusedDetailFacts(
                detailTab,
                listOf(
                    gamingExtraFact("Screenshots…", onActivate = { showingScreenshots = true }),
                    gamingExtraFact("Edit collections…", onActivate = { editingCollections = true }),
                ),
                rowModifier = { Modifier.focusRequester(if (it == 0) screenshotsFocus else collectionsFocus) },
            )
            PageTab.DETAILS -> gamingFocusedGameDetails(
                metadata = gamingMetadataFacts(
                    developer = game.developer.catalogText(),
                    publisher = game.publisher.catalogText(),
                    released = game.year?.toString(),
                    genre = game.genre.catalogText(),
                    rating = game.rating.catalogText(),
                ),
                titleDraft = renameDraft,
                savingTitle = renaming,
                notes = notesDraft ?: game.notes,
                editingNotes = editingNotes,
                savingNotes = savingNotes,
                actionsEnabled = !busy,
                onRename = {
                    renameResult = null
                    renameDraft = game.title
                },
                onSaveTitle = { saveGameTitle(game.title, it) },
                titleStatus = { renameResult?.let { AnswerMessage(it) } },
                onEditNotes = {
                    notesResult = null
                    editingNotes = true
                },
                onSaveNotes = { updateGameNotes(game.notes, it) },
                notesStatus = { notesResult?.let { AnswerMessage(it) } },
            )
            PageTab.THREAD -> {
                fun removeLink(folder: String, platform: String) {
                    storeResult = null
                    storeFolder = folder
                    removingStore = platform
                }
                fun editableLink(folder: String, platform: String, id: String) = GamingEditableStoreLink(
                    storeLinkLabel(platform, id), storeLabel(platform), { removeLink(folder, platform) },
                )
                val localLinks = game.localStoreLinks.orEmpty()
                val url = (play as? TypedAnswer.Ok)?.value?.storeUrl.orEmpty()
                val openPage = url.takeIf(String::isNotBlank)?.let {
                    gamingSourceLinkFact(
                        title = "Open store page",
                        tip = url,
                        onActivate = if (busy || openingStore) null else ({
                            if (!openingStore) {
                                openingStore = true
                                openStoreError = null
                                scope.launch {
                                    try {
                                        val answer = connection.call { openUrl(url) }
                                        if (answer !is Answer.Ok) openStoreError = answer
                                    } finally {
                                        openingStore = false
                                    }
                                }
                            }
                        }),
                    )
                }
                gamingPageStoreLinks(
                    reportedLinks = game.stores.distinctBy { it.platform to it.id }.filterNot { it in localLinks }
                        .map { storeLinkLabel(it.platform, it.id) },
                    editableLinks = localLinks.distinctBy { it.platform }.map { editableLink("", it.platform, it.id) },
                    folderLinks = game.localStoreFolders.orEmpty().mapValues { (folder, links) ->
                        links.distinctBy { it.platform }.map { editableLink(folder, it.platform, it.id) }
                    },
                    showFolders = showFolders,
                    canAdd = !busy,
                    canEdit = !busy && !savingStore,
                    onOpenPage = openPage,
                    onToggleFolders = { showFolders = !showFolders },
                    onAdd = { folder ->
                        storeResult = null
                        storeFolder = folder
                        storeDraft = ""
                    },
                    openStatus = {
                        if (openingStore) LoadingStatus("Opening store page…")
                        openStoreError?.let { AnswerMessage(it) }
                    },
                    editStatus = {
                        if (storeDraft == null && removingStore == null) {
                            storeResult?.let { AnswerMessage(it, storeSuccess) }
                        }
                    },
                    folderActions = { folder -> if (localFolders.none { it.path == folder }) LocalFolderActions(folder) },
                )
            }
        }
    }
    launchFailure?.let { failure ->
        val message = when (failure) {
            is Answer.Error -> failure.message
            is Answer.Unavailable -> failure.message
            else -> return@let
        }
        val dismiss = {
            launchFailure = null
            failedStoreRequest = null
            pageFocus.restoreTo(PageButton.PRIMARY)
        }
        val actions = buildList {
            val game = (detail as? TypedAnswer.Ok)?.value?.fields
            val retry = failedStoreRequest
            if ((failure as? Answer.Error)?.code == "store_handoff_failed" && game != null &&
                canLaunch() && retry?.canRetryWith(currentLaunchRequest()) == true
            ) {
                add("Retry" to {
                    dismiss()
                    launchGame(game, retry = retry)
                })
            }
            if (!busy && !refreshingControls && (primary.retryable || runningStatusError != null)) {
                add("Retry game controls" to {
                    dismiss()
                    retryGameControls()
                })
            }
        }
        GamingLaunchFailure(
            message,
            actions = actions,
            onDismiss = dismiss,
            dialog = { close, content ->
                PythiaGamingDialog(onDismissRequest = close) {
                    if (keyboardSmoke != null) {
                        val dialogWindow = LocalWindowInfo.current
                        LaunchedEffect(failure, dialogWindow) {
                            snapshotFlow { dialogWindow.isWindowFocused }.first { it }
                            withFrameNanos {}
                            uiLog("ui: launch failure ready id=$id message=$message")
                        }
                    }
                    content()
                }
            },
        )
    }
    if (showChoices) {
        PythiaRunWithMenu(
            anchor = pageFocus.runWithCoordinates.visibleMenuAnchor(),
            choices = choices,
            result = launchChoiceResult,
            busy = busy,
            refreshing = refreshingControls,
            retry = ::refreshLaunchChoices,
            save = ::saveLaunchChoice,
            onDismiss = {
                showChoices = false
                pageFocus.restoreTo(PageButton.RUN_WITH)
            },
        )
    }
    if (runningControlsOpen) {
        val window = LocalShellWindow.current
        val dismiss = {
            runningControlsOpen = false
            if (returnToOptionsButton) pageFocus.restoreTo(PageButton.OPTIONS)
        }
        LaunchedEffect(alreadyRunning, refreshingControls, runningStatusError) {
            if (!refreshingControls && runningStatusError == null && !alreadyRunning) dismiss()
        }
        val actions = buildList {
            add(ActionRow("Game options", "This game's own menu") {
                runningControlsOpen = false
                gameOptionsOpen = true
            })
            if (runningQuittable == true && runningStatusError == null) {
                val canQuit = !busy && !refreshingControls && runningGameActions.stopping == null
                add(ActionRow(
                    if (quitRequest == null) GamingQuitPrompt.ACTION else GamingQuitPrompt.ACTION_AGAIN,
                    if (quitRequest == null) GamingQuitPrompt.DESCRIPTION else "Quit requested.",
                    danger = true,
                    onSelect = if (canQuit) ({
                        runningControlsOpen = false
                        returnToOptionsAfterQuit = returnToOptionsButton
                        confirmQuit = true
                    }) else null,
                ))
            } else if (runningStatusError == null && runningQuittable == false) {
                add(ActionRow("Running", GamingQuitPrompt.EXTERNAL, onSelect = null))
            }
        }
        val title = lastLoadedTitle ?: "Running game"
        val modalCue by rememberUpdatedState(cue)
        DisposableEffect(Unit) {
            modalCue(UiSound.MODAL_SHOW)
            onDispose { modalCue(UiSound.MODAL_HIDE) }
        }
        PythiaGamingDialog(onDismissRequest = dismiss) {
            if (keyboardSmoke != null) {
                val dialogWindow = LocalWindowInfo.current
                LaunchedEffect(dialogWindow) {
                    snapshotFlow { dialogWindow.isWindowFocused }.first { it }
                    withFrameNanos {}
                    uiLog("ui: focused running-game sheet id=$id")
                }
            }
            GamingActionSheet(
                title = title,
                subtitle = "Running",
                actions = actions,
                onDismiss = dismiss,
                move = { index, count, press ->
                    val next = gamingMenuMove(index, count, press)
                    menuMoveSound(index != next, press.repeat)?.let(cue)
                    next
                },
                panel = { canChoose, onPad, content ->
                    GamingMenuPanel(
                        modifier = Modifier.width(window.panelWidth(480.dp)),
                        focusLabel = title,
                        title = title,
                        onPad = onPad,
                    ) {
                        content()
                        val hints = buildList {
                            if (canChoose) add(GamepadAction.A to "Choose")
                            add(GamepadAction.B to "Close")
                        }
                        GamingHintBar(hints = hints, press = { onPad(PadPress(it, repeat = false)) })
                    }
                },
            )
        }
    }
    if (gameOptionsOpen) {
        val game = (detail as? TypedAnswer.Ok)?.value?.fields
        val dismiss = {
            gameOptionsOpen = false
            if (returnToOptionsButton) pageFocus.restoreTo(PageButton.OPTIONS)
        }
        if (game == null) {
            LaunchedEffect(Unit) { dismiss() }
        } else {
            val actions = buildList {
                if (playAvailable) {
                    add(ActionRow(primary.label) {
                        if (keyboardSmoke != null) {
                            uiLog("ui: activated game options primary action id=$id")
                            keyboardSmoke.report(GamingSmokeStep.OPTIONS_PRIMARY)
                        }
                        dismiss()
                        launchGame(game)
                    })
                }
                if (!busy) {
                    add(ActionRow(gamingFavouriteActionLabel(game.favourite)) {
                        dismiss()
                        toggleFavourite(game)
                    })
                }
                add(ActionRow("Open in game manager…") {
                    dismiss()
                    choosingManager = true
                })
                add(ActionRow("Engine compatibility…") {
                    dismiss()
                    showingCompatibility = true
                })
                add(ActionRow("Remove from library…", danger = true) {
                    dismiss()
                    removeError = null
                    removeTitle = game.title
                })
            }
            GamingGameActionMenu(
                title = "Game options",
                anchor = pageFocus.optionsCoordinates.visibleMenuAnchor(),
                actions = actions,
                onDismiss = dismiss,
                popup = { anchor, content -> PythiaMenuPopup(onDismiss = dismiss, anchor = anchor) { content() } },
                dialog = { content -> PythiaGamingDialog(onDismissRequest = dismiss) { content() } },
            ) {
                if (keyboardSmoke != null && playAvailable) {
                    val menuWindow = LocalWindowInfo.current
                    LaunchedEffect(menuWindow) {
                        snapshotFlow { menuWindow.isWindowFocused }.first { it }
                        withFrameNanos {}
                        uiLog("ui: game options ready id=$id")
                    }
                }
            }
        }
    }
    fun dismissQuit() {
        confirmQuit = false
        if (returnToOptionsAfterQuit) pageFocus.restoreTo(PageButton.OPTIONS)
        returnToOptionsAfterQuit = false
    }
    if (confirmQuit && runningQuittable == true && runningStatusError == null) {
        PythiaQuitGameDialog(
            title = lastLoadedTitle,
            onCancel = {
                dismissQuit()
                if (keyboardSmoke != null && observedRunning) {
                    uiLog("ui: cancelled game detail quit id=$id")
                    keyboardSmoke.report(GamingSmokeStep.RUNNING_QUIT_CANCELLED)
                }
            },
            onReady = if (keyboardSmoke == null) null else ({
                uiLog("ui: game detail quit confirmation id=$id")
            }),
            onConfirm = {
                dismissQuit()
                requestGameQuit()
            },
        )
    } else if (confirmQuit) {
        LaunchedEffect(Unit) { dismissQuit() }
    }
    removeTitle?.let { title ->
        PythiaConfirmationDialog(
            question = "Remove “$title” from the library?",
            action = "Remove",
            detail = "This removes this computer’s library record. Game files are kept.",
            onCancel = { removeTitle = null },
            busy = removing,
            feedback = {
                if (removing) LoadingStatus("Removing library record…")
                removeError?.let { AnswerMessage(it) }
            },
            onConfirm = {
                if (!removing) {
                    removing = true
                    removeError = null
                    scope.launch {
                        try {
                            val outcome = connection.call { forgetGame(id) }
                            if (outcome is Answer.Ok) {
                                removeTitle = null
                                connection.refreshGames()
                                onRemoved()
                            } else removeError = outcome
                        } finally { removing = false }
                    }
                }
            },
        )
    }
    if (showingScreenshots) {
        GameScreenshotsDialog(connection, id, onClose = {
            showingScreenshots = false
            returnExtrasFocus = screenshotsFocus
        })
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
                    val started = connection.call { setUpWindowsGames() }
                    if (started is Answer.Ok) onActivity()
                    else gameActionResult = started to "Windows game setup requested."
                } finally {
                    busy = false
                }
            }
        }
    }
    if (editingCollections) GameCollectionsDialog(connection, id, lastLoadedTitle ?: "Game") {
        editingCollections = false
        returnExtrasFocus = collectionsFocus
    }
    removingStore?.let { platform ->
        PythiaConfirmationDialog(
            question = "Remove ${storeLabel(platform)} link?",
            action = "Remove link",
            detail = if (storeFolder.isBlank()) {
                "This removes the link from this computer’s record of the game."
            } else {
                "Folder: $storeFolder"
            },
            busy = savingStore,
            onCancel = { removingStore = null },
            feedback = {
                if (savingStore) LoadingStatus("Removing store link…")
                storeResult?.let { AnswerMessage(it) }
            },
            onConfirm = {
                if (!savingStore) {
                    savingStore = true
                    storeResult = null
                    scope.launch {
                        try {
                            val answer = connection.call { removeStoreLink(id, storeFolder, platform) }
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
            },
        )
    }
    storeDraft?.let { draft ->
        @Suppress("DEPRECATION")
        val clipboard = LocalClipboardManager.current
        var clipboardEmpty by remember { mutableStateOf(false) }
        val dismiss: () -> Unit = {
            if (!savingStore) {
                storeResult = null
                storeDraft = null
            }
        }
        val label = "Store URL or DLsite work code"
        val actions = listOf(
            if (savingStore) ActionRow(label, detail = draft, onSelect = null) else ActionTextRow(
                title = label,
                value = draft,
                onDone = {
                    if (!savingStore && storeDraft != null) {
                        storeDraft = it
                        storeResult = null
                        clipboardEmpty = false
                    }
                },
            ),
            ActionRow("Paste link", onSelect = if (savingStore) null else ({
                val pasted = clipboard.getText()?.text?.trim().orEmpty()
                clipboardEmpty = pasted.isBlank()
                if (!clipboardEmpty) {
                    storeDraft = pasted
                    storeResult = null
                }
            })),
            ActionRow("Link page", onSelect = if (savingStore || draft.isBlank()) null else (save@{
                val linkText = storeDraft?.trim()?.takeIf(String::isNotBlank) ?: return@save
                if (savingStore) return@save
                savingStore = true
                storeResult = null
                scope.launch {
                    try {
                        val linked = connection.call { setStoreLink(id, storeFolder, linkText) }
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
            })),
            ActionRow("Cancel", onSelect = if (savingStore) null else dismiss),
        )
        val window = LocalShellWindow.current
        val focus = remember { mutableIntStateOf(0) }
        PythiaGamingDialog(onDismissRequest = dismiss) {
            GamingActionSheetItems(
                items = actions,
                focus = focus,
                onBack = dismiss,
                onDismiss = dismiss,
                panel = { _, onPad, content ->
                    GamingMenuPanel(
                        modifier = Modifier.width(window.panelWidth(520.dp)),
                        title = "Link a store page",
                        onPad = onPad,
                    ) {
                        if (storeFolder.isNotBlank()) Text("Folder: $storeFolder")
                        if (clipboardEmpty) {
                            Text(
                                "The clipboard has no text to paste.",
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                        if (savingStore) LoadingStatus("Saving the store link…")
                        storeResult?.let { AnswerMessage(it) }
                        content()
                    }
                },
                action = { row, selected, activate, select ->
                    GamingSheetActionRow(row, selected, activate, select)
                },
                textRow = { row, selected, edit ->
                    GamingSheetActionRow(
                        ActionRow(row.title, onSelect = edit), selected, edit,
                        value = row.value.takeIf(String::isNotBlank),
                    )
                },
                editor = { row, done ->
                    GamingInPlaceTextField(
                        initial = row.value,
                        hint = row.hint,
                        title = row.title,
                        onDone = done,
                    )
                },
                heading = {},
                note = {},
            )
        }
    }
}

@Composable
private fun GameScreenshotsDialog(connection: PythiaConnection, gameId: String, onClose: () -> Unit) {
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
                            val outcome = connection.call { forgetGame(id) }
                            if (outcome is Answer.Ok) {
                                removeTitle = null
                                connection.refreshGames()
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
        GameScreenshotsDialog(connection, id, onClose = { showingScreenshots = false })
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
                    val started = connection.call { setUpWindowsGames() }
                    if (started is Answer.Ok) onActivity()
                    else gameActionResult = started to "Windows game setup requested."
                } finally {
                    busy = false
                }
            }
        }
    }
    if (editingCollections) GameCollectionsDialog(connection, id) { editingCollections = false }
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
                                val answer = connection.call { removeStoreLink(id, storeFolder, platform) }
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
                            val linked = connection.call { setStoreLink(id, storeFolder, draft.trim()) }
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
                            val renamed = connection.call { renameGame(id, draft.trim()) }
                            if (renamed is Answer.Ok) {
                                reload()
                                connection.refreshGames()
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
                            val answer = connection.call { saveNotes(id, draft) }
                            notesResult = answer
                            if (answer is Answer.Ok) {
                                notesDraft = null
                                reload()
                                connection.refreshGames()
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

@Composable
private fun FoldersPage(connection: PythiaConnection, focusImportOnEntry: Boolean, onActivity: () -> Unit) {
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
        val loaded = connection.call { getLibraryFolders() }
        if (loaded is Answer.Ok) lastFolders = loaded
        answer = loaded
    }
    LazyColumn(state = folderList, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Library folders", style = MaterialTheme.typography.titleLarge)
            if (focusImportOnEntry) {
                val importFocus = remember { FocusRequester() }
                val focusedWindow = LocalWindowInfo.current.isWindowFocused
                var initialFocusPlaced by remember { mutableStateOf(false) }
                LaunchedEffect(importFocus, focusedWindow) {
                    if (focusedWindow && !initialFocusPlaced) {
                        initialFocusPlaced = requestFocusWhenAttached(importFocus, "Add a single game")
                    }
                }
                ShellChip("Add a single game…", modifier = Modifier.focusRequester(importFocus), onClick = { importing = true })
            } else {
                TextButton(onClick = { importing = true }) { Text("Add a single game…") }
            }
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
                        val started = connection.call { startStoreScan() }
                        if (started is Answer.Ok) onActivity() else result = started
                    } finally { busy = false }
                }
            }) { Text("Find installed store games") }
            LibraryReview(connection, onActivity)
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
                        when (val picked = connection.call { pickFolder("Choose a library folder", timeoutMs = 120_000) }) {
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
                        val added = connection.call { addLibraryFolder(folderPath, folderKind) }
                        result = added
                        if (added is Answer.Ok) {
                            if (added.fields["already_tracked"]?.text() == "true") {
                                success = "This folder is already tracked under that type."
                            }
                            path = ""
                            refreshFolders()
                            connection.refreshGames()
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
                        try { folderResult = connection.call { openPath(folderPath) } }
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
                                val checked = connection.call { checkPath(folderPath, "folder") }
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
                                val started = connection.call { startLook(folderPath) }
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
                            val removed = connection.call { removeLibraryFolder(folderPath, folderKind) }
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
    if (importing) AddGameDialog(connection, onClose = { importing = false }, onActivity = onActivity)
    if (exportingLibrary) ExportReportDialog(connection, diagnostics = false, onClose = { exportingLibrary = false })
    if (reviewingStoreInstalls) StoreInstallReviewDialog(connection, onClose = { reviewingStoreInstalls = false })
    if (reviewingDuplicates) DuplicateReviewDialog(connection, onClose = { reviewingDuplicates = false }, onActivity = onActivity)
}

@Composable
internal fun AddGameDialog(
    connection: PythiaConnection,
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
                val picked = connection.call {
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
                        val checked = connection.call { checkPath(requestedPath, "game") }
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
                        val started = connection.call { startOnboard(requestedPath) }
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
private fun ActivityPage(
    connection: PythiaConnection,
    onViewUpdates: () -> Unit,
    requestedJob: String?,
    onJobOpened: () -> Unit,
) {
    var intake by remember(connection) { mutableStateOf<Answer?>(null) }
    var review by remember(connection) { mutableStateOf<JsonObject?>(null) }
    var submittedReview by remember(connection) { mutableStateOf<String?>(null) }
    var inspectedJob by remember(connection) { mutableStateOf<String?>(null) }
    LaunchedEffect(requestedJob) {
        if (requestedJob != null) {
            inspectedJob = requestedJob
            onJobOpened()
        }
    }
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
                val snapshot = connection.call { getJobs() }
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
                val snapshot = connection.call { getIntake() }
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
        runJobAction("Clearing finished jobs…") { connection.call { clearSelectedFinishedJobs(selected) } }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Activity", style = MaterialTheme.typography.titleLarge) }
        item {
            val checkingUpdates = jobs.any { it["kind"]?.text() == "updates" && it["state"]?.text() == "running" }
            TextButton(enabled = !busy && !checkingUpdates && answer is Answer.Ok, onClick = {
                runJobAction("Requesting an update check…") { connection.call { checkUpdates() } }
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
                if (state == "running") {
                    ShellProgressBar(row.pythiaJobFraction(), Modifier.fillMaxWidth())
                }
                if (workingJob == id) working?.let { LoadingStatus(it) }
                row["summary"]?.text()?.takeIf { it.isNotBlank() }?.let { Text(it) }
                val copiedFolder = row["copied_folder"]?.text()?.takeIf(String::isNotBlank)
                if (state == "failed" && copiedFolder != null) {
                    Text("Copied to")
                    SelectionContainer { Text(copiedFolder) }
                    TextButton(enabled = !busy, onClick = {
                        runJobAction("Opening copied folder…", jobId = id) {
                            connection.call { openPath(copiedFolder) }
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
                        runJobAction("Requesting cancellation…", jobId = id) { connection.call { cancelJob(id).asAnswer() } }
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
        AddGameDialog(connection, onClose = { copiedFolderToImport = null }, onActivity = { jobsRefresh++ }, detectedPath = folder)
    }
    val inspected = jobs.firstOrNull { inspectedJob != null && it["id"]?.text() == inspectedJob }
    if (inspectedJob != null) {
        val lines = (inspected?.get("log") as? JsonArray).orEmpty()
        val running = inspected?.get("state")?.text() == "running"
        val title = inspected?.get("title")?.text().orEmpty().ifBlank { "Job log" }
        val dismiss = { inspectedJob = null }
        val window = LocalShellWindow.current
        val actions = buildList {
            add(ActionRow("Close", onSelect = dismiss))
            if (running || jobsError != null || retryingJobs) {
                add(ActionRow("Refresh log", onSelect = if (retryingJobs) null else ({
                    retryingJobs = true
                    jobsRefresh++
                })))
            }
        }
        PythiaGamingDialog(onDismissRequest = dismiss) {
            GamingActionSheet(
                title = title,
                actions = actions,
                onDismiss = dismiss,
                panel = { _, onPad, content ->
                    GamingMenuPanel(
                        modifier = Modifier.width(window.panelWidth(560.dp)),
                        focusLabel = "Job log",
                        title = title,
                        onPad = onPad,
                    ) {
                        content()
                        when {
                            retryingJobs -> LoadingStatus("Refreshing job log…")
                            jobsError != null -> AnswerMessage(jobsError)
                            answer == null -> LoadingStatus("Loading job log…")
                            inspected == null -> Text("This job is no longer in Activity.")
                        }
                        if (inspected != null) {
                            Text(statusLabel(inspected), style = MaterialTheme.typography.titleSmall)
                            inspected["summary"]?.text()?.takeIf(String::isNotBlank)?.let { summary ->
                                SelectionContainer { Text(summary) }
                            }
                            if (inspected["log_truncated"]?.text() == "true") {
                                Text("Showing recent log entries. See Diagnostics for the full application log.")
                            }
                            if (lines.isEmpty()) {
                                Text("This job has no log entries yet.")
                            } else {
                                SelectionContainer {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        lines.forEach { line -> Text(line.text()) }
                                    }
                                }
                            }
                        }
                    }
                },
            )
        }
    }
    review?.let { decision ->
        val path = decision["path"]?.text()
        val current = path?.let { decisionsByPath[it] }
        val withdrawn = intake is Answer.Ok && current == null
        IntakeDecisionDialog(
            connection, current ?: decision, withdrawn,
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
                val answer = connection.call { resolveDecision(path, choice) }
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
