package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.library.settings.CatalogScreen
import dev.droidtop.shell.gamepad.GamingNetwork
import dev.droidtop.shell.gamepad.GamingThermal
import dev.droidtop.shell.gamepad.GamingThermalLevel
import dev.droidtop.shell.gamepad.QuickSection
import dev.droidtop.shell.gamepad.host.GamingChoice
import dev.droidtop.shell.gamepad.host.GamingQuickPanels
import dev.droidtop.shell.gamepad.host.GamingSettingAction
import dev.droidtop.shell.gamepad.host.GamingSettingItem
import dev.droidtop.shell.gamepad.host.GamingSettingNote
import dev.droidtop.shell.gamepad.host.GamingSettings
import dev.droidtop.shell.gamepad.host.GamingSettingsPage
import dev.droidtop.shell.gamepad.host.GamingSlider
import dev.droidtop.shell.gamepad.host.GamingToggle
import dev.mytop.pythia.ui.backend.PythiaBackend
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.posix.getenv

/**
 * The Quick Menu's machine sections on Pythia (tracker #1002, step 6c), each as pages of rows over the backend's
 * pythia.system ops: Audio, Display and Performance change the machine; Connections, Notifications and Profile say
 * what is so. The shared shell and Pythia's own Quick Menu draw the same answers.
 */
internal class PythiaQuickPanels(
    private val connection: PythiaConnection,
    settingsState: PythiaSettingsState,
    pluginWalk: PluginCatalogWalk? = null,
) : GamingQuickPanels {
    private val pluginCatalog = pluginsScreen(settingsState, pluginWalk)
    override fun catalogPanel(section: QuickSection): CatalogScreen? = if (section == QuickSection.PLUGINS) pluginCatalog else null
    override val sections: List<QuickSection> = listOf(
        QuickSection.NOTIFICATIONS, QuickSection.CONNECTIONS, QuickSection.PERFORMANCE,
        QuickSection.AUDIO, QuickSection.DISPLAY, QuickSection.PROFILE, QuickSection.PLUGINS,
    )

    override fun panel(section: QuickSection): GamingSettings? = when (section) {
        QuickSection.AUDIO -> page(section) { audio() }
        QuickSection.DISPLAY -> page(section) { display() }
        QuickSection.PERFORMANCE -> page(section) { performance() }
        QuickSection.CONNECTIONS -> page(section) { connections() }
        QuickSection.NOTIFICATIONS -> page(section) { notifications() }
        QuickSection.PROFILE -> page(section) { profile() }
        else -> null
    }

    private fun page(section: QuickSection, rows: suspend () -> List<GamingSettingItem>) = object : GamingSettings {
        override suspend fun root() = GamingSettingsPage(section.label, rows())
    }

    /** Runs a change and answers the row's line: null when it went through, else why not. */
    private suspend fun change(action: suspend PythiaBackend.() -> Answer): String? =
        when (val answer = connection.call(action)) {
            is Answer.Ok -> null
            else -> answer.why() ?: "That did not change."
        }

    private suspend fun audio(): List<GamingSettingItem> {
        val sound = when (val read = connection.ask { getAudioStatus() }) {
            is TypedAnswer.Ok -> read.value
            is TypedAnswer.Other -> return listOf(unread("audio-off", read.answer, "Sound"))
        }
        if (!sound.available) return listOf(note("audio-off", sound.reason ?: "Sound cannot be read."))
        val rows = mutableListOf<GamingSettingItem>()
        sound.volume?.let { volume ->
            rows += GamingSlider("volume", "Volume", 0, 100, volume.toInt(), { change { setAudioVolume(it.toLong()) } })
        }
        sound.muted?.let { muted -> rows += GamingToggle("mute", "Mute", muted, { change { setAudioMuted(it) } }) }
        if (sound.outputs.size > 1) {
            rows += GamingChoice(
                "output", "Output", sound.outputs.map { it.id to it.name },
                sound.outputs.firstOrNull { it.default }?.id, { change { setAudioOutput(it) } },
            )
        }
        return rows
    }

    private suspend fun display(): List<GamingSettingItem> {
        val screen = when (val read = connection.ask { getDisplayStatus() }) {
            is TypedAnswer.Ok -> read.value
            is TypedAnswer.Other -> return listOf(unread("display-off", read.answer, "Brightness"))
        }
        if (!screen.available) return listOf(note("display-off", screen.reason ?: "Brightness cannot be read."))
        val several = screen.backlights.size > 1
        return screen.backlights.map { light ->
            GamingSlider(
                "brightness-${light.id}", if (several) "Brightness (${light.name})" else "Brightness", 1, 100,
                light.brightness.toInt(), { change { setDisplayBrightness(it.toLong(), light.id) } },
            )
        }
    }

    private suspend fun performance(): List<GamingSettingItem> {
        val load = when (val read = connection.ask { getPerformanceStatus() }) {
            is TypedAnswer.Ok -> read.value
            is TypedAnswer.Other -> return listOf(unread("performance-off", read.answer, "Performance"))
        }
        val rows = mutableListOf<GamingSettingItem>()
        load.cpuPercent?.let { rows += fact("cpu", "Processor", "$it%") }
        load.memoryPercent?.let { rows += fact("memory", "Memory in use", "$it%") }
        val warmth = pythiaThermal(load.thermal, load.celsius)
        if (warmth != null) rows += fact("temperature", "Temperature", warmth.words())
        if (load.powerProfiles.isNotEmpty()) {
            rows += GamingChoice(
                "power-profile", "Power profile", load.powerProfiles.map { it to it.profileName() }, load.powerProfile,
                { change { setPowerProfile(it) } },
            )
        }
        if (rows.isEmpty()) rows += note("performance-none", "This computer does not say how hard it is working.")
        return rows
    }

    private suspend fun connections(): List<GamingSettingItem> {
        val network = withContext(Dispatchers.Default) { readPythiaNetworkStatus() }
        val value = when (network?.kind) {
            null -> "Cannot be read here"
            GamingNetwork.WIFI -> network.wifiLevel?.let { "Wi-Fi, signal $it of 4" } ?: "Wi-Fi"
            GamingNetwork.ETHERNET -> "Wired"
            GamingNetwork.CELLULAR -> "Mobile data"
            GamingNetwork.NONE -> "Not connected"
        }
        return listOf(fact("network", "Network", value))
    }

    private suspend fun notifications(): List<GamingSettingItem> {
        val rows = mutableListOf<GamingSettingItem>()
        val update = connection.call { getAppUpdate(false) } as? Answer.Ok
        if (update?.fields?.get("state")?.text() == "newer") {
            val version = update.fields["version"]?.text().orEmpty()
            rows += fact("update", "Pythia $version is available", "Settings")
        }
        val failed = connection.call { getJobs() }.rows("jobs").filter { it["state"]?.text() == "failed" }
        failed.take(10).forEachIndexed { index, job ->
            rows += fact("failed-${job["id"]?.text() ?: index}", job.pythiaJobTitle(), "Failed")
        }
        if (rows.isEmpty()) rows += note("quiet", "Nothing needs you.")
        return rows
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun profile(): List<GamingSettingItem> {
        val name = (getenv("USER") ?: getenv("USERNAME"))?.toKString()?.takeIf(String::isNotBlank)
        return listOf(fact("user", "Playing as", name ?: "This computer's account"))
    }

    private fun note(id: String, text: String) = GamingSettingNote(id, text)

    private fun unread(id: String, answer: Answer, what: String) = note(id, answer.why() ?: "$what cannot be read.")

    private fun fact(id: String, title: String, value: String) = GamingSettingAction(id, title, { null }, value = value)
}

/** The backend's thermal word as the status cluster's level; null where it could not be read. */
internal fun pythiaThermal(level: String, celsius: Long?): GamingThermal? {
    val known = when (level) {
        "normal" -> GamingThermalLevel.NORMAL
        "warm" -> GamingThermalLevel.WARM
        "hot" -> GamingThermalLevel.HOT
        "critical" -> GamingThermalLevel.CRITICAL
        else -> return null
    }
    return GamingThermal(known, celsius?.toInt())
}

private fun GamingThermal.words(): String {
    val state = when (level) {
        GamingThermalLevel.NORMAL -> "Normal"
        GamingThermalLevel.WARM -> "Warm"
        GamingThermalLevel.HOT -> "Hot"
        GamingThermalLevel.CRITICAL -> "Too hot"
    }
    return celsius?.let { "$it °C, $state" } ?: state
}

private fun String.profileName(): String = when (this) {
    "power-saver" -> "Power saver"
    else -> replace('-', ' ').replaceFirstChar { it.uppercase() }
}

/** What an answer that is not ok says, where it says anything. */
private fun Answer.why(): String? = when (this) {
    is Answer.Unavailable -> message
    is Answer.Error -> message
    else -> null
}

/** A typed read through [PythiaConnection.call]: the typed answer, or what the connection said instead. */
internal suspend fun <T> PythiaConnection.ask(action: suspend PythiaBackend.() -> TypedAnswer<T>): TypedAnswer<T> {
    var typed: TypedAnswer<T>? = null
    val answer = call { action().also { typed = it }.asAnswer() }
    val read = typed
    return if (answer is Answer.Ok && read != null) read else TypedAnswer.Other(answer)
}
