package dev.mytop.pythia.ui

import dev.droidtop.library.theme.EsDeThemeElement
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.ActionRow
import dev.droidtop.shell.gamepad.GamingLibraryJumpMenu
import dev.droidtop.shell.gamepad.GamingLibraryOptionsBody
import dev.droidtop.shell.gamepad.gamingLibraryLetterTargets
import dev.droidtop.shell.gamepad.gamingLibraryQueryActions
import dev.droidtop.shell.gamepad.GamingMenuPanel
import dev.droidtop.shell.gamepad.input.onPad
import dev.droidtop.shell.gamepad.requestFocusWhenAttached
import dev.droidtop.shell.gamepad.pc.GamingLibraryDisplayOption
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.mytop.pythia.ui.backend.Card
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*

@Composable
internal fun PythiaListOptions(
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

internal fun libraryFilterOptions(values: List<String>): List<String> =
    values.filter(String::isNotBlank).distinct().sortedWith(compareBy { it.lowercase() })

@Composable
internal fun LibraryCapsule(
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

internal data class ThemedGameListSnapshot(
    val element: EsDeThemeElement?,
    val games: List<Card>,
    val focusedGame: String?,
    val focusRevision: Int,
)
