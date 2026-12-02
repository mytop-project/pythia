package dev.mytop.pythia.ui

import dev.droidtop.library.theme.EsDeThemeElement
import dev.droidtop.library.theme.EsDeThemeView
import dev.droidtop.library.theme.EsDeTransitionAnimation
import dev.droidtop.library.theme.EsDeViewTransition
import dev.droidtop.library.theme.primaryListElement
import dev.droidtop.library.theme.strOrNull
import dev.droidtop.shell.gamepad.theme.EsDeAnimatedViews
import dev.droidtop.shell.gamepad.theme.EsDeViewFade
import dev.droidtop.shell.gamepad.theme.EsDeViewSlide
import dev.droidtop.shell.gamepad.theme.rememberEsDeViewSnapshot
import dev.droidtop.shell.gamepad.theme.EsDeTransitionContext
import dev.droidtop.shell.gamepad.theme.EsDeLayerMotion
import dev.droidtop.shell.gamepad.theme.esDeStationaryLayer
import dev.droidtop.shell.gamepad.theme.motionIn
import dev.droidtop.shell.gamepad.theme.UiSound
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.window.Dialog
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GameAction
import dev.droidtop.lib.ui.format.GamingSearch
import dev.droidtop.lib.ui.format.gamingLibrarySort
import dev.droidtop.lib.ui.format.ValueFormat
import dev.droidtop.shell.gamepad.EsDeHelpRowSlot
import dev.droidtop.shell.gamepad.esDeHelpRowOwner
import dev.droidtop.shell.gamepad.GamingDetailSurface
import dev.droidtop.shell.gamepad.GamingInPlaceTextField
import dev.droidtop.shell.gamepad.blockGamingPageInput
import dev.droidtop.shell.gamepad.Corners
import dev.droidtop.shell.gamepad.GamingLaunchFailure
import dev.droidtop.shell.gamepad.ActionRow
import dev.droidtop.shell.gamepad.AnchorRect
import dev.droidtop.shell.gamepad.GamingAnchoredMenuSize
import dev.droidtop.shell.gamepad.gamingTitleInitial
import dev.droidtop.shell.gamepad.GamingActionSheet
import dev.droidtop.shell.gamepad.GamingConfirmation
import dev.droidtop.shell.gamepad.GamingMenuPanel
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.input.onPad
import dev.droidtop.shell.gamepad.input.ShellMenuState
import dev.droidtop.shell.gamepad.input.ShellMenus
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.LocalGamingHintLabels
import dev.droidtop.shell.gamepad.GamingSearchField
import dev.droidtop.shell.gamepad.QuickSection
import dev.droidtop.shell.gamepad.GamingFactRow
import dev.droidtop.shell.gamepad.LocalValueColumnWidth
import dev.droidtop.shell.gamepad.rememberGamingValueColumnWidth
import dev.droidtop.shell.gamepad.GamingRowSubtitle
import dev.droidtop.shell.gamepad.GamingRowTitle
import dev.droidtop.shell.gamepad.gamingMetadataFacts
import dev.droidtop.library.settings.ScreensaverContent
import dev.droidtop.library.settings.ScreensaverLook
import dev.droidtop.library.settings.ScreensaverMode
import dev.droidtop.shell.gamepad.GamingIdleTimer
import dev.droidtop.shell.gamepad.GamingScreensaver
import dev.droidtop.shell.gamepad.GamingScreensaverSlide
import dev.droidtop.shell.gamepad.GamingShellFrame
import dev.droidtop.shell.gamepad.GamingLibrarySortChoices
import dev.droidtop.shell.gamepad.GamingSortChoice
import dev.droidtop.shell.gamepad.ShellProgressBar
import dev.droidtop.shell.gamepad.HelpRowClaim
import dev.droidtop.shell.gamepad.HelpRowOwner
import dev.droidtop.shell.gamepad.gamingLaunchInput
import dev.droidtop.shell.gamepad.GamingLaunchPresentation
import dev.droidtop.shell.gamepad.GamingLaunchFeedback
import dev.droidtop.shell.gamepad.gamingThemeGround
import dev.droidtop.shell.gamepad.GamingSection
import dev.droidtop.shell.gamepad.ShellBackStack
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
import dev.droidtop.shell.gamepad.pc.GamingLibraryEmptyState
import dev.droidtop.shell.gamepad.pc.GamingLibraryGrid
import dev.droidtop.shell.gamepad.pc.GridFollow
import dev.droidtop.shell.gamepad.pc.GRID_FOLLOW_MS
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.ShellWindow
import dev.droidtop.shell.gamepad.pc.GamingPageActionBand
import dev.droidtop.shell.gamepad.pc.GamingPrimaryAction
import dev.droidtop.shell.gamepad.QuickGlyph
import dev.droidtop.shell.gamepad.QuickGlyphIcon
import dev.droidtop.shell.gamepad.pc.GamingPageHero
import dev.droidtop.shell.gamepad.pc.GamingEmptyPageTab
import dev.droidtop.shell.gamepad.pc.gamingPageStatus
import dev.droidtop.shell.gamepad.pc.GamingPageStatusRow
import dev.droidtop.shell.gamepad.pc.gamingPageReadiness
import dev.droidtop.shell.gamepad.pc.PageStatusTone
import dev.droidtop.shell.gamepad.pc.GAMING_PAGE_ACTIONS_KEY
import dev.droidtop.shell.gamepad.pc.GamingGamePageLayout
import dev.droidtop.shell.gamepad.pc.GamingPageActions
import dev.droidtop.shell.gamepad.pc.gamePageHints
import dev.droidtop.shell.gamepad.pc.gamingOverviewFacts
import dev.droidtop.shell.gamepad.input.activeHintPairs
import dev.droidtop.shell.gamepad.input.SystemBrowserHints
import dev.droidtop.shell.gamepad.input.themedGameListHints
import dev.droidtop.shell.gamepad.pc.PageTab
import dev.droidtop.shell.gamepad.pc.rememberGamingPageTabsState
import dev.droidtop.shell.gamepad.pc.pageButtons
import dev.droidtop.shell.gamepad.pc.StripFact
import dev.mytop.pythia.ui.backend.Card
import dev.mytop.pythia.ui.backend.GetGameDetailResult
import dev.mytop.pythia.ui.backend.GameFields
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import kotlin.math.roundToLong
import kotlin.math.roundToInt

private enum class LibrarySort(val label: String, val natural: String, val reverse: String) {
    Title("Title", "A–Z", "Z–A"),
    RecentlyPlayed("Recently played", "Newest first", "Oldest first"),
    MostPlayed("Most played", "Most first", "Least first"),
    Playtime("Playtime", "Longest first", "Shortest first");

    fun order(reversed: Boolean): String = if (reversed) reverse else natural
}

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
    selectThemeFile: (suspend (String?) -> Answer)? = null,
) {
    var screensaverMode by remember(connection) { mutableStateOf(ScreensaverMode.OFF) }
    var screensaverLook by remember(connection) { mutableStateOf(ScreensaverLook()) }
    var screensaverSaving by remember(connection) { mutableStateOf(false) }
    var screensaverError by remember(connection) { mutableStateOf<Answer?>(null) }
    val appearance: @Composable () -> Unit = {
        if (selectThemeFile != null) PythiaThemeChooser(connection, selectedThemeFile, selectThemeFile)
        val scope = rememberCoroutineScope()
        Text("Screensaver", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScreensaverMode.entries.forEach { mode ->
                ShellChip(mode.label, on = screensaverMode == mode, enabled = !screensaverSaving, onClick = {
                    if (!screensaverSaving && screensaverMode != mode) {
                        screensaverSaving = true
                        screensaverError = null
                        scope.launch {
                            try {
                                val result = connection.call { setGamingScreensaver(mode.name) }
                                if (result is Answer.Ok) screensaverMode = mode else screensaverError = result
                            } finally {
                                screensaverSaving = false
                            }
                        }
                    }
                })
            }
        }
        fun saveLook(look: ScreensaverLook) {
            if (screensaverSaving || look == screensaverLook) return
            screensaverSaving = true
            screensaverError = null
            scope.launch {
                try {
                    val result = connection.call { setGamingScreensaverLook(look.content.name, look.dim, look.showName) }
                    if (result is Answer.Ok) screensaverLook = look else screensaverError = result
                } finally {
                    screensaverSaving = false
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScreensaverContent.entries.forEach { content ->
                ShellChip(content.label, on = screensaverLook.content == content, enabled = !screensaverSaving,
                    onClick = { saveLook(screensaverLook.copy(content = content)) })
            }
            ShellChip("Dim", on = screensaverLook.dim, enabled = !screensaverSaving,
                onClick = { saveLook(screensaverLook.copy(dim = !screensaverLook.dim)) })
            ShellChip("Show game name", on = screensaverLook.showName, enabled = !screensaverSaving,
                onClick = { saveLook(screensaverLook.copy(showName = !screensaverLook.showName)) })
        }
        screensaverError?.let { AnswerMessage(it) }
    }
    val state by connection.state.collectAsState()
    val libraryScope = rememberCoroutineScope()
    val libraryFeed = remember(connection, libraryScope) { PythiaGamingLibraryFeed(connection, libraryScope) }
    val feedCards by libraryFeed.games.collectAsState()
    val readyGames = (state as? PythiaState.Ready)?.games
    val readyLibrary = (readyGames as? TypedAnswer.Ok)?.value
    // The connection and its mapped feed publish independently. Wait for the matching snapshot.
    val libraryCards = feedCards?.takeIf { it == readyLibrary?.games }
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
    var page by remember {
        mutableStateOf(
            when {
                startInDiagnostics -> "Diagnostics"
                startInLibrary -> "Library"
                else -> "Home"
            },
        )
    }
    var codePairingRequest by remember(connection, connected) { mutableStateOf<Answer?>(null) }
    var submittingPairingCode by remember(connection, connected) { mutableStateOf(false) }
    val pairingScope = key(connection, connected) { rememberCoroutineScope() }
    var startupConfigRead by remember(connection) { mutableStateOf(false) }
    val gamingNav = remember(connection) { ShellBackStack(GamingSection.HOME) }
    val homePlace = ShellPlace.Section(GamingSection.HOME)
    fun systemGroup(system: String?): String = system?.let { "system:$it" } ?: "collection:all"
    fun isHomeSystemGroup(key: String): Boolean = key.startsWith("system:") || key == "collection:all"
    fun hasHomeGroup(): Boolean = gamingNav.section == GamingSection.HOME && gamingNav.groupKey != null
    var homeFocusShelfId by remember(connection) { mutableStateOf<String?>(null) }
    val homeShelves = remember(connection) { PythiaHomeShelfState() }
    val selected = gamingNav.detailId
    var pendingPlayId by remember { mutableStateOf<String?>(null) }
    var detailOrigin by remember { mutableStateOf<Rect?>(null) }
    var leavingDetail by remember { mutableStateOf(false) }
    val keyboardSmoke = gamingSmoke?.takeIf { it.keyboard }
    var keyboardSystemReturnTarget by remember { mutableStateOf<String?>(null) }
    var keyboardReturnTarget by remember { mutableStateOf<String?>(null) }
    fun closeGame() {
        if (keyboardSmoke != null) keyboardReturnTarget = gamingNav.detailId
        pendingPlayId = null
        leavingDetail = false
        detailOrigin = null
        gamingNav.back()
        page = if (gamingNav.section == GamingSection.HOME && !hasHomeGroup()) "Home" else "Library"
    }
    fun requestDetailBack() {
        pendingPlayId = null
        if (detailOrigin == null) closeGame() else leavingDetail = true
    }
    var query by remember { mutableStateOf(TextFieldValue()) }
    var installed by remember { mutableStateOf(false) }
    var favourites by remember { mutableStateOf(false) }
    var updatesOnly by remember { mutableStateOf(false) }
    var unidentifiedOnly by remember { mutableStateOf(false) }
    var platformFilter by remember { mutableStateOf<String?>(null) }
    var systemFilter by remember { mutableStateOf<String?>(null) }
    var storeFilter by remember { mutableStateOf<String?>(null) }
    var runnerFilter by remember { mutableStateOf<String?>(null) }
    var collectionFilter by remember(connection) { mutableStateOf<String?>(null) }
    var collections by remember(connection, connected) { mutableStateOf(emptyList<JsonObject>()) }
    var collectionError by remember(connection, connected) { mutableStateOf<Answer?>(null) }
    var loadingCollections by remember(connection, connected) { mutableStateOf(true) }
    var collectionRefresh by remember(connection) { mutableIntStateOf(0) }
    var managingCollections by remember(connection, connected) { mutableStateOf(false) }
    var sort by remember { mutableStateOf(LibrarySort.Title) }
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
    val emptyLibraryActionFocus = remember { FocusRequester() }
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
                        page = "Activity"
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
    var focusedLibraryGame by remember { mutableStateOf<String?>(null) }
    var focusedLibraryCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    fun acknowledgeLibraryFocus(target: String?) {
        if (target == null || returnFocus != target) return
        returnFocus = null
        if (keyboardReturnTarget == target && keyboardSmoke != null) {
            keyboardReturnTarget = null
            uiLog("ui: restored game focus id=$target")
            keyboardSmoke?.report(GamingSmokeStep.GAME_FOCUS)
        }
    }
    fun openLibraryGame(id: String, origin: Rect?, playNow: Boolean) {
        pendingPlayId = id.takeIf { playNow }
        detailOrigin = origin
        leavingDetail = false
        returnFocus = id
        if (page != "Library" || !hasHomeGroup()) gamingNav.openSection(GamingSection.PC_GAMES)
        gamingNav.rememberFocus(id)
        gamingNav.openDetail(id)
    }
    val browseCue = LocalPythiaThemeCue.current
    var favoriteBusy by remember(connection) { mutableStateOf(false) }
    var favoriteResult by remember(connection) { mutableStateOf<Answer?>(null) }
    fun themedGameAction(action: GamepadAction, game: Card): Boolean =
        handleEsDeGameListFaceAction(
            action,
            showInfo = { openLibraryGame(game.id, null, playNow = false) },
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
                    if (collections.none { it["id"]?.text() == collectionFilter }) collectionFilter = null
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
                    page = "Diagnostics"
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
    var menuReturnPage by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var savedPageFocus by remember { mutableStateOf(false) }
    val shellMenuOpen = menus.leftOpen || (connected && (menus.quickOpen || libraryOptionsOpen))
    fun saveMenuReturn() {
        if (shellMenuOpen) return
        menuReturnPage = page to selected
        savedPageFocus = pageFocus.saveFocusedChild()
    }
    fun openLeftMenu() {
        saveMenuReturn()
        menus.leftOpen = true
    }
    fun openQuickMenuAt(section: QuickSection?) {
        saveMenuReturn()
        menus.quickStart = section
        menus.quickOpen = true
    }
    fun openQuickMenu() = openQuickMenuAt(null)
    fun openQuickDownloads() = openQuickMenuAt(QuickSection.DOWNLOADS)
    val shoulderStrips = remember { ShoulderStripRegistry() }
    val shellMenus = ShellMenus(::openLeftMenu, ::openQuickMenu)
    fun openDownloads() {
        gamingNav.back()
        page = "Downloads"
    }
    fun goBackFromDetail() {
        if (page == "Save backups") page = "Library" else requestDetailBack()
    }
    val systemViewFade = remember { EsDeViewFade() }
    val systemViewSlide = remember { EsDeViewSlide() }
    val captureLayer = rememberGraphicsLayer()
    val systemViewTransitionRunning = systemViewFade.running || systemViewSlide.running
    fun switchSystemView(transition: EsDeViewTransition, changeView: () -> Unit) {
        if (systemViewFade.running || systemViewSlide.running) return
        val themed = themeViews["system"]?.primaryListElement() != null && themeViews["gamelist"] != null
        if (themed && themeTransitions[transition] == EsDeTransitionAnimation.FADE) {
            libraryScope.launch {
                systemViewFade.swap {
                    changeView()
                    if (keyboardSmoke != null && systemViewFade.opacity == 1f) {
                        uiLog("ui: swapped themed view at full fade=${transition.tag}")
                    }
                }
            }
        } else if (themed && themeTransitions[transition] == EsDeTransitionAnimation.SLIDE) {
            libraryScope.launch {
                val slid = systemViewSlide.swap(
                    towardsGamelist = transition == EsDeViewTransition.SYSTEM_TO_GAMELIST,
                    capture = {
                        if (captureLayer.size.width <= 0 || captureLayer.size.height <= 0) null
                        else try {
                            kotlinx.coroutines.withTimeoutOrNull(500) { captureLayer.toImageBitmap() }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            uiLog("theme: could not retain the outgoing view: ${error.message}")
                            null
                        }
                    },
                    changeView = changeView,
                )
                if (keyboardSmoke != null && slid) {
                    uiLog("ui: completed themed slide=${transition.tag}")
                }
            }
        } else {
            changeView()
        }
    }
    fun goBackFromLibrary(): Boolean {
        if (gamingNav.detailId != null) {
            goBackFromDetail()
        } else if (page == "Library" && hasHomeGroup()) {
            switchSystemView(EsDeViewTransition.GAMELIST_TO_SYSTEM) {
                if (keyboardSmoke != null) keyboardSystemReturnTarget = gamingNav.groupKey
                gamingNav.back()
                systemFilter = null
                returnFocus = null
                page = "Home"
            }
        } else {
            return false
        }
        return true
    }
    // Observe while the shell is connected so opening the menu does not race the first running-game snapshot.
    val runningGames by produceState(emptyMap<String, Boolean>(), connection, connected) {
        value = emptyMap()
        if (connected) connection.libraryRevision.collect {
            val result = connection.runningGames()
            if (result is TypedAnswer.Ok) {
                value = result.value.games.groupBy { it.gameId }.mapValues { (_, records) -> records.any { it.quittable } }
            }
        }
    }
    var quickQuitAccepted by remember(connection) { mutableStateOf<String?>(null) }
    if (keyboardSmoke != null) {
        LaunchedEffect(quickQuitAccepted, runningGames) {
            val gameId = quickQuitAccepted
            if (gameId != null && gameId !in runningGames) {
                uiLog("ui: Quick Menu stopped game id=$gameId")
            }
        }
    }
    val runningIds = runningGames.keys
    var launchPresentation by remember(connection, selected) { mutableStateOf<GamingLaunchPresentation?>(null) }
    var launchFeedbackStarted by remember(connection, selected) { mutableStateOf(false) }
    if (keyboardSmoke != null) {
        LaunchedEffect(selected, runningIds, launchPresentation, launchFeedbackStarted) {
            val gameId = selected
            if (gameId != null && gameId in runningIds && launchFeedbackStarted && launchPresentation == null) {
                uiLog("ui: backend reports running game id=$gameId")
                uiLog("ui: launch feedback cleared id=$gameId")
                keyboardSmoke?.report(GamingSmokeStep.LAUNCH)
            }
        }
    }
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
    var themedSearchOpen by remember(themedGroupList) { mutableStateOf(false) }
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
        if (libraryTheme != null) {
            saveMenuReturn()
            libraryOptionsOpen = true
        } else filteringLibrary = true
    }

    val homePrimary = themeViews["system"]?.primaryListElement()
    val themedHome = page == "Home" && homePrimary != null && libraryCards != null &&
        readyGames !is TypedAnswer.Other && connected
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(shellMenuOpen, windowFocused, page, selected, filteringLibrary, sortingLibrary, themedHome, themedGroupList, themedSearchOpen) {
        val returnPage = menuReturnPage ?: return@LaunchedEffect
        if (returnPage != (page to selected) || filteringLibrary || sortingLibrary) {
            menuReturnPage = null
            return@LaunchedEffect
        }
        if (shellMenuOpen || themedSearchOpen || !windowFocused) return@LaunchedEffect
        // Let the closing panel release focus before restoring the page's saved child.
        withFrameNanos { }
        if (!(savedPageFocus && pageFocus.restoreFocusedChild())) {
            requestFocusWhenAttached(if (themedHome || themedGroupList) shellFocusAnchor else menuButtonFocus, "Gaming Mode menu")
        }
        menuReturnPage = null
    }
    val idleTimer = remember { GamingIdleTimer() }
    var screensaverShowing by remember { mutableStateOf(false) }
    var screensaverSavedFocus by remember { mutableStateOf(false) }
    var screensaverRestorePage by remember { mutableStateOf<String?>(null) }
    fun dismissScreensaver() {
        screensaverRestorePage = page
        screensaverShowing = false
        idleTimer.noteInput()
    }
    LaunchedEffect(screensaverRestorePage) {
        val restorePage = screensaverRestorePage ?: return@LaunchedEffect
        withFrameNanos { }
        if (page == restorePage && windowFocused && !shellMenuOpen) {
            if (!(screensaverSavedFocus && pageFocus.restoreFocusedChild())) {
                requestFocusWhenAttached(if (themedHome || themedGroupList) shellFocusAnchor else menuButtonFocus, "Gaming Mode after screensaver")
            }
        }
        screensaverRestorePage = null
    }
    val screensaverAllowed = windowFocused && connected && runningIds.isEmpty() && !shellMenuOpen &&
        launchPresentation == null && selected == null && !filteringLibrary && !sortingLibrary && !libraryOptionsOpen && !themedSearchOpen &&
        !managingCollections && (page == "Home" || page == "Library")
    LaunchedEffect(screensaverAllowed, screensaverMode) {
        if (!screensaverAllowed || screensaverMode == ScreensaverMode.OFF) {
            screensaverShowing = false
            return@LaunchedEffect
        }
        idleTimer.collectIdle(screensaverMode.idleSeconds) {
            if (!screensaverShowing) {
                screensaverSavedFocus = pageFocus.saveFocusedChild()
                screensaverShowing = true
            }
        }
    }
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
    }.then(
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press) PadModality.touched()
                    if (screensaverMode == ScreensaverMode.OFF) continue
                    if (screensaverShowing && event.type == PointerEventType.Move &&
                        event.changes.any { it.position != it.previousPosition }
                    ) {
                        event.changes.forEach { it.consume() }
                        dismissScreensaver()
                    } else {
                        idleTimer.noteInput()
                    }
                }
            }
        },
    ).gamingLaunchInput(
        showing = launchPresentation != null,
        isBack = { event ->
            val action = event.gamingAction()
            action == GamepadAction.B || action == GamepadAction.BACK
        },
        dismiss = { launchPresentation = null },
    ).onPad(preview = true) { press ->
        if (screensaverShowing || menus.leftOpen || menus.quickOpen || editingDetailText) return@onPad false
        when (press.action) {
            GamepadAction.START, GamepadAction.R2 ->
                return@onPad shellMenus.handle(press.action, quickAvailable = connected)
            GamepadAction.SELECT -> {
                if (page != "Library" || selected != null || libraryCards == null) return@onPad false
                openLibraryOptions()
            }
            GamepadAction.X, GamepadAction.Y -> {
                if (page != "Library" || selected != null) return@onPad false
                if (libraryTheme == null) {
                    if (press.action != GamepadAction.Y) return@onPad false
                    sortingLibrary = true
                    return@onPad true
                }
                val game = libraryCards?.firstOrNull { it.id == focusedLibraryGame } ?: return@onPad false
                return@onPad themedGameAction(press.action, game)
            }
            GamepadAction.B, GamepadAction.BACK -> return@onPad goBackFromLibrary()
            GamepadAction.L, GamepadAction.R ->
                return@onPad shoulderStrips.handle(press.action, detailOpen = selected != null)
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
        val themeGameId = if (themeView == "gamelist") selected ?: focusedLibraryGame else null
        val themeGame = libraryCards?.firstOrNull { it.id == themeGameId }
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
                    systemCards.filter { card -> systemFilter?.let { it in card.systems } != false },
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
                            page = "Settings"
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
                val focusedCard = focusedLibraryGame
                    ?.takeIf { page == "Library" && selected == null }
                    ?.let { id -> libraryCards?.firstOrNull { it.id == id } }
                fun openHomeSystem(system: String?) {
                    switchSystemView(EsDeViewTransition.SYSTEM_TO_GAMELIST) {
                        clearLibraryFilters()
                        gamingNav.openSection(GamingSection.HOME)
                        gamingNav.openGroup(systemGroup(system))
                        returnFocus = gamingNav.focusHere
                        page = "Library"
                    }
                }
                val focusedHomeSystem = gamingNav.focusIn(homePlace)?.takeIf { it.startsWith("system:") }
                    ?.removePrefix("system:")
                val hints = when {
                    themedHome -> activeHintPairs(SystemBrowserHints)
                    page == "Library" && selected == null && libraryTheme != null ->
                        activeHintPairs(themedGameListHints(
                            gameUnderCursor = { focusedCard != null },
                            backAvailable = { hasHomeGroup() },
                        ))
                    else -> buildList {
                        if (selected != null) addAll(detailHints.filter { it.first != GamepadAction.B })
                        if (focusedCard != null) add(GamepadAction.A to "Open")
                        if (focusedCard?.installed == true) add(GamepadAction.X to "Play now")
                        if (page == "Library" && selected == null) {
                            add(GamepadAction.Y to "Sort")
                            add(GamepadAction.SELECT to "Filter")
                        }
                        add(GamepadAction.R2 to "Quick Menu")
                        if (selected != null || (page == "Library" && hasHomeGroup())) add(GamepadAction.B to "Back")
                    }
                }
                val pressHint: (GamepadAction) -> Unit = { action ->
                    when (action) {
                        GamepadAction.A -> if (themedHome) {
                            openHomeSystem(focusedHomeSystem)
                        } else if (focusedCard != null) {
                            openLibraryGame(focusedCard.id, focusedLibraryCoordinates.visibleBoundsInRoot(), playNow = false)
                        }
                        GamepadAction.X, GamepadAction.Y, GamepadAction.L2 -> if (selected != null) {
                            pressDetailHint?.invoke(action)
                        } else if (action == GamepadAction.Y) {
                            if (libraryTheme == null && page == "Library" && selected == null) sortingLibrary = true
                            else if (focusedCard != null && libraryTheme != null) themedGameAction(action, focusedCard)
                        } else if (action == GamepadAction.X && focusedCard != null) {
                            if (libraryTheme != null) themedGameAction(action, focusedCard)
                            else if (focusedCard.installed) {
                                openLibraryGame(focusedCard.id, focusedLibraryCoordinates.visibleBoundsInRoot(), playNow = true)
                            }
                        }
                        GamepadAction.SELECT -> openLibraryOptions()
                        GamepadAction.START -> openLeftMenu()
                        GamepadAction.R2 -> openQuickMenu()
                        GamepadAction.B -> { goBackFromLibrary() }
                        else -> Unit
                    }
                }
                GamingShellFrame(
                    screenKey = page,
                    focusAnchor = shellFocusAnchor,
                    helpOwner = if (connected) {
                        esDeHelpRowOwner(showHints = true, touchFirst = window.touchFirst, claim = helpClaim)
                    } else HelpRowOwner.NONE,
                    helpClaim = helpClaim,
                    helpSlot = helpTheme?.helpRowSlot(vertical = window.portrait, dimmed = shellMenuOpen)
                        ?: EsDeHelpRowSlot.esDeDefault(window.portrait),
                    helpRow = { background -> GamingHintBar(hints = hints, press = pressHint, background = background) },
                    themedHelpRow = if (helpTheme == null) null else {
                        { PythiaThemedHelp(helpTheme, shellMenuOpen, hints, pressHint) }
                    },
                    status = {},
                    // Home and Library share unkeyed selection state. Their detail transition already animates navigation.
                    animateScreenChanges = false,
                    menus = shellMenus,
                    shoulderStrips = shoulderStrips,
                ) { screenKey ->
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (val s = state) {
                            PythiaState.Connecting -> LoadingStatus("Connecting to Pythia…")
                            is PythiaState.Unavailable -> {
                                Text("Pythia is disconnected", style = MaterialTheme.typography.titleMedium)
                                Text(s.reason, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                Text("Pythia reconnects automatically.")
                                Button(onClick = connection::retryNow) { Text("Try again") }
                            }
                            is PythiaState.Ready -> when (screenKey) {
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
                                                            snapshotFlow { systemViewFade.running || systemViewSlide.running }.first { !it }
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
                                            connection, libraryCards, cardSize, namesUnderImages,
                                            shelfState = homeShelves,
                                            restoreFocus = gamingNav.focusHere?.takeUnless(::isHomeSystemGroup),
                                            restoreShelfId = homeFocusShelfId,
                                            onFocusRestored = { gamingNav.rememberFocus(null) },
                                            onOpenGame = { gameId, shelfId, origin, playNow ->
                                                pendingPlayId = gameId.takeIf { playNow }
                                                detailOrigin = origin
                                                leavingDetail = false
                                                homeFocusShelfId = shelfId
                                                gamingNav.openSection(GamingSection.HOME)
                                                gamingNav.rememberFocus(gameId)
                                                gamingNav.openDetail(gameId)
                                                page = "Library"
                                            },
                                            onOpenQuickMenu = ::openQuickMenu,
                                            onOpenQuickDownloads = ::openQuickDownloads,
                                            onOpenDownloads = ::openDownloads,
                                            onOpenLibrary = {
                                                gamingNav.openSection(GamingSection.PC_GAMES)
                                                page = "Library"
                                            },
                                        )
                                    }
                                }
                                "Library" -> if (selected != null) key(selected) {
                                    val gameId = selected
                                    val artworkRoles = remember(libraryCards, gameId) {
                                        libraryCards?.firstOrNull { it.id == gameId }?.art.orEmpty()
                                    }
                                    GamingDetailSurface(
                                        from = detailOrigin,
                                        leaving = leavingDetail,
                                        onLeft = ::closeGame,
                                        screenOrigin = { it.positionInRoot() },
                                    ) {
                                        GamePage(connection, gameId, artworkRoles,
                                            onEditingText = { editingDetailText = it },
                                            publishHints = { hints, press ->
                                                detailHints = hints
                                                pressDetailHint = press
                                            },
                                            keyboardSmoke = keyboardSmoke,
                                            observedRunning = gameId in runningIds,
                                            playOnOpen = pendingPlayId == gameId && !leavingDetail,
                                            playOnOpenOrigin = detailOrigin,
                                            onPlayOnOpenHandled = { pendingPlayId = null },
                                            onLaunching = {
                                                if (it != null) launchFeedbackStarted = true
                                                launchPresentation = it
                                            }, onBack = ::requestDetailBack, backLabel = if (gamingNav.section == GamingSection.HOME && !hasHomeGroup()) "Back to Home" else "Back to library", onRemoved = {
                                            returnFocus = null
                                            focusSearchOnReturn = true
                                            closeGame()
                                        }, onActivity = { gamingNav.back(); page = "Activity" }, onFindBackups = { title, keys ->
                                            saveSearch = title
                                            saveKeys = keys
                                            page = "Save backups"
                                        })
                                    }
                                } else {
                                    favoriteResult?.let { AnswerMessage(it) }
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
                                                }
                                                .onPad(preview = true) { press ->
                                                    if (press.action != GamepadAction.A) return@onPad false
                                                    gridFollow.flush()?.let { search = it }
                                                    searchSubmitted = true
                                                    true
                                                },
                                        )
                                        LaunchedEffect(focusSearchOnReturn) {
                                            if (focusSearchOnReturn) {
                                                searchFocus.requestFocus()
                                                focusSearchOnReturn = false
                                            }
                                        }
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            val filterCount = listOf(installed, favourites, updatesOnly, unidentifiedOnly).count { it } +
                                                listOfNotNull(platformFilter, systemFilter, storeFilter, runnerFilter, collectionFilter).size
                                            ShellChip(
                                                if (filterCount == 0) "Filter" else "Filter · $filterCount",
                                                on = filterCount > 0,
                                                modifier = Modifier.focusRequester(filterFocus)
                                                    .onFocusChanged { filterFocused = it.isFocused },
                                                onClick = { filteringLibrary = true },
                                            )
                                            ShellChip(
                                                "Sort by ${sort.label}",
                                                modifier = Modifier.focusRequester(sortFocus),
                                                onClick = { sortingLibrary = true },
                                            )
                                            ShellChip(
                                                "Show names under images",
                                                on = namesUnderImages,
                                                enabled = startupConfigRead && !savingDisplayPreference,
                                                onClick = {
                                                    val next = !namesUnderImages
                                                    changeDisplayPreference(
                                                        savesNamesUnderImages,
                                                        save = { connection.call { setLibraryNamesUnderImages(next) } },
                                                    ) { namesUnderImages = next }
                                                },
                                            )
                                            ShellChip(
                                                "Card size · ${cardSize.label}",
                                                enabled = startupConfigRead && !savingDisplayPreference,
                                                onClick = {
                                                    val next = cardSize.next()
                                                    changeDisplayPreference(
                                                        savesCardSize,
                                                        save = { connection.call { setLibraryCardSize(next.name) } },
                                                    ) { cardSize = next }
                                                },
                                            )
                                            ShellChip(
                                                label = when {
                                                    s.refreshingGames -> "Refreshing…"
                                                    s.games is TypedAnswer.Other -> "Retry loading games"
                                                    s.gamesRefreshError != null -> "Retry refresh"
                                                    else -> "Refresh"
                                                },
                                                enabled = !s.refreshingGames,
                                                onClick = { libraryScope.launch { libraryFeed.observeGames(rescan = true) } },
                                            )
                                            if (!libraryCards.isNullOrEmpty()) {
                                                ShellChip(
                                                    storeDiscoveryLabel,
                                                    enabled = !startingStoreDiscovery,
                                                    onClick = ::discoverStoreGames,
                                                )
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
                                        null -> LoadingStatus("Reading your library…")
                                        is TypedAnswer.Other -> AnswerMessage(answer.answer)
                                        is TypedAnswer.Ok -> if (libraryCards == null) {
                                            LoadingStatus("Reading your library…")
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
                                            val platforms = remember(systemCards) { libraryFilterOptions(systemCards.flatMap { it.platforms }) }
                                            val systems = remember(systemCards) { libraryFilterOptions(systemCards.flatMap { it.systems }) }
                                            val stores = remember(systemCards) { libraryFilterOptions(systemCards.flatMap { it.stores }) }
                                            val runners = remember(systemCards) { libraryFilterOptions(systemCards.flatMap { it.runners }) }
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
                                            if (!themedGroupList) TextButton(onClick = { managingCollections = true }) { Text("Manage collections…") }
                                            if (filteringLibrary) {
                                                if (keyboardSmoke != null) LaunchedEffect(Unit) {
                                                    uiLog("ui: reached Library filters")
                                                    keyboardSmoke?.report(GamingSmokeStep.FILTERS)
                                                }
                                                PythiaLibraryFilters(
                                                    facets = listOf(
                                                        PythiaLibraryFacet(
                                                            "System", orderGamingSystems(systems) { systemNames.systemDisplayName(it) },
                                                            systemFilter, label = { systemNames.systemDisplayName(it) },
                                                        ) { systemFilter = it },
                                                        PythiaLibraryFacet("Platform", platforms, platformFilter) { platformFilter = it },
                                                        PythiaLibraryFacet("Store", stores, storeFilter) { storeFilter = it },
                                                        PythiaLibraryFacet("Runner", runners, runnerFilter) { runnerFilter = it },
                                                        PythiaLibraryFacet(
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
                                            val games = remember(systemCards, search, installed, favourites, updatesOnly, unidentifiedOnly, sort, sortReversed, systemFilter, platformFilter, storeFilter, runnerFilter, collectionMembers) {
                                                val byTitle = compareBy<Card> { it.sortName.lowercase() }.thenBy { it.id }
                                                val textFilter = GamingSearch(search, normalize = ::normalizeSearchText)
                                                val filtered = systemCards.filter { game ->
                                                    textFilter.matches(game.title) &&
                                                        (!installed || game.installed) && (!favourites || game.favourite) &&
                                                        (!updatesOnly || game.hasUpdate) &&
                                                        (!unidentifiedOnly || game.unidentified == true) &&
                                                        systemFilter?.let { it in game.systems } != false &&
                                                        platformFilter?.let { it in game.platforms } != false &&
                                                        storeFilter?.let { it in game.stores } != false &&
                                                        runnerFilter?.let { it in game.runners } != false &&
                                                        (collectionMembers == null || game.id in collectionMembers)
                                                }
                                                fun inOrder(order: Comparator<Card>) = if (sortReversed) order.reversed() else order
                                                filtered.sortedWith(when (sort) {
                                                    LibrarySort.Title -> inOrder(byTitle)
                                                    LibrarySort.RecentlyPlayed -> gamingLibrarySort(
                                                        byTitle, inOrder(compareByDescending<Card> { it.lastPlayed }),
                                                    ) { it.lastPlayed != null }
                                                    LibrarySort.MostPlayed -> gamingLibrarySort(
                                                        byTitle, inOrder(compareByDescending<Card> { it.playcount }),
                                                    ) { it.playcount > 0 }
                                                    LibrarySort.Playtime -> gamingLibrarySort(
                                                        byTitle, inOrder(compareByDescending<Card> { it.playtimeHours }),
                                                    ) { it.playtimeHours.isFinite() && it.playtimeHours > 0 }
                                                })
                                            }
                                            if (libraryOptionsOpen && libraryTheme != null) {
                                                PythiaListOptions(
                                                    games = games,
                                                    smoke = keyboardSmoke != null,
                                                    onDismiss = { libraryOptionsOpen = false },
                                                    onFilter = { filteringLibrary = true },
                                                    onSort = { sortingLibrary = true },
                                                    onSearch = if (themedGroupList) ({ themedSearchOpen = true }) else null,
                                                    onJumpTo = { game ->
                                                        menuReturnPage = null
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
                                            LaunchedEffect(searchSubmitted, restoreGroupedFocus, games, windowFocused) {
                                                if (!searchSubmitted && !restoreGroupedFocus) return@LaunchedEffect
                                                if (themedGroupList && !windowFocused) return@LaunchedEffect
                                                val rememberedGame = gamingNav.focusHere.takeIf { restoreGroupedFocus && !searchSubmitted }
                                                val target = games.firstOrNull { it.id == rememberedGame } ?: games.firstOrNull()
                                                if (target != null) {
                                                    returnFocus = target.id
                                                    searchFocusRevision++
                                                } else {
                                                    requestFocusWhenAttached(emptyLibraryActionFocus, "Library search empty state")
                                                }
                                                searchSubmitted = false
                                                restoreGroupedFocus = false
                                            }
                                            val gameIndices = remember(games) { games.withIndex().associate { (index, game) -> game.id to index } }
                                            val removedFocus = focusedLibraryGame?.takeIf { returnFocus == null && it !in gameIndices }
                                            LaunchedEffect(removedFocus) {
                                                if (removedFocus != null && (focusedLibraryGame == null || focusedLibraryGame == removedFocus)) {
                                                    if (themedGroupList) searchSubmitted = true
                                                    else {
                                                        val target = if (games.isEmpty()) emptyLibraryActionFocus else searchFocus
                                                        requestFocusWhenAttached(target, "Library after game removal")
                                                    }
                                                    if (focusedLibraryGame == removedFocus) {
                                                        focusedLibraryGame = null
                                                        focusedLibraryCoordinates = null
                                                    }
                                                }
                                            }
                                            LaunchedEffect(games, returnFocus) {
                                                val target = returnFocus ?: return@LaunchedEffect
                                                val index = gameIndices[target] ?: -1
                                                if (index < 0) {
                                                    returnFocus = null
                                                    if (themedGroupList) searchSubmitted = true
                                                    else requestFocusWhenAttached(searchFocus, "Library search")
                                                } else if (libraryTheme == null && libraryScroll.layoutInfo.visibleItemsInfo.none { it.key == target }) {
                                                    libraryScroll.scrollToItem(index)
                                                }
                                            }
                                            if (!themedGroupList) {
                                                val count = ValueFormat.count(games.size.toLong())
                                                Text(if (games.size == 1) "$count game" else "$count games")
                                            }
                                            if (cards.isEmpty()) {
                                                GamingLibraryEmptyState(
                                                    message = "Your library is empty.",
                                                    actionLabel = storeDiscoveryLabel,
                                                    actionModifier = Modifier.focusRequester(emptyLibraryActionFocus),
                                                    actionEnabled = !startingStoreDiscovery,
                                                    onAction = ::discoverStoreGames,
                                                    extra = {
                                                        ShellChip("Add a folder", onClick = { page = "Folders" })
                                                        storeDiscoveryError?.let { AnswerMessage(it) }
                                                    },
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
                                                            else Modifier.focusRequester(emptyLibraryActionFocus)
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
                                                            inCollection = shownGroup.isEmpty() || shownGroup.startsWith("collection:"),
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
                                                    actionModifier = Modifier.focusRequester(emptyLibraryActionFocus),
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
                                                        namesUnderImages = namesUnderImages,
                                                        restoreFocus = returnFocus == game.id,
                                                        restored = { acknowledgeLibraryFocus(game.id) },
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
                                "Folders" -> FoldersPage(connection, onActivity = { page = "Activity" })
                                "Downloads" -> DownloadsPage(
                                    connection, folder = downloadFolder, onFolderChange = { downloadFolder = it },
                                    onActivity = { page = "Activity" },
                                )
                                "Activity" -> ActivityPage(connection, onViewUpdates = {
                                    clearLibraryFilters()
                                    updatesOnly = true
                                    gamingNav.openSection(GamingSection.PC_GAMES)
                                    returnFocus = null
                                    page = "Library"
                                })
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
                                    onActivity = { page = "Activity" },
                                )
                                "Save backups" -> key(selected) {
                                    SaveBackupsPage(
                                        connection, initialQuery = saveSearch, gameKeys = saveKeys, gameId = selected,
                                        onBack = if (selected != null) ({ page = "Library" }) else null,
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
                                    onActivity = { page = "Activity" },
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
            }
        } else if (windowLayers.isNotEmpty()) {
            PythiaThemeWindow(windowLayers, themeGeometry.widthDp.dp, themeGeometry.heightDp.dp, shellMenuOpen)
        }
        if (systemViewFade.running) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = systemViewFade.opacity }.background(Color.Black))
        }
        val runningCards = remember(connected, runningIds, libraryCards) {
            if (!connected) emptyList() else {
                val byId = libraryCards.orEmpty().associateBy(Card::id)
                runningIds.distinct().mapNotNull(byId::get)
            }
        }
        fun openRunningGame(game: Card) {
            gamingNav.openSection(GamingSection.PC_GAMES)
            openLibraryGame(game.id, null, playNow = false)
            page = "Library"
        }
        if (menus.leftOpen) {
            val runningCard = runningCards.firstOrNull()
            PythiaGamingNavigation(
                page,
                dismiss = { menus.leftOpen = false },
                openQuickMenu = if (connected) ::openQuickMenu else null,
                runningTitle = runningCard?.title,
                openRunningGame = { runningCard?.let(::openRunningGame) },
            ) { destination ->
                if (hasHomeGroup()) systemFilter = null
                pendingPlayId = null
                if (destination != "Library" || selected == null) returnFocus = null
                page = destination
                when (destination) {
                    "Home" -> gamingNav.openSection(GamingSection.HOME)
                    "Library" -> gamingNav.openSection(GamingSection.PC_GAMES)
                    else -> gamingNav.back()
                }
                saveSearch = ""
                saveKeys = emptySet()
            }
        }
        if (connected && menus.quickOpen) {
            val runningGameActions = remember(connection) { PythiaRunningGameActions(connection, libraryScope) }
            val activeJobs = rememberPythiaActiveJobs(connection)
            PythiaQuickMenu(
                onDismiss = { menus.quickOpen = false },
                openLeftMenu = ::openLeftMenu,
                downloadsActive = activeJobs.isNotEmpty(),
                startSection = menus.quickStart,
            ) { section, close ->
                if (section == QuickSection.DOWNLOADS && keyboardSmoke != null) {
                    LaunchedEffect(Unit) {
                        uiLog("ui: reached Quick Menu Downloads")
                        keyboardSmoke?.report(GamingSmokeStep.QUICK_DOWNLOADS)
                        val stoppedGame = quickQuitAccepted
                        if (keyboardSmoke != null && stoppedGame != null && stoppedGame !in runningGames) {
                            uiLog("ui: Quick Menu returned to Downloads after stopping id=$stoppedGame")
                            keyboardSmoke?.report(GamingSmokeStep.AFTER_QUIT)
                        }
                    }
                }
                val openActivity = {
                    page = "Activity"
                    gamingNav.back()
                    close()
                }
                when (section) {
                    QuickSection.APPS -> PythiaRunningGamesPane(
                        connection, runningCards, runningGames, runningGameActions, keyboardSmoke,
                        onQuitAccepted = { if (keyboardSmoke != null) quickQuitAccepted = it },
                        onOpen = { game ->
                            openRunningGame(game)
                            close()
                        },
                    )
                    QuickSection.DOWNLOADS -> DownloadsPage(
                        connection, folder = downloadFolder, onFolderChange = { downloadFolder = it },
                        onActivity = openActivity,
                        quickMenuJobs = activeJobs,
                        onViewUpdates = {
                            clearLibraryFilters()
                            updatesOnly = true
                            gamingNav.openSection(GamingSection.PC_GAMES)
                            page = "Library"
                            close()
                        },
                    )
                    QuickSection.PLUGINS -> PluginsPage(connection)
                    QuickSection.SYSTEM -> SettingsPage(
                        connection,
                        offeredUpdate = automaticUpdate,
                        onUpdateChannelChanged = {
                            automaticUpdate = null
                            dismissedUpdate = null
                            updateChannelRevision++
                        },
                        onActivity = openActivity,
                        appearance = appearance,
                        header = { PythiaQuickStatusHeader() },
                    )
                    else -> Unit
                }
            }
        }
        if (screensaverShowing && screensaverAllowed) {
            val content = screensaverLook.content
            val slides by produceState<List<GamingScreensaverSlide>?>(null, connection, libraryCards, content) {
                val cards = libraryCards.orEmpty()
                value = when (content) {
                    ScreensaverContent.COVERS -> cards.filter { "cover" in it.art }.map { GamingScreensaverSlide(it.title, it.id) }
                    ScreensaverContent.SCREENSHOTS -> buildList {
                        for (card in cards.filter { "steam" in it.stores }.shuffled()) {
                            val art = connection.call { getGameArtList(card.id).asAnswer() }
                            if (art.rows("screenshots").isNotEmpty()) add(GamingScreensaverSlide(card.title, card.id))
                            if (size >= 200) break
                        }
                    }
                    else -> emptyList()
                }
            }
            GamingScreensaver(
                look = screensaverLook,
                slides = slides,
                nowMillis = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
                formatClock = { formatPythiaEsDeDate(it / 1000L, "%H:%M") },
                onDismiss = ::dismissScreensaver,
            ) { gameId, modifier ->
                val role = if (content == ScreensaverContent.SCREENSHOTS) "screenshot" else "cover"
                GameCover(connection, gameId, role = role, imageModifier = modifier)
            }
        }
        launchPresentation?.let { launch ->
            val gameId = launch.id
            val artwork = libraryCards?.firstOrNull { it.id == gameId }?.art.orEmpty()
            var unavailable by remember(gameId, artwork) { mutableStateOf(emptySet<String>()) }
            val artworkRole = (wideGameArtworkRoles + "cover").firstOrNull { it in artwork && it !in unavailable }
            GamingLaunchFeedback(
                presentation = launch,
                screenOrigin = { it.positionInRoot() },
                artwork = { modifier, scale ->
                    if (artworkRole != null) {
                        GameCover(
                            connection, gameId,
                            role = artworkRole,
                            imageModifier = modifier,
                            contentScale = scale,
                            onImageUnavailable = { unavailable = unavailable + artworkRole },
                        )
                    }
                },
            )
        }
    }
    if (themedSearchOpen && themedGroupList) {
        var draft by remember { mutableStateOf(query) }
        val applySearch = {
            gridFollow.typed(draft.text.trim(), searchClock.elapsedNow().inWholeMilliseconds)
            gridFollow.flush()?.let { search = it }
            query = draft
            menuReturnPage = null
            searchSubmitted = true
            themedSearchOpen = false
        }
        val focus = remember { FocusRequester() }
        Dialog(onDismissRequest = { themedSearchOpen = false }) {
            Column(Modifier.background(MenuTokens.OverlaySurface).padding(20.dp)) {
                GamingSearchField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = "Search games",
                    modifier = Modifier.focusRequester(focus).onPad(preview = true) { press ->
                        if (press.action != GamepadAction.A) return@onPad false
                        applySearch()
                        true
                    },
                )
                TextButton(onClick = applySearch) { Text("Search") }
            }
            LaunchedEffect(focus) { requestFocusWhenAttached(focus, "Themed game search") }
        }
    }
    if (connected && sortingLibrary && page == "Library" && selected == null) {
        val dismissSort = {
            if (themedGroupList) {
                sortingLibrary = false
                restoreGroupedFocus = true
            } else closeSort()
        }
        Dialog(onDismissRequest = dismissSort) {
            GamingLibrarySortChoices(
                choices = LibrarySort.entries.map { choice -> GamingSortChoice(choice.label, choice.order(choice == sort && sortReversed)) },
                current = sort.ordinal,
                onChoose = { index ->
                    val next = LibrarySort.entries[index]
                    sortReversed = next == sort && !sortReversed
                    sort = next
                },
                onDismiss = dismissSort,
                onMove = { _, _ -> PadModality.padDriving() },
            ) { onPad, content ->
                GamingMenuPanel(
                    modifier = Modifier.width(LocalShellWindow.current.panelWidth(560.dp)),
                    focusLabel = "Sort by",
                    title = "Sort by",
                    onPad = onPad,
                    content = content,
                )
            }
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
    smoke: Boolean,
    onDismiss: () -> Unit,
    onFilter: () -> Unit,
    onSort: () -> Unit,
    onSearch: (() -> Unit)?,
    onJumpTo: (Card) -> Unit,
) {
    var pickingLetter by remember { mutableStateOf(false) }
    val firstByLetter = remember(games) { games.groupBy { gamingTitleInitial(it.title) }.entries.sortedBy { it.key } }
    val back: () -> Unit = { if (pickingLetter) pickingLetter = false else onDismiss() }
    fun jump(game: Card) {
        onJumpTo(game)
        onDismiss()
    }
    Dialog(onDismissRequest = back) {
        if (smoke) {
            val dialogWindow = LocalWindowInfo.current
            LaunchedEffect(dialogWindow) {
                snapshotFlow { dialogWindow.isWindowFocused }.first { it }
                withFrameNanos { }
                uiLog("ui: reached Library list options")
            }
        }
        val actions = if (pickingLetter) {
            firstByLetter.map { (letter, entries) -> ActionRow(letter.toString(), null, onSelect = { jump(entries.first()) }) }
        } else buildList {
            add(ActionRow("Filter", null, onSelect = { onDismiss(); onFilter() }))
            add(ActionRow("Sort by", null, onSelect = { onDismiss(); onSort() }))
            if (onSearch != null) add(ActionRow("Search", null, onSelect = { onDismiss(); onSearch() }))
            if (games.isNotEmpty()) {
                add(ActionRow("Jump to letter", null, onSelect = { pickingLetter = true }))
                add(ActionRow("Random game", null, onSelect = { jump(games.random()) }))
            }
        }
        GamingActionSheet(
            title = if (pickingLetter) "Jump to letter" else "List options",
            actions = actions,
            onDismiss = back,
            modifier = Modifier.width(LocalShellWindow.current.panelWidth(480.dp)),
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
    namesUnderImages: Boolean,
    restoreFocus: Boolean,
    restored: () -> Unit,
    onFocus: (Boolean, LayoutCoordinates?) -> Unit,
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
        if (game.installed) "Installed" else "Not installed",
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
        onPlay = if (game.installed) {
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
    choices: Answer?,
    result: Answer?,
    busy: Boolean,
    retry: () -> Unit,
    save: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val fields = (choices as? Answer.Ok)?.fields
    val current = fields?.get("current") as? JsonObject
    val currentExe = current?.get("exe")?.text().orEmpty()
    val currentVia = current?.get("via")?.text()
    val manual = fields?.get("chose")?.text() == "true"
    val complete = fields?.get("candidates") is JsonArray && fields["vias"] is JsonArray &&
        (fields["windows"] as? JsonPrimitive)?.booleanOrNull != null
    val options = if (complete) launchOptions(choices) else emptyList()
    val actions = buildList<ActionRow> {
        if (!busy && choices != null && !complete) add(ActionRow("Retry launch options", onSelect = retry))
        if (!busy) {
            options.distinct().forEach { option ->
                val currentOption = option.exe == currentExe && option.via == currentVia
                val method = if (option.via == "wine") "with Wine" else "natively"
                if (!manual || !currentOption) {
                    val label = if (currentOption) "Keep ${option.exe} $method as my choice" else "Choose ${option.exe} $method"
                    add(ActionRow(label) { save(option.exe, option.via) })
                }
            }
            if (complete && manual) add(ActionRow("Use automatic choice") { save("", "native") })
        }
    }
    val window = LocalShellWindow.current
    val sheet: @Composable (Modifier) -> Unit = { modifier ->
        GamingActionSheet(
            title = dev.droidtop.shell.gamepad.pc.RUN_WITH,
            actions = actions,
            onDismiss = onDismiss,
            modifier = modifier,
        ) {
            when {
                busy -> LoadingStatus("Saving launch choice…")
                choices == null -> LoadingStatus("Reading launch options…")
                choices !is Answer.Ok -> AnswerMessage(choices)
                !complete -> Text("Pythia returned incomplete launch options.")
                options.isEmpty() -> Text("No compatible launch programs were found in this folder.")
            }
            if (currentExe.isNotBlank()) {
                val method = if (currentVia == "wine") "with Wine" else "natively"
                Text("Play starts $currentExe $method.")
                Text(if (manual) "Custom choice" else "Automatic choice")
            }
            if (options.any { it.via == "wine" } && fields?.get("wine")?.text().isNullOrBlank()) {
                Text("Wine is required for the Windows programs listed here. Pythia could not find it.")
            }
            result?.let { AnswerMessage(it, "Launch choice saved.") }
        }
    }
    if (anchor != null) {
        PythiaMenuPopup(onDismiss, anchor) {
            sheet(
                Modifier.width(window.panelWidth(GamingAnchoredMenuSize.width))
                    .heightIn(max = GamingAnchoredMenuSize.maxHeight(window.pressTarget, MenuTokens.RowSpacing)),
            )
        }
    } else {
        Dialog(onDismissRequest = onDismiss) {
            sheet(Modifier.width(window.panelWidth(480.dp)))
        }
    }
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

private val wideGameArtworkRoles = listOf("background", "banner")

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun GamePage(
    connection: PythiaConnection,
    id: String,
    artworkRoles: List<String>,
    observedRunning: Boolean,
    keyboardSmoke: GamingSmoke? = null,
    onEditingText: (Boolean) -> Unit,
    publishHints: (List<Pair<GamepadAction, String>>, (GamepadAction) -> Unit) -> Unit,
    playOnOpen: Boolean,
    playOnOpenOrigin: Rect?,
    onPlayOnOpenHandled: () -> Unit,
    onLaunching: (GamingLaunchPresentation?) -> Unit,
    backLabel: String,
    onBack: () -> Unit,
    onRemoved: () -> Unit,
    onActivity: () -> Unit,
    onFindBackups: (String, Set<String>) -> Unit,
) {
    var runWithCoordinates by remember(id) { mutableStateOf<LayoutCoordinates?>(null) }
    var optionsCoordinates by remember(id) { mutableStateOf<LayoutCoordinates?>(null) }
    var playCoordinates by remember(id) { mutableStateOf<LayoutCoordinates?>(null) }
    var detail by remember(id) { mutableStateOf<TypedAnswer<GetGameDetailResult>?>(null) }
    var lastLoadedTitle by remember(id) { mutableStateOf<String?>(null) }
    var detailRetry by remember(id) { mutableIntStateOf(0) }
    var play by remember(id) { mutableStateOf<Answer?>(null) }
    var choices by remember(id) { mutableStateOf<Answer?>(null) }
    var launchChoiceResult by remember(id) { mutableStateOf<Answer?>(null) }
    var showChoices by remember(id) { mutableStateOf(false) }
    var gameOptionsOpen by remember(id) { mutableStateOf(false) }
    var returnToOptionsButton by remember(id) { mutableStateOf(false) }
    var showHistory by remember(id) { mutableStateOf(false) }
    var confirmWineSetup by remember(id) { mutableStateOf(false) }
    var choosingManager by remember(id) { mutableStateOf(false) }
    var showingCompatibility by remember(id) { mutableStateOf(false) }
    var showingScreenshots by remember(id) { mutableStateOf(false) }
    var editingCollections by remember(id) { mutableStateOf(false) }
    var editingNotes by remember(id) { mutableStateOf(false) }
    var notesDraft by remember(id) { mutableStateOf<String?>(null) }
    SideEffect { onEditingText(editingNotes) }
    DisposableEffect(id) { onDispose { onEditingText(false) } }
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
    var pendingLaunch by remember(connection, id) { mutableStateOf<Answer.Ok?>(null) }
    var quitRequest by remember(id) { mutableStateOf<Answer.Ok?>(null) }
    var runningStatusError by remember(id) { mutableStateOf<Answer?>(null) }
    var refreshingControls by remember(id) { mutableStateOf(true) }
    var launchFailure by remember(id) { mutableStateOf<String?>(null) }
    var gameActionResult by remember(id) { mutableStateOf<Pair<Answer, String>?>(null) }
    var busy by remember(id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val gameLauncher = remember(connection) { PythiaGameLauncher(connection) }
    val reloadLock = remember(connection, id) { Mutex() }
    fun finishLaunchCheck(message: String? = null) {
        val request = pendingLaunch ?: return
        pendingLaunch = null
        launchStatusChecks = 0
        onLaunching(null)
        if (message != null && gameActionResult?.first === request) gameActionResult = request to message
    }
    suspend fun refreshRunningStatus() {
        when (val active = connection.runningGames()) {
            is TypedAnswer.Ok -> {
                runningStatusError = null
                val runningEntries = active.value.games.filter { it.gameId == id }
                runningQuittable = runningEntries.takeIf { it.isNotEmpty() }?.any { it.quittable }
                if (runningEntries.isNotEmpty()) finishLaunchCheck("Game is running.")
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
    }
    // The shell reads running games independently of the detail page's metadata and launch options.
    LaunchedEffect(observedRunning, pendingLaunch) {
        if (observedRunning) finishLaunchCheck("Game is running.")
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
                    if (launchStatusChecks > 0 && --launchStatusChecks == 0) {
                        val message = if (runningStatusError != null) null else {
                            val via = pendingLaunch?.fields?.get("via")?.text()
                            if (via == "steam") "Launch requested in Steam. The game hasn’t appeared yet."
                            else "Launch requested. The game hasn’t appeared yet."
                        }
                        finishLaunchCheck(message)
                    }
                }
            }
        }
    }
    suspend fun reload(): Unit = reloadLock.withLock {
        refreshingControls = true
        choices = null
        try {
            val loadedDetail = connection.gameDetail(id)
            detail = loadedDetail
            if (loadedDetail !is TypedAnswer.Ok) {
                play = null
                // Running state comes from the backend independently of the game's library record.
                refreshRunningStatus()
                return@withLock
            }
            lastLoadedTitle = loadedDetail.value.fields.title
            play = connection.call { getPlayState(id) }
            refreshRunningStatus()
        } finally {
            refreshingControls = false
        }
        if (showChoices) choices = connection.call { getLaunchChoices(id) }
    }
    fun refreshLaunchChoices() {
        choices = null
        scope.launch {
            reloadLock.withLock {
                if (showChoices) choices = connection.call { getLaunchChoices(id) }
            }
        }
    }
    fun saveLaunchChoice(executable: String, method: String) {
        if (busy || choices !is Answer.Ok) return
        busy = true
        launchChoiceResult = null
        scope.launch {
            try {
                val changed = connection.call { setLaunch(id, executable, method) }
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
                val changed = connection.call { setVariantDetails(id, path, kind, language) }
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !busy, onClick = { runFolderAction(path, rescan = false) }) { Text("Open folder") }
            TextButton(enabled = !busy, onClick = { runFolderAction(path, rescan = true) }) { Text("Rescan folder") }
        }
        pendingFolderAction?.takeIf { it.first == path }?.let { LoadingStatus(it.second) }
        folderActionError?.takeIf { it.first == path }?.let { AnswerMessage(it.second) }
    }
    LaunchedEffect(connection, id, detailRetry) {
        connection.libraryRevision.collect { reload() }
    }
    val detailTabs = rememberGamingPageTabsState(id)
    val detailTab = detailTabs.selected
    val detailPageState = rememberLazyListState()
    fun selectTab(index: Int) {
        detailTabs.select(index, detailPageState)
    }
    val configuredRunners = (detail as? TypedAnswer.Ok)?.value?.fields?.runners.orEmpty()
    val primary = primaryAction(play, configuredRunners)
    val alreadyRunning = observedRunning || runningQuittable != null
    LaunchedEffect(play, primary.canChooseLaunch) {
        if (play is Answer.Ok && !primary.canChooseLaunch && showChoices) showChoices = false
    }
    fun canLaunch() = !busy && !refreshingControls && runningStatusError == null && !alreadyRunning && launchStatusChecks == 0 && primary.enabled
    val cue = LocalPythiaThemeCue.current
    fun launchGame(game: GameFields, shortcutOrigin: Rect? = null) {
        if (!canLaunch()) return
        busy = true
        gameActionResult = null
        val playing = primary.action == GameAction.PLAY
        if (playing) {
            cue(UiSound.LAUNCH)
            val origin = shortcutOrigin ?: playCoordinates.visibleBoundsInRoot()
            val route = (play as? Answer.Ok)?.fields?.get("primary") as? JsonObject
            val launcherName = if (route?.get("via")?.text() == "steam") "Steam" else primary.runnerName
            onLaunching(GamingLaunchPresentation(id, game.title, launcherName, origin))
        }
        scope.launch {
            try {
                val launched = gameLauncher.launch(id)
                val launchFields = (launched as? Answer.Ok)?.fields
                val feedback = when {
                    (launchFields?.get("install") as? JsonPrimitive)?.booleanOrNull == true ->
                        "Installation requested in the store launcher."
                    launchFields?.get("via")?.text() == "steam" -> "Launch requested in Steam."
                    else -> "Launch requested."
                }
                when (launched) {
                    is Answer.Error -> launchFailure = launched.message
                    is Answer.Unavailable -> launchFailure = launched.message
                    else -> gameActionResult = launched to feedback
                }
                if (launched is Answer.Ok) {
                    if (playing) {
                        pendingLaunch = launched
                        // Steam may be starting its client or preparing the game before it reports an active app.
                        launchStatusChecks = if (launchFields?.get("via")?.text() == "steam") 15 else 5
                    }
                    connection.refreshGames()
                    reload()
                }
            } finally {
                if (playing && pendingLaunch == null) onLaunching(null)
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
            launchFailure = when {
                runningStatusError != null -> "Could not check whether the game is running."
                alreadyRunning -> "This game is already running."
                !primary.reason.isNullOrBlank() -> primary.reason
                primary.action == GameAction.INSTALL -> "Install this game before playing."
                primary.action == GameAction.UPDATE -> "Update this game before playing."
                else -> "This game is not ready to play."
            }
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
    val backFocus = remember(id) { FocusRequester() }
    val playFocus = remember(id) { FocusRequester() }
    val runWithFocus = remember(id) { FocusRequester() }
    val optionsFocus = remember(id) { FocusRequester() }
    var menuReturnFocus by remember(id) { mutableStateOf<FocusRequester?>(null) }
    val menuOrDialogOpen = showChoices || gameOptionsOpen || choosingManager ||
        showingCompatibility || removeTitle != null || launchFailure != null
    val playAvailable = canLaunch()
    LaunchedEffect(menuReturnFocus, menuOrDialogOpen, busy, refreshingControls, playAvailable) {
        val requester = menuReturnFocus
        if (requester != null && !menuOrDialogOpen && !busy && !refreshingControls) {
            androidx.compose.runtime.withFrameNanos { }
            val target = when {
                detail !is TypedAnswer.Ok -> backFocus
                requester === playFocus && !playAvailable -> optionsFocus
                else -> requester
            }
            val coordinates = when (target) {
                playFocus -> playCoordinates
                runWithFocus -> runWithCoordinates
                optionsFocus -> optionsCoordinates
                else -> null
            }
            if (target !== backFocus && coordinates.visibleMenuAnchor() == null) {
                val visibleBand = detailPageState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.key == GAMING_PAGE_ACTIONS_KEY }
                // The desktop page starts with Back and the shared artwork item before the action band.
                detailPageState.scrollToItem(visibleBand?.index ?: 2)
            } else if (target === backFocus) {
                detailPageState.scrollToItem(0)
            }
            requestFocusWhenAttached(target, "Game page action")
            menuReturnFocus = null
        }
    }
    var backFocused by remember(id) { mutableStateOf(false) }
    var backWasFocused by remember(id) { mutableStateOf(false) }
    var playFocused by remember(id) { mutableStateOf(false) }
    var initialFocusResolved by remember(id) { mutableStateOf(false) }
    val readyToFocusPlay = detail is TypedAnswer.Ok && primary.action == GameAction.PLAY && playAvailable
    LaunchedEffect(id, readyToFocusPlay, backWasFocused, backFocused) {
        if (readyToFocusPlay && backWasFocused && !initialFocusResolved) {
            initialFocusResolved = true
            if (backFocused && !menuOrDialogOpen && menuReturnFocus == null) {
                requestFocusWhenAttached(playFocus, "Game page Play")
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
    fun openGameOptions(fromButton: Boolean = false) {
        if (busy || detail !is TypedAnswer.Ok) return
        returnToOptionsButton = fromButton
        gameOptionsOpen = true
    }
    val pageActions = (detail as? TypedAnswer.Ok)?.value?.fields?.let { game ->
        GamingPageActions(
            onPrimary = { launchGame(game) },
            onFavourite = { toggleFavourite(game) },
            onOptions = { openGameOptions(fromButton = true) },
            onRunWith = {
                showChoices = !showChoices
                if (showChoices) refreshLaunchChoices()
            },
        )
    }
    val detailHints = if (pageActions != null && !menuOrDialogOpen && !editingNotes) {
        activeHintPairs(gamePageHints(
            primaryVerb = primary.label,
            primaryAvailable = { playAvailable },
            confirmAvailable = { false },
        ))
    } else emptyList()
    val currentHintAction by rememberUpdatedState<(GamepadAction) -> Unit> { action ->
        if (detailHints.any { it.first == action }) {
            pageActions?.shortcut(
                action,
                onStepTab = { selectTab(detailTabs.index + it) },
                onOptionsShortcut = { openGameOptions() },
            )
        }
    }
    val pressHint = remember(id) { { action: GamepadAction -> currentHintAction(action) } }
    SideEffect { publishHints(detailHints, pressHint) }
    val tabHintLabels: (GamepadAction) -> String = LocalGamingHintLabels.current ?: { it.name }
    if (keyboardSmoke != null && detail is TypedAnswer.Ok) {
        LaunchedEffect(id, detailTab) {
            uiLog("ui: rendered game detail id=$id tab=${detailTab.name}")
            if (detailTab == PageTab.VERSIONS) keyboardSmoke.report(GamingSmokeStep.VERSIONS)
        }
    }
    if (keyboardSmoke != null) {
        LaunchedEffect(id, readyToFocusPlay, playFocused) {
            if (readyToFocusPlay && playFocused) uiLog("ui: focused game detail Play id=$id")
        }
    }
    val game = (detail as? TypedAnswer.Ok)?.value?.fields
    GamingGamePageLayout(
        pageState = detailPageState,
        pageTabs = detailTabs,
        modifier = Modifier.gamingThemeGround().onPad(preview = true) { press ->
            if (menuOrDialogOpen || editingNotes) return@onPad false
            val actions = pageActions ?: return@onPad false
            val handled = actions.shortcut(
                action = press.action,
                onStepTab = { selectTab(detailTabs.index + it) },
                onOptionsShortcut = { openGameOptions() },
            )
            if (handled) PadModality.padDriving()
            handled
        },
        arrangement = Arrangement.spacedBy(12.dp),
        ready = game != null,
        shoulderGlyphs = true,
        onSelectTab = ::selectTab,
        previousLabel = tabHintLabels(GamepadAction.L),
        nextLabel = tabHintLabels(GamepadAction.R),
        useComposeFocus = true,
        beforeHeader = {
            item {
                TextButton(
                    onClick = onBack,
                    modifier = Modifier.focusRequester(backFocus).onFocusChanged {
                        backFocused = it.isFocused
                        if (it.isFocused) backWasFocused = true
                    },
                ) { Text(backLabel) }
            }
        },
        hero = {
            if (game != null) {
                val roles by produceState(artworkRoles.toSet(), connection, id, artworkRoles) {
                    val answer = connection.call { getGameArtList(id).asAnswer() }
                    val listed = (answer as? Answer.Ok)?.fields?.get("roles") as? JsonObject
                    value = listed?.filterValues { it is JsonObject }?.keys ?: artworkRoles.toSet()
                }
                var unavailable by remember(id, roles) { mutableStateOf(emptySet<String>()) }
                val available = roles - unavailable
                val statuses = buildList {
                    if (play is Answer.Ok && !refreshingControls && runningStatusError == null) {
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
                    hero = wideGameArtworkRoles.firstOrNull { it in available },
                    cover = "cover".takeIf { it in available },
                    logo = "logo".takeIf { it in available },
                    status = { modifier ->
                        if (statuses.isNotEmpty()) GamingPageStatusRow(statuses, modifier)
                    },
                ) { role, label, scale, alignment, modifier, onWidth ->
                    GameCover(
                        connection, id,
                        role = role,
                        imageLabel = label,
                        imageModifier = modifier,
                        contentScale = scale,
                        alignment = alignment,
                        onImageWidth = onWidth,
                        onImageUnavailable = { unavailable = unavailable + role },
                    )
                }
            }
        },
        actions = {
            GamingPageActionBand(
                primaryAction = GamingPrimaryAction(
                    verb = when {
                        busy -> "Working…"
                        refreshingControls -> "Checking game status…"
                        runningStatusError != null -> "Game status unavailable"
                        alreadyRunning -> "Running"
                        launchStatusChecks > 0 -> "Starting…"
                        else -> primary.label
                    },
                    detailText = primary.reason.orEmpty(),
                    pressable = playAvailable,
                ),
                favourite = game?.favourite == true,
                buttons = pageButtons(hasEditMetadata = false, hasRunWith = primary.canChooseLaunch),
                selectedButton = null,
                useComposeFocus = true,
                strip = listOfNotNull(primary.runnerName?.let { StripFact("Runs with", it) }),
                portrait = LocalShellWindow.current.portrait,
                secondaryEnabled = !busy,
                primaryModifier = Modifier.focusRequester(playFocus).onFocusChanged { playFocused = it.isFocused },
                runWithModifier = Modifier.focusRequester(runWithFocus)
                    .onGloballyPositioned { runWithCoordinates = it },
                optionsModifier = Modifier.focusRequester(optionsFocus)
                    .onGloballyPositioned { optionsCoordinates = it },
                onPlayPlaced = { playCoordinates = it },
                onPress = { pageActions?.press(it) },
            )
            val playState = play
            when (playState) {
                null -> LoadingStatus("Reading launch options…")
                is Answer.Ok -> Unit
                else -> AnswerMessage(playState)
            }
            runningStatusError?.let {
                Text("Could not check whether the game is running.")
                AnswerMessage(it)
            }
            if (primary.retryable || runningStatusError != null) {
                TextButton(enabled = !busy && !refreshingControls, onClick = ::retryGameControls) {
                    Text("Retry game controls")
                }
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
        },
        afterActions = {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (runningQuittable == true) Button(enabled = !busy && !refreshingControls && runningStatusError == null, onClick = quit@{
                        if (busy || refreshingControls || runningStatusError != null || runningQuittable != true) return@quit
                        busy = true
                        gameActionResult = null
                        scope.launch {
                            try {
                                val stopped = connection.call { quitGame(id).asAnswer() }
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

            }
        },
    ) {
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
                val localFolders = game.localFolders.orEmpty().distinctBy { it.path }
                when (detailTab) {
                    PageTab.OVERVIEW -> {
                        val systemsAndRunners = (game.platforms + game.runners).distinct()
                        if (systemsAndRunners.isNotEmpty()) item {
                            GamingFactRow("Platforms and runners", systemsAndRunners.joinToString(" · "))
                        }
                        val overview = gamingOverviewFacts(
                            game.description.catalogText(),
                            installed = if (primary.action == GameAction.INSTALL) false else null,
                        )
                        for (fact in overview) item(key = "overview:${fact.title}") {
                            val value = fact.value
                            if (value != null) GamingFactRow(fact.title, value)
                            else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                GamingRowTitle(fact.title)
                                fact.subtitle?.let { description ->
                                    SelectionContainer { GamingRowSubtitle(description, maxLines = Int.MAX_VALUE) }
                                }
                            }
                        }
                        if (systemsAndRunners.isEmpty() && overview.isEmpty()) {
                            item(key = "empty:${detailTab.name}") { GamingEmptyPageTab(detailTab) }
                        }
                    }
                    PageTab.VERSIONS -> {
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
                                                folderVocabulary = connection.call { getFolderVocabulary() }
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
                                                                        val changed = connection.call { linkVariantToVersion(id, folder.path, version) }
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
                                                val outcome = connection.call { openUrl("https://f95zone.to/threads/$thread/") }
                                                if (outcome !is Answer.Ok) updateLinkError = outcome
                                            } finally { updateLinkBusy = false }
                                        }
                                    }) { Text("Open F95Zone thread") }
                                }
                            }
                        }
                        if (game.versions.isEmpty() && localFolders.isEmpty() && game.availableUpdates.isEmpty()) {
                            item(key = "empty:${detailTab.name}") { GamingEmptyPageTab(detailTab) }
                        }
                    }
                    PageTab.ACTIVITY -> {
                        item { Text(playHistorySummary(game.playcount.toLong(), game.playtimeHours)) }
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
                        item {
                            TextButton(onClick = { onFindBackups(game.title, game.saveKeys.orEmpty().toSet()) }) {
                                Text("Find save backups")
                            }
                        }
                    }
                    PageTab.EXTRAS -> {
                        item {
                            TextButton(onClick = { showingScreenshots = true }) { Text("Screenshots…") }
                            TextButton(onClick = { editingCollections = true }) { Text("Edit collections…") }
                        }
                    }
                    PageTab.DETAILS -> {
                        val metadata = gamingMetadataFacts(
                            developer = game.developer.catalogText(),
                            publisher = game.publisher.catalogText(),
                            released = game.year?.toString(),
                            genre = game.genre.catalogText(),
                            rating = game.rating.catalogText(),
                        )
                        if (metadata.isNotEmpty()) item {
                            val valueWidth = rememberGamingValueColumnWidth(metadata.map { it.second })
                            CompositionLocalProvider(LocalValueColumnWidth provides valueWidth) {
                                Column {
                                    for ((label, value) in metadata) {
                                        GamingFactRow(label, value)
                                    }
                                }
                            }
                        }
                        item {
                            TextButton(enabled = !busy, onClick = {
                                renameResult = null
                                renameDraft = game.title
                            }) { Text("Rename game…") }
                        }
                        item(key = "game-notes") {
                            Column {
                                if (editingNotes) {
                                    GamingInPlaceTextField(
                                        initial = notesDraft ?: game.notes,
                                        hint = "Notes on this computer",
                                        title = "Game notes",
                                        multiline = true,
                                        onDone = { text ->
                                            editingNotes = false
                                            if (text == game.notes) {
                                                notesDraft = null
                                            } else {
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
                                                    } finally { savingNotes = false }
                                                }
                                            }
                                        },
                                    )
                                    Text("Press Esc or move focus to save.", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    (notesDraft ?: game.notes).takeIf(String::isNotBlank)?.let { Text(it) }
                                    notesResult?.let { AnswerMessage(it) }
                                    TextButton(enabled = !busy && !savingNotes, onClick = {
                                        notesResult = null
                                        editingNotes = true
                                    }) {
                                        Text(if (savingNotes) "Saving…" else "Edit notes on this computer")
                                    }
                                }
                            }
                        }
                    }
                    PageTab.THREAD -> {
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
                                            val answer = connection.call { openUrl(url) }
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
        }
    }
    LaunchedEffect(id) { requestFocusWhenAttached(backFocus, "Game page Back") }
    launchFailure?.let { message ->
        val dismiss = {
            launchFailure = null
            menuReturnFocus = playFocus
        }
        val window = LocalShellWindow.current
        val actions = buildList {
            if (!busy && !refreshingControls && (primary.retryable || runningStatusError != null)) {
                add("Retry game controls" to {
                    dismiss()
                    retryGameControls()
                })
            }
        }
        GamingLaunchFailure(message, actions = actions, onDismiss = dismiss) { handlePad, content ->
            Dialog(onDismissRequest = dismiss) {
                GamingMenuPanel(
                    modifier = Modifier.width(window.panelWidth(400.dp)),
                    focusLabel = "Launch failure",
                    onPad = handlePad,
                ) { content() }
            }
        }
    }
    if (showChoices) {
        PythiaRunWithMenu(
            anchor = runWithCoordinates.visibleMenuAnchor(),
            choices = choices,
            result = launchChoiceResult,
            busy = busy,
            retry = ::refreshLaunchChoices,
            save = ::saveLaunchChoice,
            onDismiss = {
                showChoices = false
                menuReturnFocus = runWithFocus
            },
        )
    }
    if (gameOptionsOpen) {
        val game = (detail as? TypedAnswer.Ok)?.value?.fields
        val dismiss = {
            gameOptionsOpen = false
            if (returnToOptionsButton) menuReturnFocus = optionsFocus
        }
        if (game == null) {
            LaunchedEffect(Unit) { dismiss() }
        } else {
            val actions = listOf(
                ActionRow("Open in game manager…") {
                    dismiss()
                    choosingManager = true
                },
                ActionRow("Engine compatibility…") {
                    dismiss()
                    showingCompatibility = true
                },
                ActionRow("Remove from library…", danger = true) {
                    dismiss()
                    removeError = null
                    removeTitle = game.title
                },
            )
            val anchor = optionsCoordinates.visibleMenuAnchor()
            val window = LocalShellWindow.current
            if (anchor != null) {
                PythiaMenuPopup(onDismiss = dismiss, anchor = anchor) {
                    GamingActionSheet(
                        title = "Game options",
                        actions = actions,
                        onDismiss = dismiss,
                        modifier = Modifier.width(window.panelWidth(GamingAnchoredMenuSize.width))
                            .heightIn(max = GamingAnchoredMenuSize.maxHeight(window.pressTarget, MenuTokens.RowSpacing)),
                    )
                }
            } else {
                Dialog(onDismissRequest = dismiss) {
                    GamingActionSheet(
                        title = "Game options",
                        actions = actions,
                        onDismiss = dismiss,
                        modifier = Modifier.width(window.panelWidth(480.dp)),
                    )
                }
            }
        }
    }
    removeTitle?.let { title ->
        val dismiss = { if (!removing) removeTitle = null }
        val window = LocalShellWindow.current
        GamingConfirmation(
            question = "Remove “$title” from the library?",
            action = "Remove",
            detail = "This removes this computer’s library record. Game files are kept.",
            onCancel = dismiss,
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
        ) { handlePad, content ->
            Dialog(onDismissRequest = dismiss) {
                GamingMenuPanel(
                    modifier = Modifier.width(window.panelWidth(400.dp)),
                    focusLabel = "Confirm",
                    onPad = handlePad,
                ) { content() }
            }
        }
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
}

@Composable
private fun GameScreenshotsDialog(connection: PythiaConnection, gameId: String, onClose: () -> Unit) {
    var gallery by remember(connection, gameId) { mutableStateOf<Answer?>(null) }
    var retry by remember(connection, gameId) { mutableIntStateOf(0) }
    var position by remember(connection, gameId) { mutableIntStateOf(0) }
    var requestedUri by remember(connection, gameId) { mutableStateOf<String?>(null) }
    fun screenshotRows(answer: Answer?) = answer.rows("screenshots").filter { it["index"]?.text()?.toLongOrNull() != null }
    LaunchedEffect(connection, gameId, retry) {
        val loaded = connection.call { getGameArtList(gameId).asAnswer() }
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
                            connection, gameId, role = "screenshot:$index", imageLabel = label,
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
private fun FoldersPage(connection: PythiaConnection, onActivity: () -> Unit) {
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
private fun ActivityPage(connection: PythiaConnection, onViewUpdates: () -> Unit) {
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
