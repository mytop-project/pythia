package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GameAction
import dev.mytop.pythia.ui.backend.GameStopped
import dev.mytop.pythia.ui.backend.GetLaunchChoicesResult
import dev.mytop.pythia.ui.backend.GetPlayStateResult
import dev.mytop.pythia.ui.backend.GetRunningGamesResult
import dev.mytop.pythia.ui.backend.PlayGameResult
import dev.mytop.pythia.ui.backend.RunningGame
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.*

class GameActionsTest {
    private fun answer(json: String) = Answer.Ok(BackendJson.parseToJsonElement(json).jsonObject)

    private fun playState(json: String) = answer(json).typed(GetPlayStateResult.serializer())

    @Test fun repeatedLibraryChangedEventsKeepKnownControlsReadyButErrorsAndRetryBlock() {
        val known = playState("""{"primary":{"action":"play","enabled":true,"via":"folder"}}""")
        var blocking = false
        repeat(20) {
            blocking = blocksGameControlsDuringRefresh(blocking, known, known, runningReadFailed = false)
            assertFalse(blocking)
        }
        assertTrue(blocksGameControlsDuringRefresh(true, known, known, runningReadFailed = false))
        assertTrue(blocksGameControlsDuringRefresh(false, null, known, runningReadFailed = false))
        assertTrue(blocksGameControlsDuringRefresh(false, known, null, runningReadFailed = false))
        val failed = TypedAnswer.Other(Answer.Unavailable("Fixture read failed"))
        assertTrue(blocksGameControlsDuringRefresh(false, failed, known, runningReadFailed = false))
        assertTrue(blocksGameControlsDuringRefresh(false, known, failed, runningReadFailed = false))
        assertTrue(blocksGameControlsDuringRefresh(false, known, known, runningReadFailed = true))
    }

    @Test fun storeRetryCannotTurnFailedPlayIntoInstallOrSwitchTargets() {
        val failed = PythiaLaunchRequest("game", GameAction.PLAY, "steam", "620")
        assertTrue(failed.canRetryWith(failed.copy()))
        assertFalse(failed.canRetryWith(failed.copy(action = GameAction.INSTALL)))
        assertFalse(failed.canRetryWith(failed.copy(via = "folder", appId = null)))
        assertFalse(failed.canRetryWith(failed.copy(appId = "440")))
        assertFalse(failed.canRetryWith(failed.copy(gameId = "other")))
        assertFalse(failed.canRetryWith(null))
    }

    @Test fun anOkStateCanStillRefusePlay() {
        val state = primaryAction(playState("""{"primary":{"action":"play","enabled":false,"reason":"Choose how it runs."}}"""))
        assertFalse(state.enabled)
        assertEquals("Choose how it runs.", state.reason)
        assertEquals("Play", state.label)
    }

    @Test fun aRunningGameCannotPlayEvenIfAnAnswerSetsEnabled() {
        val state = primaryAction(playState("""{"primary":{"action":"play","enabled":true,"running":true}}"""))
        assertTrue(state.running)
        assertFalse(state.enabled)
        assertEquals("Running", state.label)
    }

    @Test fun aPendingSteamHandoffShowsStartingAndCannotPlayAgain() {
        val state = primaryAction(playState("""{"primary":{"action":"play","enabled":false,"via":"steam","starting":true}}"""))
        assertTrue(state.starting)
        assertFalse(state.enabled)
        assertEquals("Starting…", state.label)
    }

    @Test fun steamConfirmationRequiresItsOwnRunningRecordForTheSelectedGame() {
        val snapshot = answer("""
            {"scope":"test","games":[
                {"game_id":"folder","via":"process","started_at":null,"pid":12,"quittable":true},
                {"game_id":"quittable","via":"steam","started_at":null,"pid":13,"quittable":true},
                {"game_id":"steam-game","via":"steam","started_at":null,"pid":null,"quittable":false}
            ]}
        """.trimIndent()).typed(GetRunningGamesResult.serializer())
        val running = assertIs<TypedAnswer.Ok<GetRunningGamesResult>>(snapshot).value

        assertTrue(running.confirmsLaunch("folder", expectedVia = null))
        assertFalse(running.confirmsLaunch("folder", expectedVia = "folder"))
        assertFalse(running.confirmsLaunch("folder", expectedVia = "runner"))
        assertFalse(running.confirmsLaunch("folder", expectedVia = "steam"))
        assertFalse(running.confirmsLaunch("quittable", expectedVia = "steam"))
        assertFalse(running.confirmsLaunch("missing", expectedVia = "steam"))
        assertTrue(running.confirmsLaunch("steam-game", expectedVia = "steam"))
    }

    @Test fun aShortLaunchUsesOnlyNewStartEvidenceForThatGameAndRoute() {
        val args = BackendJson.parseToJsonElement(
            """[{"game_id":"steam-game","via":"steam","started_at":1,"pid":null,"quittable":false}]""",
        ).jsonArray
        val started = assertNotNull(args.typedEvent(RunningGame.serializer()))
        val history = listOf(
            LoggedEvent(12, "gameStopped", ""),
            LoggedEvent(11, "gameStarted", "", started),
        )
        assertTrue(history.sawGameStart("steam-game", afterEvent = 10, expectedVia = "steam"))
        assertFalse(history.sawGameStart("steam-game", afterEvent = 11, expectedVia = "steam"))
        assertFalse(history.sawGameStart("another-game", afterEvent = 10, expectedVia = "steam"))
        val processStart = listOf(LoggedEvent(11, "gameStarted", "", started.copy(via = "process")))
        assertFalse(processStart.sawGameStart("steam-game", afterEvent = 10, expectedVia = "steam"))
        assertFalse(processStart.sawGameStart("steam-game", afterEvent = 10, expectedVia = "folder"))
        val folderStart = listOf(LoggedEvent(11, "gameStarted", "", started.copy(via = "folder")))
        assertTrue(folderStart.sawGameStart("steam-game", afterEvent = 10, expectedVia = "folder"))
    }

    @Test fun shortLaunchExitCodeComesFromTheProcessThatStarted() {
        val args = BackendJson.parseToJsonElement(
            """[{"game_id":"game","via":"folder","started_at":1,"pid":42,"quittable":true,"exit_code":7}]""",
        ).jsonArray
        val started = assertNotNull(args.typedEvent(RunningGame.serializer()))
        val stopped = assertNotNull(args.typedEvent(GameStopped.serializer()))
        val history = listOf(
            LoggedEvent(15, "gameStopped", "", stoppedGame = stopped.copy(startedAt = 2, exitCode = 9)),
            LoggedEvent(14, "gameStopped", "", stoppedGame = stopped.copy(pid = 99, exitCode = 8)),
            LoggedEvent(13, "gameStopped", "", stoppedGame = stopped),
            LoggedEvent(12, "gameStarted", "", startedGame = started),
        )

        assertEquals(7L, history.launchStop("game", afterEvent = 11, expectedVia = "folder")?.exitCode)
        assertNull(listOf(history.last()).launchStop("game", afterEvent = 11, expectedVia = "folder"))
        assertNull(history.launchStop("game", afterEvent = 12, expectedVia = "folder"))
        assertNull(history.launchStop("game", afterEvent = 11, expectedVia = "runner"))
    }

    @Test fun steamStopEvidenceRequiresAnObservedStartEvenWithoutAPid() {
        val args = BackendJson.parseToJsonElement(
            """[{"game_id":"game","via":"steam","started_at":null,"pid":null,"quittable":false,"exit_code":null}]""",
        ).jsonArray
        val started = assertNotNull(args.typedEvent(RunningGame.serializer()))
        val stopped = assertNotNull(args.typedEvent(GameStopped.serializer()))
        val start = LoggedEvent(12, "gameStarted", "", startedGame = started)
        val stop = LoggedEvent(13, "gameStopped", "", stoppedGame = stopped)
        val olderStop = stop.copy(number = 11)
        val history = listOf(stop, start, olderStop)

        assertEquals(stopped, history.launchStop("game", afterEvent = 10, expectedVia = "steam"))
        assertNull(history.launchStop("game", afterEvent = 12, expectedVia = "steam"))
        assertNull(listOf(start, olderStop).launchStop("game", afterEvent = 10, expectedVia = "steam"))
        assertNull(listOf(stop.copy(stoppedGame = stopped.copy(via = "process")), start)
            .launchStop("game", afterEvent = 10, expectedVia = "steam"))
    }

    @Test fun launchReceiptRequiresItsBackendRoute() {
        val missingRoute = answer("""{"install":false}""").typed(PlayGameResult.serializer()).asAnswer()
        assertEquals("malformed", assertIs<Answer.Error>(missingRoute).code)

        val launched = answer("""{"via":"folder","activity_warning":"History unavailable"}""")
            .typed(PlayGameResult.serializer())
        val result = assertIs<TypedAnswer.Ok<PlayGameResult>>(launched).value
        assertEquals("folder", result.via)
        assertEquals("History unavailable", result.activityWarning)
        assertNull(result.install)
    }

    @Test fun launchReceiptDistinguishesStoreInstallFromPlay() {
        val receipts = listOf(
            """{"via":"steam","url":"steam://rungameid/620"}""" to true,
            """{"via":"steam","install":true,"url":"steam://install/620"}""" to true,
            """{"via":"runner"}""" to true,
            """{"via":"emulator"}""" to true,
            """{"via":"emulator","install":true}""" to false,
            """{"via":"emulator","url":"steam://rungameid/1"}""" to false,
            """{"via":"steam","url":"steam://install/620"}""" to false,
            """{"via":"steam","install":true,"url":"steam://rungameid/620"}""" to false,
            """{"via":"folder","install":true}""" to false,
            """{"via":"unknown"}""" to false,
        )
        for ((json, valid) in receipts) {
            val result = answer(json).typed(PlayGameResult.serializer()).validatedLaunch().asAnswer()
            if (valid) assertIs<Answer.Ok>(result, json)
            else assertEquals("malformed", assertIs<Answer.Error>(result, json).code, json)
        }
    }

    @Test fun installUsesTheBackendsActionAndUnknownActionsNeverRun() {
        assertEquals(PrimaryAction(GameAction.INSTALL, true, null), primaryAction(playState("""{"primary":{"action":"install","enabled":true}}""")))
        assertFalse(primaryAction(playState("""{"primary":{"action":"erase","enabled":true}}""")).enabled)
        assertFalse(primaryAction(playState("{}")).enabled)
        assertFalse(primaryAction(playState("""{"primary":{"action":"play"}}""")).enabled)
        assertEquals("Disconnected", primaryAction(TypedAnswer.Other(Answer.Unavailable("Disconnected"))).reason)
    }

    @Test fun launchFeedbackUsesTheBackendsSelectedRunner() {
        val runner = playState("""{"primary":{"action":"play","enabled":true,"via":"runner"}}""")
        assertEquals("Wine", primaryAction(runner, listOf("Wine")).runnerName)
        assertNull(primaryAction(runner, listOf("Wine", "DOSBox")).runnerName)
        assertEquals("Steam", primaryAction(playState("""{"primary":{"action":"play","enabled":true,"via":"steam"}}"""), listOf("Wine")).runnerName)
        assertEquals("Wine", primaryAction(playState("""{"primary":{"action":"play","enabled":true,"via":"folder","launch":{"via":"wine"}}}""")).runnerName)
        assertNull(primaryAction(playState("""{"primary":{"action":"install","enabled":true,"via":"steam"}}""")).runnerName)
        assertNull(primaryAction(playState("""{"primary":{"action":"play","enabled":false,"via":"steam"}}""")).runnerName)
    }

    @Test fun launchSelectorUsesTheBackendCapabilityEvenWhenPlayIsDisabled() {
        val folder = playState("""{"primary":{"action":"play","enabled":false,"choose":true}}""")
        val steam = playState("""{"primary":{"action":"play","enabled":true,"via":"steam"}}""")
        val install = playState("""{"primary":{"action":"install","enabled":true,"choose":true}}""")
        assertTrue(primaryAction(folder).canChooseLaunch)
        assertFalse(primaryAction(steam).canChooseLaunch)
        assertFalse(primaryAction(install).canChooseLaunch)
    }

    @Test fun launchChoicesMatchProgramsToTheHostAndRunner() {
        val programs = """"candidates":[{"exe":"game.exe","kind":"windows"},{"exe":"game.sh","kind":"linux"}]"""
        fun choices(windows: Boolean): GetLaunchChoicesResult =
            assertIs<TypedAnswer.Ok<GetLaunchChoicesResult>>(
                answer("""{$programs,"folder":"/fixture","windows":$windows,"vias":["native","wine"]}""")
                    .typed(GetLaunchChoicesResult.serializer()),
            ).value
        assertEquals(listOf(LaunchOption("game.exe", "wine"), LaunchOption("game.sh", "native")),
            launchOptions(choices(windows = false)))
        assertEquals(listOf(LaunchOption("game.exe", "native")), launchOptions(choices(windows = true)))

        val missingProgram = answer("""{"candidates":[{"kind":"windows"}],"folder":"/fixture","windows":true,"vias":["native"]}""")
            .typed(GetLaunchChoicesResult.serializer()).asAnswer()
        assertEquals("malformed", assertIs<Answer.Error>(missingProgram).code)
    }

    @Test fun romEmulatorChoicesProjectOnlyTheBackendsFacts() {
        fun choices(vias: String, chose: Boolean): GetLaunchChoicesResult =
            assertIs<TypedAnswer.Ok<GetLaunchChoicesResult>>(
                answer(
                    """{"candidates":[],"folder":"/fixture/rom.gba","windows":false,"vias":$vias,"chose":$chose,""" +
                        """"system":"gba","emulator":"mgba","emulators":[""" +
                        """{"id":"mgba","kind":"libretro","name":"mGBA","installed":true,"default":true,"install_hint":null},""" +
                        """{"id":"vba","kind":"standalone","name":"VBA","installed":false,"default":false,"install_hint":"Install VBA"}]}""",
                ).typed(GetLaunchChoicesResult.serializer()),
            ).value
        val picked = romEmulatorOptions(choices("""["emulator"]""", true))
        assertEquals(listOf("mgba", "vba"), picked.map { it.id })
        assertEquals(listOf(true, false), picked.map { it.selected })
        assertEquals(listOf(true, false), picked.map { it.installed })
        assertEquals("Install VBA", picked[1].installHint)
        assertFalse(romEmulatorOptions(choices("""["emulator"]""", false)).any { it.selected })
        assertTrue(romEmulatorOptions(choices("""["emulator"]""", false)).first().current)
        assertTrue(romEmulatorOptions(choices("""["native"]""", true)).isEmpty())
    }
}
