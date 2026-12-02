package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GameAction
import kotlinx.serialization.json.jsonObject
import kotlin.test.*

class GameActionsTest {
    private fun answer(json: String) = Answer.Ok(BackendJson.parseToJsonElement(json).jsonObject)

    @Test fun anOkStateCanStillRefusePlay() {
        val state = primaryAction(answer("""{"primary":{"action":"play","enabled":false,"reason":"Choose how it runs."}}"""))
        assertFalse(state.enabled)
        assertEquals("Choose how it runs.", state.reason)
        assertEquals("Play", state.label)
    }

    @Test fun aPendingSteamHandoffShowsStartingAndCannotPlayAgain() {
        val state = primaryAction(answer("""{"primary":{"action":"play","enabled":false,"via":"steam","starting":true}}"""))
        assertTrue(state.starting)
        assertFalse(state.enabled)
        assertEquals("Starting…", state.label)
    }

    @Test fun installUsesTheBackendsActionAndUnknownActionsNeverRun() {
        assertEquals(PrimaryAction(GameAction.INSTALL, true, null), primaryAction(answer("""{"primary":{"action":"install","enabled":true}}""")))
        assertFalse(primaryAction(answer("""{"primary":{"action":"erase","enabled":true}}""")).enabled)
        assertFalse(primaryAction(answer("{}" )).enabled)
        assertEquals("Disconnected", primaryAction(Answer.Unavailable("Disconnected")).reason)
    }

    @Test fun launchFeedbackUsesTheBackendsSelectedRunner() {
        val runner = answer("""{"primary":{"action":"play","enabled":true,"via":"runner"}}""")
        assertEquals("Wine", primaryAction(runner, listOf("Wine")).runnerName)
        assertNull(primaryAction(runner, listOf("Wine", "DOSBox")).runnerName)
        assertEquals("Steam", primaryAction(answer("""{"primary":{"action":"play","enabled":true,"via":"steam"}}"""), listOf("Wine")).runnerName)
        assertEquals("Wine", primaryAction(answer("""{"primary":{"action":"play","enabled":true,"via":"folder","launch":{"via":"wine"}}}""")).runnerName)
        assertNull(primaryAction(answer("""{"primary":{"action":"install","enabled":true,"via":"steam"}}""")).runnerName)
        assertNull(primaryAction(answer("""{"primary":{"action":"play","enabled":false,"via":"steam"}}""")).runnerName)
    }

    @Test fun launchSelectorUsesTheBackendCapabilityEvenWhenPlayIsDisabled() {
        val folder = answer("""{"primary":{"action":"play","enabled":false,"choose":true}}""")
        val steam = answer("""{"primary":{"action":"play","enabled":true,"via":"steam"}}""")
        val install = answer("""{"primary":{"action":"install","enabled":true,"choose":true}}""")
        assertTrue(primaryAction(folder).canChooseLaunch)
        assertFalse(primaryAction(steam).canChooseLaunch)
        assertFalse(primaryAction(install).canChooseLaunch)
    }

    @Test fun launchChoicesMatchProgramsToTheHostAndRunner() {
        val programs = """"candidates":[{"exe":"game.exe","kind":"windows"},{"exe":"game.sh","kind":"linux"},{"kind":"windows"}]"""
        assertEquals(listOf(LaunchOption("game.exe", "wine"), LaunchOption("game.sh", "native")),
            launchOptions(answer("""{$programs,"windows":false,"vias":["native","wine"]}""")))
        assertEquals(listOf(LaunchOption("game.exe", "native")),
            launchOptions(answer("""{$programs,"windows":true,"vias":["native","wine"]}""")))
        assertTrue(launchOptions(Answer.Unavailable("No folder")).isEmpty())
    }
}
