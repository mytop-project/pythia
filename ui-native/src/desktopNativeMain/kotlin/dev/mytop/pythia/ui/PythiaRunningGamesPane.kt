package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.GamingRunningAppRow
import dev.droidtop.shell.gamepad.GamingRunningAppsPane
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.QuickGlyph
import dev.droidtop.shell.gamepad.QuickGlyphIcon
import dev.droidtop.shell.gamepad.ShellChip
import dev.mytop.pythia.ui.backend.Card
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal data class PythiaRunningGamesSnapshot(
    val games: Map<String, Boolean> = emptyMap(),
    val loaded: Boolean = false,
    val error: Answer? = null,
) {
    val current: Boolean get() = loaded && error == null
}

internal data class PythiaQuitResult(val gameId: String, val answer: Answer, val closed: Boolean = false)

internal class PythiaRunningGameActions(
    private val connection: PythiaConnection,
    private val scope: CoroutineScope,
    private val refreshRunningGames: () -> Unit,
) {
    var stopping by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<PythiaQuitResult?>(null)
        private set

    fun reconcile(snapshot: PythiaRunningGamesSnapshot) {
        val previous = result ?: return
        if (!snapshot.current || previous.answer !is Answer.Ok) return
        val running = previous.gameId in snapshot.games
        if (!running && !previous.closed) {
            result = previous.copy(closed = true)
        } else if (running && previous.closed) {
            result = null
        }
    }

    fun stop(gameId: String, onAccepted: (String) -> Unit) {
        scope.launch {
            if (requestStop(gameId) is Answer.Ok) onAccepted(gameId)
        }
    }

    suspend fun requestStop(gameId: String): Answer? {
        if (stopping != null) return null
        stopping = gameId
        result = null
        return try {
            connection.call { quitGame(gameId).asAnswer() }.also {
                result = PythiaQuitResult(gameId, it)
                refreshRunningGames()
            }
        } finally {
            stopping = null
        }
    }
}

@Composable
internal fun PythiaRunningGamesPane(
    connection: PythiaConnection,
    runningCards: List<Card>,
    snapshot: PythiaRunningGamesSnapshot,
    actions: PythiaRunningGameActions,
    keyboardSmoke: GamingSmoke?,
    onRetry: () -> Unit,
    onQuitAccepted: (String) -> Unit,
    onOpen: (Card) -> Unit,
) {
    var confirmQuitId by remember { mutableStateOf<String?>(null) }
    val cardsById = remember(runningCards) { runningCards.associateBy(Card::id) }
    val runningGames = snapshot.games
    GamingRunningAppsPane(
        empty = snapshot.current && runningGames.isEmpty(),
        loadingLabel = "Reading running games…".takeIf { !snapshot.loaded && snapshot.error == null },
    ) {
        snapshot.error?.let {
            AnswerMessage(it)
            ShellChip("Retry running games", onClick = onRetry)
        }
        for ((gameId, quittable) in runningGames) key(gameId) {
            val game = cardsById[gameId]
            if (keyboardSmoke != null && snapshot.current) LaunchedEffect(gameId) {
                uiLog("ui: Quick Menu running game id=$gameId")
                keyboardSmoke.report(GamingSmokeStep.RUNNING_GAME)
            }
            GamingRunningAppRow(
                title = game?.title ?: "Game missing from library",
                subtitle = when {
                    !snapshot.current -> "Running status unavailable"
                    quittable -> "Running"
                    else -> "Quit from the game or its launcher"
                },
                leading = {
                    val artwork = Modifier.padding(start = 12.dp).size(36.dp)
                    if (game != null && "cover" in game.art) GameCover(connection, gameId, thumbnail = true, imageModifier = artwork)
                    else QuickGlyphIcon(QuickGlyph.GAMEPAD, MenuTokens.OnSurfaceMuted, artwork)
                },
                modifier = Modifier.onFocusChanged { focus ->
                    if (focus.isFocused && keyboardSmoke != null) {
                        uiLog("ui: Quick Menu focused running game id=$gameId")
                    }
                },
                onOpen = if (game == null || !snapshot.current) null else ({ onOpen(game) }),
                openLabel = "Open running-game controls",
                closeLabel = if (actions.stopping == gameId) "Closing…" else "Quit",
                closeEnabled = snapshot.current && actions.stopping == null,
                onClose = if (quittable) ({ confirmQuitId = gameId }) else null,
            )
        }
        actions.result?.let { result ->
            AnswerMessage(result.answer, if (result.closed) "Game closed." else "Quit requested.")
        }
    }
    confirmQuitId?.let { gameId ->
        if (snapshot.current && runningGames[gameId] == true) {
            PythiaQuitGameDialog(
                title = cardsById[gameId]?.title,
                onCancel = { confirmQuitId = null },
                onConfirm = {
                    confirmQuitId = null
                    actions.stop(gameId, onQuitAccepted)
                },
                onReady = if (keyboardSmoke == null) null else ({
                    uiLog("ui: Quick Menu quit confirmation id=$gameId")
                }),
            )
        } else {
            LaunchedEffect(gameId) { confirmQuitId = null }
        }
    }
}
