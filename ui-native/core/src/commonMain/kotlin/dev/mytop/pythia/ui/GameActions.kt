package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GameAction
import dev.mytop.pythia.ui.backend.GetPlayStateResult
import dev.mytop.pythia.ui.backend.GetRunningGamesResult
import dev.mytop.pythia.ui.backend.PlayGameResult
import dev.mytop.pythia.ui.backend.RunningGame
import kotlinx.serialization.json.*

internal fun TypedAnswer<PlayGameResult>.validatedLaunch(): TypedAnswer<PlayGameResult> {
    if (this !is TypedAnswer.Ok) return this
    val valid = when (value.via) {
        "steam" -> value.url?.startsWith(if (value.install == true) "steam://install/" else "steam://rungameid/") == true
        "gog", "egs" -> value.install == true && !value.url.isNullOrBlank()
        "folder", "runner" -> value.install != true && value.url == null
        else -> false
    }
    return if (valid) this else TypedAnswer.Other(
        Answer.Error("Pythia returned an inconsistent launch result.", code = "malformed", slot = answer.slot),
    )
}

/** A successful read does not mean Play is enabled: the primary action carries its own availability. */
data class PrimaryAction(
    val action: GameAction,
    val enabled: Boolean,
    val reason: String?,
    val retryable: Boolean = false,
    val runnerName: String? = null,
    val canChooseLaunch: Boolean = false,
    val starting: Boolean = false,
    val running: Boolean = false,
) {
    val label: String get() = when {
        running -> "Running"
        starting -> "Starting…"
        else -> action.label
    }
}

fun primaryAction(state: TypedAnswer<GetPlayStateResult>?, configuredRunners: List<String> = emptyList()): PrimaryAction {
    if (state !is TypedAnswer.Ok) return PrimaryAction(GameAction.PLAY, false, when (val answer = state?.asAnswer()) {
        is Answer.Error -> answer.message
        is Answer.Unavailable -> answer.message
        else -> null
    }, retryable = state != null)
    val primary = state.value.primary
    val action = when (primary.action) {
        "play" -> GameAction.PLAY
        "install" -> GameAction.INSTALL
        "update" -> GameAction.UPDATE
        else -> return PrimaryAction(GameAction.PLAY, false, "Pythia reported an unknown launch action.", retryable = true)
    }
    val starting = action == GameAction.PLAY && primary.starting == true
    val running = action == GameAction.PLAY && primary.running == true
    val enabled = primary.enabled && !starting && !running
    val runnerName = if (action == GameAction.PLAY && enabled) {
        when (primary.via) {
            "steam" -> "Steam"
            "runner" -> configuredRunners.filter(String::isNotBlank).distinct().singleOrNull()
            "folder" -> "Wine".takeIf { (primary.launch?.get("via") as? JsonPrimitive)?.contentOrNull == "wine" }
            else -> null
        }
    } else null
    return PrimaryAction(
        action, enabled, primary.reason,
        runnerName = runnerName,
        canChooseLaunch = action == GameAction.PLAY && primary.choose == true,
        starting = starting,
        running = running,
    )
}

data class LaunchOption(val exe: String, val via: String)

/** Linux programs cannot be run through Wine; on Windows only Windows programs are native candidates. */
fun launchOptions(answer: Answer?): List<LaunchOption> {
    if (answer !is Answer.Ok) return emptyList()
    val candidates = answer.fields["candidates"] as? JsonArray ?: return emptyList()
    val vias = (answer.fields["vias"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
    val windows = (answer.fields["windows"] as? JsonPrimitive)?.booleanOrNull == true
    return candidates.flatMap { value ->
        val row = value as? JsonObject ?: return@flatMap emptyList()
        val exe = (row["exe"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@flatMap emptyList()
        val kind = (row["kind"] as? JsonPrimitive)?.contentOrNull
        buildList {
            if ("native" in vias && kind == if (windows) "windows" else "linux") add(LaunchOption(exe, "native"))
            if (!windows && "wine" in vias && kind == "windows") add(LaunchOption(exe, "wine"))
        }
    }
}

/** A launch is confirmed by a running record for the selected game and its backend route. */
fun GetRunningGamesResult.confirmsLaunch(gameId: String, expectedVia: String?): Boolean =
    games.any { it.confirmsLaunch(gameId, expectedVia) }

internal fun List<LoggedEvent>.sawGameStart(gameId: String, afterEvent: Long, expectedVia: String?): Boolean =
    any { it.number > afterEvent && it.startedGame?.confirmsLaunch(gameId, expectedVia) == true }

internal fun List<LoggedEvent>.sawSteamStop(gameId: String, afterEvent: Long): Boolean =
    any { event ->
        event.number > afterEvent && event.stoppedGame?.let { it.gameId == gameId && it.via == "steam" && !it.quittable } == true
    }

internal fun List<LoggedEvent>.launchStop(gameId: String, afterEvent: Long, expectedVia: String?): GameStopped? {
    val start = firstOrNull {
        it.number > afterEvent && it.startedGame?.confirmsLaunch(gameId, expectedVia) == true
    } ?: return null
    val game = start.startedGame ?: return null
    val pid = game.pid ?: return null
    return asSequence().takeWhile { it.number > start.number }.mapNotNull { it.stoppedGame }
        .firstOrNull { it.gameId == gameId && it.via == game.via && it.pid == pid && it.startedAt == game.startedAt }
}

private fun RunningGame.confirmsLaunch(gameId: String, expectedVia: String?): Boolean =
    this.gameId == gameId && (expectedVia == null || via == expectedVia) &&
        (expectedVia != "steam" || !quittable)
