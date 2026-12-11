package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.host.GamingChoice
import dev.droidtop.shell.gamepad.host.GamingSettingAction
import dev.droidtop.shell.gamepad.host.GamingSettingItem
import dev.droidtop.shell.gamepad.host.GamingSettingNote
import dev.droidtop.shell.gamepad.host.GamingSettings
import dev.droidtop.shell.gamepad.host.GamingSettingsPage
import dev.droidtop.shell.gamepad.host.GamingToggle
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

private fun Answer.message(done: String): String = when (this) {
    is Answer.Ok -> done
    is Answer.Unavailable -> message
    is Answer.Error -> message
    is Answer.Pending -> "Working…"
}

/** Pythia's settings, read from and written to the backend one call at a time, as the shared Settings page. */
internal class PythiaGamingSettings(
    private val connection: PythiaConnection,
    private val moreSettings: () -> Unit,
) : GamingSettings {
    override suspend fun root(): GamingSettingsPage {
        val modes = (connection.call { getModes() } as? Answer.Ok)?.fields
        val config = (connection.call { getUiConfig() } as? Answer.Ok)?.fields
        val update = connection.call { getAppUpdate(false) } as? Answer.Ok
        val items = mutableListOf<GamingSettingItem>()

        val manager = modes?.get("manager") as? JsonObject
        val managerOn = (manager?.get("on") as? JsonPrimitive)?.booleanOrNull
        val locked = (manager?.get("locked") as? JsonPrimitive)?.booleanOrNull == true
        if (managerOn != null) {
            items += GamingToggle(
                "manager", "Manage games with Pythia", managerOn,
                { connection.call { setManagerMode(!managerOn) } },
                if (locked) "Set by your system." else null,
            )
        }
        val startAtSignIn = (config?.get("start_at_sign_in") as? JsonPrimitive)?.booleanOrNull
        if (startAtSignIn != null) {
            items += GamingToggle(
                "start-at-sign-in", "Start at sign-in", startAtSignIn,
                { connection.call { setStartAtSignIn(!startAtSignIn) } },
                "Keeps Pythia running so paired devices can connect.",
            )
        }
        if (update != null) {
            update.fields["line"]?.text()?.takeIf(String::isNotBlank)?.let { items += GamingSettingNote("update-line", it) }
            items += GamingChoice(
                "channel", "Update channel",
                listOf("stable" to "Stable", "testing" to "Testing", "unstable" to "Unstable"),
                update.fields["channel"]?.text()?.takeIf(String::isNotBlank),
                { connection.call { setAppUpdateChannel(it) } },
            )
        }
        items += GamingSettingAction(
            "check-update", "Check for updates",
            { connection.call { getAppUpdate(true, timeoutMs = 180_000L) }.message("Checked.") },
        )
        items += GamingSettingAction(
            "rebuild-index", "Rebuild the game index",
            { connection.call { rebuildIndex(timeoutMs = 120_000) }.message("Index rebuilt.") },
            confirm = "Rebuild now?",
        )
        items += GamingSettingAction("more", "More settings", { moreSettings().let { null } })
        items += GamingSettingAction(
            "quit", "Quit Pythia",
            { connection.call { quitApp() }.message("Quitting.") },
            confirm = "Quit Pythia?",
        )
        return GamingSettingsPage("Settings", items)
    }
}
