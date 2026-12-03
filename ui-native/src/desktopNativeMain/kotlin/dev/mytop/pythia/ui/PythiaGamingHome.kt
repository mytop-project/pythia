package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingLoadingStatus as LoadingStatus
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.HelpRowOwner
import dev.droidtop.shell.gamepad.LocalHelpRowOwner
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.ShellWindow
import dev.droidtop.shell.gamepad.requestFocusWhenAttached
import dev.droidtop.shell.gamepad.OwnShoulders
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.input.onPad
import dev.droidtop.shell.gamepad.pc.CardSize
import dev.droidtop.shell.gamepad.pc.GamingHomeBand
import dev.droidtop.shell.gamepad.pc.GamingHomeShelf
import dev.droidtop.shell.gamepad.pc.GamingHomeStrip
import dev.droidtop.shell.gamepad.pc.GamingHomeStripCursor
import dev.droidtop.shell.gamepad.pc.GamingHomeStripCard
import dev.droidtop.shell.gamepad.pc.GamingHomeStripTab
import dev.droidtop.shell.gamepad.pc.HomeTabKind
import dev.droidtop.shell.gamepad.pc.HOME_NEWS_CAP
import dev.droidtop.shell.gamepad.pc.capHomeNews
import dev.droidtop.shell.gamepad.pc.orderHomeNews
import dev.droidtop.shell.gamepad.pc.HomeColumn
import dev.droidtop.shell.gamepad.pc.recentHomeAdditions
import dev.droidtop.shell.gamepad.pc.homeActivityTabs
import dev.droidtop.shell.gamepad.keepInView
import dev.droidtop.shell.gamepad.pc.recentGamesShelf
import dev.droidtop.shell.gamepad.pc.randomHomeGame
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.pc.mostPlayedHomeShelf
import dev.droidtop.shell.gamepad.pc.GamingHomeDestinations
import dev.droidtop.shell.gamepad.pc.GamingShelves
import dev.droidtop.shell.gamepad.pc.gamingHomeAdditionCard
import dev.droidtop.shell.gamepad.pc.gamingHomeMoreCard
import dev.droidtop.shell.gamepad.pc.handleGamingLibraryEntryAction
import dev.droidtop.shell.gamepad.pc.homeMovesToStrip
import dev.droidtop.shell.gamepad.pc.homeShelfFromStrip
import dev.droidtop.shell.gamepad.pc.rankMostPlayed
import dev.droidtop.shell.gamepad.pc.rankRecentGames
import dev.droidtop.shell.gamepad.pc.ShelfItemFocus
import dev.droidtop.shell.gamepad.pc.shelfFocusAfter
import dev.mytop.pythia.ui.backend.Card
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.droidtop.shell.gamepad.pc.gamingHeroCaption
import kotlin.math.roundToLong
import kotlin.time.Clock
import kotlin.time.Instant

private typealias PythiaShelf = GamingHomeShelf<Card>

internal class PythiaHomeShelfState {
    val column = LazyListState()
    val strip = LazyListState()
    val activityCursor = GamingHomeStripCursor()
    val rememberedItems = mutableStateMapOf<String, ShelfItemFocus>()
    private val rows = mutableMapOf<String, LazyListState>()

    fun row(id: String): LazyListState = rows.getOrPut(id) { LazyListState() }
}

internal enum class PythiaHomeGameAction { OPEN, PLAY, OPTIONS }

private enum class HomeDestination(val label: String) {
    LIBRARY("PC Games"),
    RANDOM_GAME("Random game"),
}

private const val RANDOM_GAME_DESTINATION = "home-destination:random-game"

@Composable
internal fun PythiaGamingHome(
    connection: PythiaConnection,
    cards: List<Card>?,
    runningIds: Set<String>,
    cardSize: CardSize,
    namesUnderImages: Boolean,
    systemNames: Map<String, String>,
    shelfState: PythiaHomeShelfState,
    canPlaceInitialFocus: Boolean,
    restoreFocus: String?,
    restoreShelfId: String?,
    onFocusRestored: () -> Unit,
    onOpenGame: (String, String, Rect?, PythiaHomeGameAction) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenSystem: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenQuickMenu: () -> Unit,
    onOpenQuickDownloads: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenJob: (String) -> Unit,
) {
    val feed by produceState<PythiaHomeFeed?>(null, cards, systemNames) {
        value = cards?.let { snapshot -> withContext(Dispatchers.Default) { homeFeed(snapshot, systemNames) } }
    }
    val column = shelfState.column
    val rememberedItems = shelfState.rememberedItems
    var focusedGame by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingMove by remember { mutableStateOf<Pair<String, String>?>(null) }
    val positions = remember { mutableMapOf<Pair<String, String>, LayoutCoordinates>() }
    val activeJobs = rememberPythiaActiveJobs(connection)
    val homeBand: @Composable () -> Unit = {
        GamingHomeBand {
            PythiaGamingStatus(activeJobs, onOpenQuickMenu, onOpenQuickDownloads, plate = MenuTokens.Surface)
        }
    }
    val home = feed
    if (home == null) {
        homeBand()
        LoadingStatus("Loading games…")
        return
    }
    val shown = home.shelves
    val tabKinds = homeActivityTabs(
        friendsAvailable = false,
        hasDownloads = activeJobs.isNotEmpty(),
        keep = shelfState.activityCursor.tab,
    )
    val tabs = remember(home.news, activeJobs, tabKinds) {
        tabKinds.map { kind ->
            when (kind) {
                HomeTabKind.WHATS_NEW -> GamingHomeStripTab(
                    kind.label(0),
                    home.news.map { it.card },
                    kind.empty,
                )
                HomeTabKind.DOWNLOADS -> GamingHomeStripTab(
                    kind.label(activeJobs.size),
                    activeJobs.mapIndexed { index, job ->
                        GamingHomeStripCard(
                            job["id"]?.text()?.takeIf(String::isNotBlank) ?: "job:$index",
                            job.pythiaJobTitle(), "Running job", progress = job.pythiaJobFraction(),
                        )
                    },
                    kind.empty,
                )
                HomeTabKind.FRIENDS -> GamingHomeStripTab(kind.label(0), emptyList(), kind.empty)
            }
        }
    }
    val stripFocus = remember { FocusRequester() }
    val destinationFocus = remember { HomeDestination.entries.map { FocusRequester() } }
    var focusedDestination by remember { mutableStateOf<HomeDestination?>(null) }
    val libraryFocused = focusedDestination != null
    val restoringRandomGame = restoreFocus != null && restoreShelfId == RANDOM_GAME_DESTINATION
    val cue = LocalPythiaThemeCue.current

    fun openDestination(destination: HomeDestination) {
        when (destination) {
            HomeDestination.LIBRARY -> onOpenLibrary()
            HomeDestination.RANDOM_GAME -> {
                val game = randomHomeGame(cards.orEmpty(), Card::id)
                if (game == null) cue(UiSound.BUMP)
                else {
                    cue(UiSound.CONFIRM)
                    onOpenGame(game.id, RANDOM_GAME_DESTINATION, null, PythiaHomeGameAction.OPEN)
                }
            }
        }
    }
    var libraryPending by remember { mutableStateOf(false) }
    var stripFocused by remember { mutableStateOf(false) }
    var stripPending by remember { mutableStateOf(false) }
    var initialFocusPlaced by remember { mutableStateOf(false) }
    val stripTab = shelfState.activityCursor.tabIndex(tabKinds)
    val stripCards = tabs[stripTab].cards
    val cardIds = remember(stripCards) { stripCards.map { it.id } }
    LaunchedEffect(stripTab, cardIds) { shelfState.activityCursor.reconcileCards(cardIds) }
    val restoreNewsId = restoreShelfId?.takeIf { it.startsWith("home-strip:") }?.removePrefix("home-strip:")
    val restoringStrip = restoreNewsId != null && restoreFocus != null
    LaunchedEffect(restoringStrip, restoreNewsId, home.news) {
        if (restoringStrip) {
            shelfState.activityCursor.selectTab(0, tabKinds)
            val newsIds = tabs.first().cards.map { it.id }
            shelfState.activityCursor.reconcileCards(newsIds)
            shelfState.activityCursor.card = newsIds.indexOf(restoreNewsId).coerceAtLeast(0)
            stripPending = true
        }
    }
    LaunchedEffect(stripPending, shown.isEmpty()) {
        if (stripPending) {
            val index = HomeColumn.strip(shown.size)
            if (column.layoutInfo.visibleItemsInfo.none { it.key == "home-strip" }) column.scrollToItem(index)
            val focused = requestFocusWhenAttached(stripFocus, "Home activity")
            stripPending = false
            if (focused && restoringStrip) onFocusRestored()
        }
    }
    LaunchedEffect(libraryPending, restoringRandomGame, shown.size) {
        if (!libraryPending && !restoringRandomGame) return@LaunchedEffect
        if (column.layoutInfo.visibleItemsInfo.none { it.key == "home-destinations" }) {
            val last = column.layoutInfo.totalItemsCount - 1
            if (last >= 0) column.scrollToItem(last)
        }
        val destination = if (restoringRandomGame) HomeDestination.RANDOM_GAME else HomeDestination.LIBRARY
        if (requestFocusWhenAttached(destinationFocus[destination.ordinal], destination.label) && restoringRandomGame) {
            onFocusRestored()
        }
        libraryPending = false
    }
    val stripIndex = shelfState.activityCursor.card.coerceIn(0, stripCards.lastIndex.coerceAtLeast(0))
    LaunchedEffect(shelfState.activityCursor.tab, stripIndex, stripCards.size) {
        if (stripCards.isNotEmpty()) shelfState.strip.keepInView(stripIndex)
    }
    fun selectStripTab(index: Int) {
        shelfState.activityCursor.selectTab(index, tabKinds)
    }
    val stepStripTab: (Int) -> Unit = { step -> shelfState.activityCursor.stepTab(step, tabKinds) }
    OwnShoulders(stepStripTab)
    fun openStripCard(index: Int) {
        val card = tabs.getOrNull(shelfState.activityCursor.tabIndex(tabKinds))?.cards?.getOrNull(index) ?: return
        if (shelfState.activityCursor.tab == HomeTabKind.DOWNLOADS) {
            val jobId = activeJobs.getOrNull(index)?.get("id")?.text()?.takeIf(String::isNotBlank)
            if (jobId != null && jobId == card.id) onOpenJob(jobId) else onOpenDownloads()
            return
        }
        val news = home.news.getOrNull(index)?.takeIf { it.card.id == card.id } ?: return
        when {
            news.showUpdates -> onOpenUpdates()
            news.gameId != null -> onOpenGame(news.gameId, "home-strip:${card.id}", null, PythiaHomeGameAction.OPEN)
            news.systemId != null -> onOpenSystem(news.systemId)
            else -> onOpenLibrary()
        }
    }
    fun rememberedIndex(row: PythiaShelf): Int? = rememberedItems[row.id]?.resolve(row.games, Card::id)
    LaunchedEffect(canPlaceInitialFocus, shown, restoreFocus) {
        if (!canPlaceInitialFocus || initialFocusPlaced) return@LaunchedEffect
        initialFocusPlaced = true
        if (restoreFocus != null || focusedGame != null || stripFocused || libraryFocused) return@LaunchedEffect
        val shelf = shown.firstOrNull()
        val card = shelf?.let { it.games.getOrNull(rememberedIndex(it) ?: 0) }
        if (shelf != null && card != null) pendingMove = shelf.id to card.id
        else stripPending = true
    }
    val focused = remember(shown, focusedGame) {
        focusedGame?.let { (shelfId, gameId) ->
            val shelf = shown.indexOfFirst { it.id == shelfId }
            val item = shown.getOrNull(shelf)?.games?.indexOfFirst { it.id == gameId } ?: -1
            if (item >= 0) shelf to item else null
        }
    }
    val (restoreShelf, restoreItem) = remember(shown, restoreFocus, restoreShelfId, restoringRandomGame) {
        if (restoreFocus == null || restoringStrip || restoringRandomGame) -1 to -1 else shelfFocusAfter(
            shown, restoreShelfId, restoreFocus, fallbackShelf = 0, fallbackItem = 0,
            shelfId = { it.id }, entries = { it.games }, gameId = Card::id,
        )
    }
    val restoreRow = shown.getOrNull(restoreShelf)
    val restoreTarget = restoreRow?.games?.getOrNull(restoreItem)?.id
    LaunchedEffect(restoreRow?.id, restoreShelf, restoreItem) {
        if (restoreRow == null || restoreItem < 0) return@LaunchedEffect
        if (column.layoutInfo.visibleItemsInfo.none { it.key == restoreRow.id }) column.scrollToItem(HomeColumn.shelf(home = true, shelf = restoreShelf))
        val rowState = shelfState.row(restoreRow.id)
        if (rowState.layoutInfo.visibleItemsInfo.none { it.key == restoreTarget }) rowState.scrollToItem(restoreItem)
    }
    LaunchedEffect(shown, pendingMove) {
        val target = pendingMove ?: return@LaunchedEffect
        val shelfIndex = shown.indexOfFirst { it.id == target.first }
        val row = shown.getOrNull(shelfIndex)
        val item = row?.games?.indexOfFirst { it.id == target.second } ?: -1
        if (row == null || item < 0) {
            pendingMove = null
            return@LaunchedEffect
        }
        if (column.layoutInfo.visibleItemsInfo.none { it.key == row.id }) column.scrollToItem(HomeColumn.shelf(home = true, shelf = shelfIndex))
        val rowState = shelfState.row(row.id)
        if (rowState.layoutInfo.visibleItemsInfo.none { it.key == target.second }) rowState.scrollToItem(item)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val host = LocalShellWindow.current
        CompositionLocalProvider(LocalShellWindow provides ShellWindow(maxWidth.value.toInt(), maxHeight.value.toInt(), padPresent = host.padPresent)) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxSize()) {
                    GamingShelves(
                        shelves = shown,
                        shelfId = { it.id },
                        shelfHeading = { it.title },
                        entries = { it.games },
                        entryId = Card::id,
                        cardSize = cardSize,
                        cursorShelf = focused?.first,
                        cursorItem = focused?.second ?: 0,
                        headingFocused = false,
                        rememberedItem = { id -> shown.firstOrNull { it.id == id }?.let(::rememberedIndex) },
                        columnState = column,
                        rowState = shelfState::row,
                        onOpenShelf = { onOpenLibrary() },
                        homeBand = homeBand,
                        homeStrip = {
                            GamingHomeStrip(
                                tabs, stripTab, stripIndex.takeIf { stripFocused }, shelfState.strip,
                                onTab = ::selectStripTab,
                                onTapCard = ::openStripCard,
                                modifier = Modifier.focusRequester(stripFocus)
                                    .onFocusChanged { stripFocused = it.isFocused }
                                    .focusable()
                                    .onPad { press ->
                                        when (press.action) {
                                            GamepadAction.LEFT, GamepadAction.RIGHT -> {
                                                val step = if (press.action == GamepadAction.LEFT) -1 else 1
                                                shelfState.activityCursor.stepCard(step, stripCards.size)
                                            }
                                            GamepadAction.A -> openStripCard(stripIndex)
                                            GamepadAction.UP, GamepadAction.DOWN -> {
                                                val next = homeShelfFromStrip(shown.size, down = press.action == GamepadAction.DOWN)
                                                val shelf = next?.let(shown::get)
                                                val card = shelf?.let { it.games.getOrNull(rememberedIndex(it) ?: 0) }
                                                if (shelf != null && card != null) pendingMove = shelf.id to card.id
                                                else if (press.action == GamepadAction.DOWN) libraryPending = true
                                                else return@onPad false
                                            }
                                            else -> return@onPad false
                                        }
                                        true
                                    },
                            )
                        },
                        emptyMessage = "Nothing on the shelves yet",
                        destinations = { modifier ->
                            LaunchedEffect(restoreFocus, shown.isEmpty()) {
                                if (restoreFocus != null && !restoringStrip && !restoringRandomGame && shown.isEmpty()) {
                                    if (requestFocusWhenAttached(destinationFocus[HomeDestination.LIBRARY.ordinal], "Home library shortcut")) onFocusRestored()
                                }
                            }
                            GamingHomeDestinations(
                                labels = HomeDestination.entries.map(HomeDestination::label),
                                selected = focusedDestination?.ordinal,
                                modifier = modifier,
                                onOpen = { openDestination(HomeDestination.entries[it]) },
                                tileModifier = { index ->
                                    val destination = HomeDestination.entries[index]
                                    Modifier.focusRequester(destinationFocus[index])
                                        .onFocusChanged {
                                            if (it.isFocused) focusedDestination = destination
                                            else if (focusedDestination == destination) focusedDestination = null
                                        }
                                        .onPad(preview = true) { press ->
                                            if (press.action == GamepadAction.LEFT || press.action == GamepadAction.RIGHT) {
                                                val next = index + if (press.action == GamepadAction.LEFT) -1 else 1
                                                destinationFocus.getOrNull(next)?.requestFocus()
                                                return@onPad true
                                            }
                                            if (press.action != GamepadAction.UP) return@onPad false
                                            val shelf = shown.lastOrNull()?.takeIf { shown.size > 1 }
                                            val card = shelf?.let { it.games.getOrNull(rememberedIndex(it) ?: 0) }
                                            if (shelf != null && card != null) pendingMove = shelf.id to card.id
                                            else stripPending = true
                                            true
                                        }
                                },
                            )
                        },
                        capsule = { shelf, item, card, selected, width, aspect, hero ->
                            val shelfId = shown[shelf].id
                            val key = shelfId to card.id
                            val open = { origin: Rect? -> onOpenGame(card.id, shelfId, origin, PythiaHomeGameAction.OPEN) }
                            DisposableEffect(key) {
                                onDispose { positions.remove(key) }
                            }
                            val focusRequester = remember(card.id) { FocusRequester() }
                            LaunchedEffect(restoreTarget, restoreShelf, shelf, card.id) {
                                if (restoreTarget == card.id && restoreShelf == shelf) {
                                    requestFocusWhenAttached(focusRequester, "Home game")
                                }
                            }
                            LaunchedEffect(pendingMove, key) {
                                if (pendingMove == key) requestFocusWhenAttached(focusRequester, "Home shelf game")
                            }
                            PythiaGameCapsule(
                                connection = connection,
                                game = card,
                                caption = if (hero) gamingHeroCaption(
                                    now = Clock.System.now().toEpochMilliseconds(),
                                    lastPlayed = card.lastPlayed?.let { Instant.fromEpochSeconds(it).toEpochMilliseconds() },
                                    playtimeSeconds = card.playtimeHours.takeIf { it.isFinite() && it > 0 }
                                        ?.let { (it * 3600).roundToLong() } ?: 0L,
                                ) else "",
                                selected = selected,
                                width = width,
                                onOpen = open,
                                onOptions = { origin -> onOpenGame(card.id, shelfId, origin, PythiaHomeGameAction.OPTIONS) },
                                onPlay = if (card.canPlayFromLibrary(runningIds)) {
                                    { origin -> onOpenGame(card.id, shelfId, origin, PythiaHomeGameAction.PLAY) }
                                } else null,
                                modifier = Modifier.onPad(preview = true) { press ->
                                    val target = when (press.action) {
                                        GamepadAction.LEFT -> shown[shelf].games.getOrNull(item - 1)?.let { shelfId to it.id }
                                        GamepadAction.RIGHT -> shown[shelf].games.getOrNull(item + 1)?.let { shelfId to it.id }
                                        GamepadAction.UP, GamepadAction.DOWN -> {
                                            if (homeMovesToStrip(shelf, down = press.action == GamepadAction.DOWN)) {
                                                stripPending = true
                                                return@onPad true
                                            }
                                            val next = shown.getOrNull(shelf + if (press.action == GamepadAction.UP) -1 else 1)
                                            if (next == null && press.action == GamepadAction.DOWN) {
                                                libraryPending = true
                                                return@onPad true
                                            }
                                            next?.let { row ->
                                                row.games.getOrNull(rememberedIndex(row) ?: 0)?.let { row.id to it.id }
                                            }
                                        }
                                        else -> null
                                    } ?: return@onPad false
                                    pendingMove = target
                                    PadModality.padDriving()
                                    true
                                }.focusRequester(focusRequester)
                                    .onGloballyPositioned { positions[key] = it }
                                    .onFocusChanged {
                                        if (it.isFocused) {
                                            focusedGame = key
                                            if (pendingMove == key) pendingMove = null
                                            rememberedItems[shelfId] = ShelfItemFocus(card.id, item)
                                            if (restoreTarget == card.id && restoreShelf == shelf) onFocusRestored()
                                        }
                                    },
                                hero = hero,
                                nameUnder = namesUnderImages,
                                aspect = aspect,
                            )
                        },
                    )
                }
                val target = focusedGame?.takeIf { focused != null && !stripFocused && !libraryFocused }
                val canPlay = focused?.let { (shelf, item) -> shown[shelf].games[item].canPlayFromLibrary(runningIds) } == true
                if (LocalHelpRowOwner.current == HelpRowOwner.SCREEN) {
                    GamingHintBar(
                        hints = buildList {
                            if (target != null || libraryFocused) add(GamepadAction.A to "Open")
                            if (target != null && canPlay) add(GamepadAction.X to "Play now")
                            if (target != null) add(GamepadAction.L2 to "Game options")
                            if (stripFocused && stripCards.isNotEmpty()) add(GamepadAction.A to "Open")
                            if (stripFocused) {
                                add(GamepadAction.L to "Previous tab")
                                add(GamepadAction.R to "Next tab")
                            }
                            if (cards != null) add(GamepadAction.Y to "Search")
                            add(GamepadAction.R2 to "Quick Menu")
                        },
                        press = { action ->
                            when (action) {
                                GamepadAction.A, GamepadAction.X, GamepadAction.L2 -> {
                                    if (libraryFocused && action == GamepadAction.A) focusedDestination?.let(::openDestination)
                                    else if (stripFocused && action == GamepadAction.A) openStripCard(stripIndex)
                                    else if (target != null) {
                                        val (shelfId, gameId) = target
                                        val origin = positions[target].visibleBoundsInRoot()
                                        handleGamingLibraryEntryAction(
                                            action,
                                            onOpen = { onOpenGame(gameId, shelfId, origin, PythiaHomeGameAction.OPEN) },
                                            onPlay = if (canPlay) ({
                                                onOpenGame(gameId, shelfId, origin, PythiaHomeGameAction.PLAY)
                                            }) else null,
                                            onOptions = { onOpenGame(gameId, shelfId, origin, PythiaHomeGameAction.OPTIONS) },
                                        )
                                    }
                                }
                                GamepadAction.L -> if (stripFocused) stepStripTab(-1)
                                GamepadAction.R -> if (stripFocused) stepStripTab(1)
                                GamepadAction.Y -> onSearch()
                                GamepadAction.R2 -> onOpenQuickMenu()
                                else -> Unit
                            }
                        },
                    )
                }
            }
        }
    }
}

private data class PythiaHomeFeed(val shelves: List<PythiaShelf>, val news: List<PythiaHomeNews>)

private data class PythiaHomeNews(
    val card: GamingHomeStripCard,
    val gameId: String? = null,
    val systemId: String? = null,
    val showUpdates: Boolean = false,
)

private fun homeFeed(cards: List<Card>, systemNames: Map<String, String>): PythiaHomeFeed {
    fun playedAt(card: Card): Long? =
        card.lastPlayed?.let { Instant.fromEpochSeconds(it).toEpochMilliseconds() }

    val now = Clock.System.now().toEpochMilliseconds()
    val recent = rankRecentGames(cards, cards, now, Card::title, lastPlayed = ::playedAt, addedAt = Card::addedAtMillis)
    val mostPlayed = rankMostPlayed(cards, Card::title, Card::lastPlayed, Card::playcount)
    val updates = cards.filter { it.hasUpdate }.map { game ->
        (playedAt(game) ?: game.addedAtMillis()) to PythiaHomeNews(
            GamingHomeStripCard("update:${game.id}", game.title, "Update available"),
            gameId = game.id,
        )
    }
    val additions = recentHomeAdditions(
        cards, now, placeOf = { it.systems.firstOrNull(String::isNotBlank) }, addedAt = Card::addedAtMillis,
    ).map { group ->
        val single = group.entries.singleOrNull()
        val place = group.place?.let { systemNames.systemDisplayName(it) } ?: "PC Games"
        val card = gamingHomeAdditionCard(
            group.place.orEmpty(), place, group.entries.size, group.newestAt, now, single?.title,
        )
        group.newestAt to PythiaHomeNews(card, gameId = single?.id, systemId = group.place)
    }
    val ordered = orderHomeNews(updates + additions)
    val news = capHomeNews(ordered) { hidden ->
        val onlyUpdates = ordered.drop(HOME_NEWS_CAP - 1).all { it.card.id.startsWith("update:") }
        PythiaHomeNews(
            gamingHomeMoreCard(hidden),
            showUpdates = onlyUpdates,
        )
    }
    return PythiaHomeFeed(listOfNotNull(recentGamesShelf(recent), mostPlayedHomeShelf(mostPlayed)), news)
}
