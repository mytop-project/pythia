package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GameAction
import dev.mytop.gaming.GameLauncher
import dev.mytop.pythia.ui.backend.PlayGameResult
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal data class PythiaLaunchRequest(
    val gameId: String,
    val action: GameAction,
    val via: String?,
    val appId: String?,
)

internal class PythiaGameLauncher(private val connection: PythiaConnection) :
    GameLauncher<PythiaLaunchRequest, TypedAnswer<PlayGameResult>> {
    override suspend fun launch(game: PythiaLaunchRequest): TypedAnswer<PlayGameResult> =
        connection.launchGame(game.gameId, game.action.name.lowercase(), game.via, game.appId)
}

/** Checks the desktop launch adapter against a folder fixture or an explicitly requested Steam game. */
internal fun probeLaunch(gameId: String, steam: Boolean, waitForSteamExit: Boolean): Int = runBlocking {
    val connection = PythiaConnection(this)
    try {
        val expectedLauncher = if (steam) "steam" else "folder"
        val timeout = when {
            waitForSteamExit -> 390_000L
            steam -> 90_000L
            else -> 30_000L
        }
        val launchedAppId = withTimeout(timeout) {
            connection.start()
            val ready = connection.state.first { it is PythiaState.Ready && it.games is TypedAnswer.Ok } as PythiaState.Ready
            val games = ready.games as? TypedAnswer.Ok
            check(games?.value?.games?.any { it.id == gameId } == true) { "Game $gameId is missing from the library." }
            val playState = connection.playState(gameId)
            val play = primaryAction(playState)
            check(play.enabled && play.action == GameAction.PLAY) { "Game $gameId cannot play: ${play.reason}" }
            val primary = (playState as? TypedAnswer.Ok)?.value?.primary
            check(primary?.via == expectedLauncher) {
                "Game $gameId is not configured to launch through $expectedLauncher."
            }

            suspend fun gameRunning(expectedVia: String? = null): Boolean {
                val running = connection.runningGames()
                check(running is TypedAnswer.Ok) { "Pythia could not read the running games: $running" }
                return running.value.confirmsLaunch(gameId, expectedVia)
            }

            suspend fun verifyPlayState(expectedRunning: Boolean) {
                val primary = primaryAction(connection.playState(gameId))
                check(primary.action == GameAction.PLAY && primary.running == expectedRunning &&
                    primary.enabled != expectedRunning && !primary.starting
                ) {
                    "Game $gameId has unexpected Play state after ${if (expectedRunning) "start" else "exit"}: $primary"
                }
            }

            val appId = if (steam) {
                primary?.appid?.takeIf { id -> id.toLongOrNull()?.let { it > 0 } == true }
                    ?: error("Pythia did not report a usable Steam app ID for $gameId.")
            } else null
            check(!gameRunning()) { "Game $gameId was already running before the probe." }
            val afterEvent = connection.events.value.firstOrNull()?.number ?: 0L
            val answer = PythiaGameLauncher(connection).launch(
                PythiaLaunchRequest(gameId, GameAction.PLAY, expectedLauncher, appId),
            )
            check(answer is TypedAnswer.Ok) { "Pythia refused the launch: $answer" }
            check(answer.value.install != true) {
                "Pythia requested installation instead of launching game $gameId."
            }
            if (appId != null) {
                check(answer.value.via == "steam" && answer.value.url == "steam://rungameid/$appId"
                ) { "The launch did not report a Steam play handoff for app $appId." }
                withTimeout(60_000) {
                    while (!connection.sawGameStart(gameId, afterEvent, expectedLauncher) || !gameRunning(expectedLauncher)) {
                        delay(500)
                    }
                }
                verifyPlayState(expectedRunning = true)
                if (waitForSteamExit) {
                    println("probe-launch: Steam app $appId for game $gameId is running. Exit the game to finish the check.")
                    withTimeout(300_000) {
                        while (connection.launchStop(gameId, afterEvent, expectedLauncher) == null || gameRunning()) {
                            delay(500)
                        }
                    }
                    verifyPlayState(expectedRunning = false)
                }
                return@withTimeout appId
            }
            var failure: Throwable? = null
            try {
                withTimeout(10_000) {
                    while (!gameRunning(expectedLauncher)) delay(100)
                }
                verifyPlayState(expectedRunning = true)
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
            while (gameRunning()) delay(100)
            verifyPlayState(expectedRunning = false)
            null
        }
        when {
            waitForSteamExit -> println("probe-launch: Steam app $launchedAppId for game $gameId exited and Play is available")
            launchedAppId != null -> println("probe-launch: Steam app $launchedAppId for game $gameId is running")
            else -> println("probe-launch: the desktop launch adapter started the fixture and read its running state")
        }
        0
    } finally {
        coroutineContext.cancelChildren()
    }
}
