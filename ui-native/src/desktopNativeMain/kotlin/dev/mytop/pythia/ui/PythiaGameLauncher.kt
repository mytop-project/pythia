package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GameAction
import dev.mytop.gaming.GameLauncher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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

            suspend fun fixtureRunning(): Boolean {
                val running = connection.runningGames()
                check(running is TypedAnswer.Ok) { "Pythia could not read the running games: $running" }
                return running.value.games.any { it.gameId == gameId }
            }

            check(!fixtureRunning()) { "The launch fixture was already running before the probe." }
            val answer = PythiaGameLauncher(connection).launch(gameId)
            check(answer is Answer.Ok) { "Pythia refused the fixture launch: $answer" }
            var failure: Throwable? = null
            try {
                withTimeout(10_000) {
                    while (!fixtureRunning()) delay(100)
                }
            } catch (error: Throwable) {
                failure = error
                throw error
            } finally {
                try {
                    withContext(NonCancellable) {
                        withTimeout(5_000) {
                            val quit = connection.call { quitGame(gameId) }
                            check(quit is Answer.Ok) { "Pythia could not stop the fixture: $quit" }
                        }
                    }
                } catch (cleanup: Exception) {
                    val launchFailure = failure
                    if (launchFailure == null) throw cleanup
                    launchFailure.addSuppressed(cleanup)
                }
            }
            while (fixtureRunning()) delay(100)
        }
        println("probe-launch: the desktop launch adapter started the fixture and read its running state")
        0
    } finally {
        coroutineContext.cancelChildren()
    }
}
