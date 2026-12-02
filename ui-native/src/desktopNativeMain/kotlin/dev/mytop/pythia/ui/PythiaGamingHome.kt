package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import dev.droidtop.shell.gamepad.ShellWindow
import dev.droidtop.shell.gamepad.requestFocusWhenAttached
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.input.onPad
import dev.droidtop.shell.gamepad.pc.CardSize
import dev.droidtop.shell.gamepad.pc.GamingHomeBand
import dev.droidtop.shell.gamepad.pc.GamingShelves
import dev.droidtop.shell.gamepad.pc.SHELF_LIMIT
import dev.droidtop.shell.gamepad.pc.SHELF_MOST_PLAYED
import dev.droidtop.shell.gamepad.pc.SHELF_RECENT_GAMES
import dev.droidtop.shell.gamepad.pc.rankMostPlayed
import dev.droidtop.shell.gamepad.pc.rankRecentGames
import dev.droidtop.shell.gamepad.pc.shelfFocusAfter
import dev.mytop.pythia.ui.backend.Card
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.droidtop.shell.gamepad.pc.gamingHeroCaption
import kotlin.math.roundToLong
import kotlin.time.Clock
import kotlin.time.Instant

private data class PythiaShelf(val id: String, val title: String, val games: List<Card>)

internal class PythiaHomeShelfState {
    val column = LazyListState()
    val rememberedItems = mutableStateMapOf<String, Pair<String, Int>>()
    private val rows = mutableMapOf<String, LazyListState>()

    fun row(id: String): LazyListState = rows.getOrPut(id) { LazyListState() }
}

@Composable
internal fun PythiaGamingHome(
    connection: PythiaConnection,
    cards: List<Card>?,
    cardSize: CardSize,
    namesUnderImages: Boolean,
    shelfState: PythiaHomeShelfState,
    restoreFocus: String?,
    restoreShelfId: String?,
    onFocusRestored: () -> Unit,
    onOpenGame: (String, String, Rect?, Boolean) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenQuickMenu: () -> Unit,
    onOpenActivity: () -> Unit,
) {
    val shelves by produceState<List<PythiaShelf>?>(null, cards) {
        val snapshot = cards
        value = if (snapshot == null) null else withContext(Dispatchers.Default) { homeShelves(snapshot) }
    }
    val column = shelfState.column
    val rememberedItems = shelfState.rememberedItems
    var focusedGame by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingMove by remember { mutableStateOf<Pair<String, String>?>(null) }
    val positions = remember { mutableMapOf<Pair<String, String>, LayoutCoordinates>() }
    val homeBand: @Composable () -> Unit = {
        GamingHomeBand { PythiaGamingActivity(connection, onOpenActivity) }
    }
    val shown = shelves
    if (shown == null) {
        homeBand()
        LoadingStatus("Loading games…")
        return
    }
    fun rememberedIndex(row: PythiaShelf): Int? {
        val (gameId, previousIndex) = rememberedItems[row.id] ?: return null
        val index = row.games.indexOfFirst { it.id == gameId }
        return index.takeIf { it >= 0 } ?: previousIndex.coerceIn(0, row.games.lastIndex.coerceAtLeast(0))
    }
    val focused = remember(shown, focusedGame) {
        focusedGame?.let { (shelfId, gameId) ->
            val shelf = shown.indexOfFirst { it.id == shelfId }
            val item = shown.getOrNull(shelf)?.games?.indexOfFirst { it.id == gameId } ?: -1
            if (item >= 0) shelf to item else null
        }
    }
    val (restoreShelf, restoreItem) = remember(shown, restoreFocus, restoreShelfId) {
        if (restoreFocus == null) -1 to -1 else shelfFocusAfter(
            shown, restoreShelfId, restoreFocus, fallbackShelf = 0, fallbackItem = 0,
            shelfId = PythiaShelf::id, entries = PythiaShelf::games, gameId = Card::id,
        )
    }
    val restoreRow = shown.getOrNull(restoreShelf)
    val restoreTarget = restoreRow?.games?.getOrNull(restoreItem)?.id
    LaunchedEffect(restoreRow?.id, restoreShelf, restoreItem) {
        if (restoreRow == null || restoreItem < 0) return@LaunchedEffect
        if (column.layoutInfo.visibleItemsInfo.none { it.key == restoreRow.id }) column.scrollToItem(restoreShelf)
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
        if (column.layoutInfo.visibleItemsInfo.none { it.key == row.id }) column.scrollToItem(shelfIndex)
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
                        shelfId = PythiaShelf::id,
                        shelfHeading = PythiaShelf::title,
                        entries = PythiaShelf::games,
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
                        homeStrip = null,
                        emptyMessage = "Nothing on the shelves yet",
                        destinations = { modifier ->
                            val libraryFocus = remember { FocusRequester() }
                            LaunchedEffect(restoreFocus, shown.isEmpty()) {
                                if (restoreFocus != null && shown.isEmpty()) {
                                    requestFocusWhenAttached(libraryFocus, "Home library shortcut")
                                    onFocusRestored()
                                }
                            }
                            TextButton(onClick = onOpenLibrary, modifier = modifier.focusRequester(libraryFocus)) {
                                Text("Open library")
                            }
                        },
                        capsule = { shelf, item, card, selected, width, aspect, hero ->
                            val shelfId = shown[shelf].id
                            val key = shelfId to card.id
                            val open = { origin: Rect? -> onOpenGame(card.id, shelfId, origin, false) }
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
                                onPlay = if (card.installed) {
                                    { origin -> onOpenGame(card.id, shelfId, origin, true) }
                                } else null,
                                modifier = Modifier.onPad(preview = true, mapAction = { it.gamingAction() }) { press ->
                                    val target = when (press.action) {
                                        GamepadAction.LEFT -> shown[shelf].games.getOrNull(item - 1)?.let { shelfId to it.id }
                                        GamepadAction.RIGHT -> shown[shelf].games.getOrNull(item + 1)?.let { shelfId to it.id }
                                        GamepadAction.UP, GamepadAction.DOWN -> {
                                            val next = shown.getOrNull(shelf + if (press.action == GamepadAction.UP) -1 else 1)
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
                                            rememberedItems[shelfId] = card.id to item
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
                val target = focusedGame?.takeIf { focused != null }
                val canPlay = focused?.let { (shelf, item) -> shown[shelf].games[item].installed } == true
                if (LocalHelpRowOwner.current == HelpRowOwner.SCREEN) {
                    GamingHintBar(
                        hints = buildList {
                            if (target != null) add(GamepadAction.A to "Open")
                            if (target != null && canPlay) add(GamepadAction.X to "Play now")
                            add(GamepadAction.R2 to "Quick Menu")
                        },
                        press = { action ->
                            when (action) {
                                GamepadAction.A, GamepadAction.X -> if (target != null && (action == GamepadAction.A || canPlay)) {
                                    val (shelfId, gameId) = target
                                    onOpenGame(gameId, shelfId, positions[target].visibleBoundsInRoot(), action == GamepadAction.X)
                                }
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

private fun homeShelves(cards: List<Card>): List<PythiaShelf> {
    val recent = rankRecentGames(
        cards, cards, Clock.System.now().toEpochMilliseconds(), Card::title,
        lastPlayed = { it.lastPlayed?.let { time -> Instant.fromEpochSeconds(time).toEpochMilliseconds() } },
        addedAt = { it.added?.let { date -> runCatching { Instant.parse(date).toEpochMilliseconds() }.getOrNull() } },
    )
    val mostPlayed = rankMostPlayed(cards, Card::title, Card::lastPlayed, Card::playcount)
    return buildList {
        if (recent.isNotEmpty()) add(PythiaShelf(SHELF_RECENT_GAMES, "Recent games", recent.take(SHELF_LIMIT)))
        if (mostPlayed.size >= 2) add(PythiaShelf(SHELF_MOST_PLAYED, "Most played", mostPlayed.take(SHELF_LIMIT)))
    }
}
