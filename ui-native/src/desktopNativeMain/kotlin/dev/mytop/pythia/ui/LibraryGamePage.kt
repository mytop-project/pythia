package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.theme.menuMoveSound
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GameAction
import dev.droidtop.shell.gamepad.GamingLaunchFailure
import dev.droidtop.shell.gamepad.ActionRow
import dev.droidtop.shell.gamepad.ActionTextRow
import dev.droidtop.shell.gamepad.GamingActionSheetItems
import dev.droidtop.shell.gamepad.GamingInPlaceTextField
import dev.droidtop.shell.gamepad.GamingSheetActionRow
import dev.droidtop.shell.gamepad.gamingFavouriteActionLabel
import dev.droidtop.shell.gamepad.GamingActionSheet
import dev.droidtop.shell.gamepad.AnchorRect
import dev.droidtop.shell.gamepad.GamingGameActionMenu
import dev.droidtop.shell.gamepad.GamingMenuPanel
import dev.droidtop.shell.gamepad.gamingMenuMove
import dev.droidtop.shell.gamepad.input.onPad
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.gamingMetadataFacts
import dev.droidtop.library.settings.GamingQuitPrompt
import dev.droidtop.shell.gamepad.GamingLaunchPresentation
import dev.droidtop.shell.gamepad.GamingLaunchFeedbackState
import dev.droidtop.shell.gamepad.gamingThemeGround
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadPress
import dev.droidtop.shell.gamepad.requestFocusWhenAttached
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.pc.GamingPrimaryAction
import dev.droidtop.shell.gamepad.QuickGlyph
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
import dev.droidtop.shell.gamepad.pc.PageTab
import dev.droidtop.shell.gamepad.pc.rememberGamingPageTabsState
import dev.droidtop.shell.gamepad.pc.StripFact
import dev.mytop.pythia.ui.backend.GetGameDetailResult
import dev.mytop.pythia.ui.backend.GetLaunchChoicesResult
import dev.mytop.pythia.ui.backend.GetPlayStateResult
import dev.mytop.pythia.ui.backend.GameFields
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import kotlin.math.roundToInt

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

private data class PendingGameLaunch(val answer: Answer.Ok, val via: String, val feedbackAttempt: Int, val afterEvent: Long)

private fun Answer.withLaunchActivityWarning(message: String): String =
    listOfNotNull(message, (this as? Answer.Ok)?.fields?.get("activity_warning")?.text()).joinToString(" ")


internal val wideGameArtworkRoles = listOf("background", "banner")

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun GamePage(
    connection: PythiaConnection,
    id: String,
    artworkRoles: List<String>,
    shellMenuOpen: Boolean,
    restoreAfterMenu: Boolean,
    onMenuFocusRestored: () -> Unit,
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
        // Routine gamesChanged events must not repeatedly disable an already confirmed game page.
        // Explicit retry and unavailable state still block controls; the backend admits every launch anew.
        refreshingControls = blocksGameControlsDuringRefresh(
            refreshingControls, detail, play, runningStatusError != null,
        )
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
    fun openSteamVersionUpdate(update: SteamUpdate) {
        if (updateLinkBusy) return
        updateLinkBusy = true
        updateLinkError = null
        scope.launch {
            try {
                updateLinkError = connection.call { applyUpdate(update.gameId, update.version.orEmpty(), "steam", update.appid) }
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
    val launchOverlayOpen = launchFeedback.current != null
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
        // The primary button stays focusable while the game runs, so focus rests on it and opens the running-game controls.
        primaryAvailable = playAvailable || alreadyRunning,
        runWithAvailable = primary.canChooseLaunch,
        preferPrimary = readyToFocusPlay || alreadyRunning,
        restoreAllowed = !shellMenuOpen && !menuOrDialogOpen && !launchOverlayOpen && !busy && !refreshingControls,
    )
    // The launch left the button disabled while it started; once the backend confirms the game, focus returns to it.
    LaunchedEffect(confirmedLaunch) {
        if (confirmedLaunch != null) pageFocus.restoreTo(PageButton.PRIMARY)
    }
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
        if (!gameOptionsMayOpen(detail is TypedAnswer.Ok, busy, alreadyRunning)) return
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
        LaunchedEffect(id, readyToFocusPlay, pageFocus.primaryFocused, menuOrDialogOpen) {
            if (readyToFocusPlay && pageFocus.primaryFocused && !menuOrDialogOpen) {
                uiLog("ui: focused game detail Play id=$id")
            }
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
    // Keep a restored descendant (including the selected tab). When the shell restored only
    // its own controls, ask the shared page to reveal and focus Play or its Options fallback.
    var detailHasFocus by remember(id) { mutableStateOf(false) }
    val shortcutsEnabled = !shellMenuOpen && !menuOrDialogOpen && !launchOverlayOpen && !editingText
    if (keyboardSmoke != null) {
        // A backend receipt and focus behind the launch feedback are not input readiness. Wait until the
        // actual page has focus and a frame has applied the overlay dismissal before driving its shortcut.
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        val runningOptionsReady = alreadyRunning && shortcutsEnabled && detailHasFocus && pageFocus.primaryFocused &&
            windowFocused && gameOptionsMayOpen(detail is TypedAnswer.Ok, busy, alreadyRunning)
        LaunchedEffect(id, runningOptionsReady) {
            if (runningOptionsReady) {
                withFrameNanos { }
                uiLog("ui: running game detail input ready id=$id")
            }
        }
    }
    val returning = restoreAfterMenu && shortcutsEnabled && !busy && !refreshingControls
    LaunchedEffect(id, returning, detailHasFocus, pageActions != null) {
        if (!returning) return@LaunchedEffect
        if (!detailHasFocus) {
            if (keyboardSmoke != null) uiLog("ui: restoring detail action after shell menu id=$id")
            pageFocus.restoreTo(PageButton.PRIMARY)
        } else {
            onMenuFocusRestored()
            if (keyboardSmoke != null && pageActions != null) {
                uiLog("ui: detail descendant focused id=$id primary=${pageFocus.primaryFocused} tab=${detailTab.name}")
                uiLog("ui: dismissed shell menu on game detail id=$id")
            }
        }
    }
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
            // A running game keeps its button focusable (pressing it does nothing; launchGame ignores a running game).
            pressable = playAvailable || alreadyRunning,
            look = dev.droidtop.library.settings.JobLook.CHECKING.takeIf { launchPending },
        ),
        favourite = game?.favourite == true,
        hasRunWith = primary.canChooseLaunch,
        strip = listOfNotNull(primary.runnerName?.let { StripFact("Runs with", it) }),
        actions = pageActions,
        shortcutsEnabled = shortcutsEnabled,
        backLabel = backLabel,
        onBack = onBack,
        onSelectTab = ::selectTab,
        onOptionsShortcut = { openGameOptions() },
        publishHints = publishHints,
        modifier = Modifier.gamingThemeGround().onFocusChanged { detailHasFocus = it.hasFocus }.focusGroup(),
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
                val localSteam = game.steamPendingUpdate?.let { pending ->
                    steamUpdateCandidates(listOf(SteamUpdateEvidence(game.id, game.title, game.installed, pending.appid, pending.version))).singleOrNull()
                }
                val updates = game.availableUpdates.groupBy { update ->
                    versionOfferIdentity(
                        update["source"]?.text(),
                        update["appid"]?.text()?.takeIf(String::isNotBlank) ?: update["thread_id"]?.text(),
                        update["version"]?.text(),
                        update["for"]?.text(),
                    )
                }.values.map { copies ->
                    // A remote/stale duplicate must not replace the authoritative local native offer.
                    copies.firstOrNull { row ->
                        localSteam?.matchesOffer(row["source"]?.text(), row["appid"]?.text(),
                            row["version"]?.text()?.takeIf(String::isNotBlank), row["evidence"]?.text()) == true
                    } ?: copies.first()
                }.map { update ->
                    val version = update["version"]?.text()?.takeIf(String::isNotBlank)
                    val source = update["source"]?.text()?.takeIf(String::isNotBlank)
                    val folder = update["for"]?.text()?.takeIf(String::isNotBlank)
                    val f95Update = source == "f95checker"
                    val linkedThreads = if (folder == null) game.stores else game.localStoreFolders.orEmpty()[folder].orEmpty()
                    val thread = if (f95Update) {
                        (update["thread_id"]?.text()?.takeIf(String::isNotBlank)
                            ?: linkedThreads.filter { it.platform == "f95" }.map { it.id }.distinct().singleOrNull())
                            ?.toLongOrNull()?.takeIf { it > 0 }
                    } else null
                    val steam = localSteam?.takeIf {
                        it.matchesOffer(source, update["appid"]?.text(), version, update["evidence"]?.text())
                    }
                    gamingVersionUpdateFact(
                        version = version,
                        source = when (source) {
                            "f95checker" -> "F95Zone"
                            "steam" -> "Steam"
                            else -> source
                        },
                        folder = folder,
                        actionLabel = when {
                            steam != null -> "Open in Steam"
                            thread != null -> "Open F95Zone thread"
                            else -> null
                        },
                        onOpen = when {
                            updateLinkBusy -> null
                            steam != null -> ({ openSteamVersionUpdate(steam) })
                            thread != null -> ({ openVersionUpdate(thread) })
                            else -> null
                        },
                    ).copy(stableId = versionOfferIdentity(source, update["appid"]?.text()?.takeIf(String::isNotBlank) ?: update["thread_id"]?.text() ?: thread?.toString(),
                        version, folder))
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
                    updateStatus = { updateLinkError?.let { AnswerMessage(it, "Handed off to Steam. Pythia has not started or verified a download.") } },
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
            add(ActionRow("Game options", "This game's own menu", onSelect = if (!busy) ({
                runningControlsOpen = false
                gameOptionsOpen = true
            }) else null))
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
