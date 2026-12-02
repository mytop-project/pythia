package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GameAction
import dev.mytop.gaming.GameLauncher
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

internal class PythiaGameLauncher(private val connection: PythiaConnection) : GameLauncher<String, Answer> {
    override suspend fun launch(game: String): Answer = connection.call { playGame(game) }
}

/** Runs the desktop launch adapter against the CI fixture without opening a window. */
internal fun probeLaunch(gameId: String): Int = runBlocking {
    val connection = PythiaConnection(this)
    try {
        withTimeout(30_000) {
            connection.start()
            val ready = connection.state.first { it is PythiaState.Ready && it.games is TypedAnswer.Ok } as PythiaState.Ready
            val games = ready.games as? TypedAnswer.Ok
            check(games?.value?.games?.any { it.id == gameId } == true) { "Launch fixture is missing from the library." }
            val play = primaryAction(connection.call { getPlayState(gameId) })
            check(play.enabled && play.action == GameAction.PLAY) { "Launch fixture cannot play: ${play.reason}" }

            try {
                val answer = PythiaGameLauncher(connection).launch(gameId)
                check(answer is Answer.Ok) { "Pythia refused the fixture launch: $answer" }
                val running = connection.runningGames()
                check(running is TypedAnswer.Ok && running.value.games.any { it.gameId == gameId }) {
                    "Pythia did not report the fixture running."
                }
            } finally {
                val quit = connection.call { quitGame(gameId) }
                check(quit is Answer.Ok) { "Pythia could not stop the fixture: $quit" }
            }
            while (true) {
                val running = connection.runningGames()
                check(running is TypedAnswer.Ok) { "Pythia could not read the running games: $running" }
                if (running.value.games.none { it.gameId == gameId }) break
                delay(100)
            }
        }
        println("probe-launch: the desktop launch adapter started the fixture and read its running state")
        0
    } finally {
        coroutineContext.cancelChildren()
    }
}
