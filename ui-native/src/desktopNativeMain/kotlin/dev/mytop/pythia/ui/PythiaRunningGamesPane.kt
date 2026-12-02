package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import dev.droidtop.shell.gamepad.GamingRunningAppAction
import dev.droidtop.shell.gamepad.GamingRunningAppRow
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.QuickGlyph
import dev.droidtop.shell.gamepad.QuickGlyphIcon
import dev.droidtop.shell.gamepad.Space
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.onPad
import dev.mytop.pythia.ui.backend.Card
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class PythiaRunningGameActions(
    private val connection: PythiaConnection,
    private val scope: CoroutineScope,
) {
    var stopping by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<Pair<String, Answer>?>(null)
        private set

    fun stop(gameId: String, onAccepted: (String) -> Unit) {
        if (stopping != null) return
        stopping = gameId
        result = null
        scope.launch {
            try {
                val response = connection.call { quitGame(gameId).asAnswer() }
                result = gameId to response
                if (response is Answer.Ok) onAccepted(gameId)
            } finally {
                stopping = null
            }
        }
    }
}

@Composable
internal fun PythiaRunningGamesPane(
    connection: PythiaConnection,
    runningCards: List<Card>,
    runningGames: Map<String, Boolean>,
    actions: PythiaRunningGameActions,
    keyboardSmoke: GamingSmoke?,
    onQuitAccepted: (String) -> Unit,
    onOpen: (Card) -> Unit,
) {
    val cardsById = remember(runningCards) { runningCards.associateBy(Card::id) }
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Space.Sm),
    ) {
        if (runningGames.isEmpty()) Text("Nothing running")
        for ((gameId, quittable) in runningGames) key(gameId) {
            val game = cardsById[gameId]
            if (keyboardSmoke != null) LaunchedEffect(gameId) {
                uiLog("ui: Quick Menu running game id=$gameId")
                keyboardSmoke.report(GamingSmokeStep.RUNNING_GAME)
            }
            GamingRunningAppRow(
                title = game?.title ?: "Game missing from library",
                subtitle = if (quittable) "Running" else "Quit from the game or its launcher",
                leading = {
                    val artwork = Modifier.padding(start = 12.dp).size(36.dp)
                    if (game != null && "cover" in game.art) GameCover(connection, gameId, thumbnail = true, imageModifier = artwork)
                    else QuickGlyphIcon(QuickGlyph.GAMEPAD, MenuTokens.OnSurfaceMuted, artwork)
                },
                modifier = Modifier.onPad(preview = true) { press ->
                    if (press.action != GamepadAction.X || !quittable) return@onPad false
                    actions.stop(gameId, onQuitAccepted)
                    true
                }.onFocusChanged { focus ->
                    if (focus.isFocused && keyboardSmoke != null) {
                        uiLog("ui: Quick Menu focused running game id=$gameId")
                    }
                },
                onOpen = if (game == null) null else ({ onOpen(game) }),
            ) {
                if (quittable) {
                    GamingRunningAppAction(
                        if (actions.stopping == gameId) "Closing…" else "Quit",
                        enabled = actions.stopping == null,
                        onClick = { actions.stop(gameId, onQuitAccepted) },
                    )
                }
            }
        }
        actions.result?.let { (gameId, answer) ->
            AnswerMessage(answer, if (gameId in runningGames) "Quit requested." else "Game closed.")
        }
    }
}
