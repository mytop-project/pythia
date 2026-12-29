package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GameAction
import dev.mytop.pythia.ui.backend.GameStopped
import dev.mytop.pythia.ui.backend.GetLaunchChoicesResult
import dev.mytop.pythia.ui.backend.GetPlayStateResult
import dev.mytop.pythia.ui.backend.GetRunningGamesResult
import dev.mytop.pythia.ui.backend.PlayGameResult
import dev.mytop.pythia.ui.backend.RunningGame

data class PythiaLaunchRequest(
    val gameId: String,
    val action: GameAction,
    val via: String?,
    val appId: String?,
)

/** A store retry must replay the same displayed action and target. */
fun PythiaLaunchRequest.canRetryWith(current: PythiaLaunchRequest?): Boolean = this == current

internal fun TypedAnswer<PlayGameResult>.validatedLaunch(): TypedAnswer<PlayGameResult> {
    if (this !is TypedAnswer.Ok) return this
    val valid = when (value.via) {
        "steam" -> value.url?.startsWith(if (value.install == true) "steam://install/" else "steam://rungameid/") == true
        "gog", "egs" -> value.install == true && !value.url.isNullOrBlank()
        "folder", "runner", "emulator" -> value.install != true && value.url == null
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
            "folder" -> "Wine".takeIf { primary.launch?.via == "wine" }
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

/** A background library event refreshes an already known page without dropping its action focus.
 * Initial load, explicit retry, and an unavailable authoritative snapshot still block game controls.
 * A Play action always revalidates the expected action and target at the backend. */
fun blocksGameControlsDuringRefresh(
    alreadyBlocking: Boolean,
    detail: TypedAnswer<*>?,
    play: TypedAnswer<*>?,
    runningReadFailed: Boolean,
): Boolean = alreadyBlocking || detail !is TypedAnswer.Ok || play !is TypedAnswer.Ok || runningReadFailed

data class LaunchOption(val exe: String, val via: String)

/** Linux programs cannot be run through Wine; on Windows only Windows programs are native candidates. */
fun launchOptions(choices: GetLaunchChoicesResult): List<LaunchOption> =
    choices.candidates.filter { it.exe.isNotBlank() }.flatMap { candidate ->
        val nativeKind = if (choices.windows) "windows" else "linux"
        buildList {
            if ("native" in choices.vias && candidate.kind == nativeKind) add(LaunchOption(candidate.exe, "native"))
            if (!choices.windows && "wine" in choices.vias && candidate.kind == "windows") {
                add(LaunchOption(candidate.exe, "wine"))
            }
        }
    }

/** One way to run a ROM game: a typed emulator choice from get_launch_choices, exactly as the backend reported it. */
data class RomEmulatorOption(
    val id: String,
    val name: String,
    val installed: Boolean,
    val default: Boolean,
    val installHint: String?,
    val current: Boolean,
    val selected: Boolean,
)

/** The ROM emulator choices as reported; [RomEmulatorOption.selected] only when the person chose it. Empty for PC games. */
fun romEmulatorOptions(choices: GetLaunchChoicesResult): List<RomEmulatorOption> {
    if ("emulator" !in choices.vias || choices.system.isNullOrBlank()) return emptyList()
    return choices.emulators.orEmpty().groupBy { it.id }.values.filter { it.size == 1 }.map { it.single() }.filter { it.id.isNotBlank() }.map {
        val current = it.id == choices.emulator
        RomEmulatorOption(it.id, it.name.ifBlank { it.id }, it.installed, it.default, it.installHint,
            current, current && choices.chose == true)
    }
}

/** A launch is confirmed by a running record for the selected game and its backend route. */
fun GetRunningGamesResult.confirmsLaunch(gameId: String, expectedVia: String?): Boolean =
    games.any { it.confirmsLaunch(gameId, expectedVia) }

internal fun List<LoggedEvent>.sawGameStart(gameId: String, afterEvent: Long, expectedVia: String?): Boolean =
    any { it.number > afterEvent && it.startedGame?.confirmsLaunch(gameId, expectedVia) == true }

internal fun List<LoggedEvent>.launchStop(gameId: String, afterEvent: Long, expectedVia: String?): GameStopped? {
    val start = firstOrNull {
        it.number > afterEvent && it.startedGame?.confirmsLaunch(gameId, expectedVia) == true
    } ?: return null
    val game = start.startedGame ?: return null
    if (game.pid == null && (game.via != "steam" || game.quittable)) return null
    return asSequence().takeWhile { it.number > start.number }.mapNotNull { it.stoppedGame }
        .firstOrNull {
            it.gameId == gameId && it.via == game.via && it.pid == game.pid &&
                it.startedAt == game.startedAt && it.quittable == game.quittable
        }
}

private fun RunningGame.confirmsLaunch(gameId: String, expectedVia: String?): Boolean =
    this.gameId == gameId && (expectedVia == null || via == expectedVia) &&
        (expectedVia != "steam" || !quittable)
