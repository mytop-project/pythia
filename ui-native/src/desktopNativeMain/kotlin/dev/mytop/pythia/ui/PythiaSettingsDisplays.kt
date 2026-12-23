package dev.mytop.pythia.ui

import dev.droidtop.library.settings.CatalogGroup
import dev.droidtop.library.settings.CatalogItem
import dev.droidtop.library.settings.CatalogScreen
import dev.droidtop.library.settings.ChoiceItem
import dev.droidtop.library.settings.ChoiceOption
import dev.droidtop.library.settings.SliderItem
import dev.droidtop.library.settings.TextBlockItem
import dev.droidtop.library.settings.ToggleItem

/*
 * Displays in Pythia's Settings (tracker #1002, Design A step A5): the screen's brightness, the sound and the power
 * profile, over the same backend ops the Quick Menu's Display, Audio and Performance panes read
 * (get_display_status, set_display_brightness, get_audio_status, set_audio_*, get_performance_status,
 * set_power_profile). The id is OniiDroid's "displays" category, so both Settings read alike.
 */

/** Brightness, sound and power: what this computer's screen, speakers and power can be set to. */
internal fun displaysScreen(state: PythiaSettingsState) = CatalogScreen("pythia.displays", "Displays", live = state.changes, groups = { _ ->
    listOf(
        CatalogGroup("screen", "Screen", screenRows(state)),
        CatalogGroup("sound", "Sound", soundRows(state)),
        CatalogGroup("power", "Power", powerRows(state)),
    )
})

private suspend fun screenRows(state: PythiaSettingsState): List<CatalogItem> {
    val connection = state.connection
    val screen = when (val read = connection.ask { getDisplayStatus() }) {
        is TypedAnswer.Ok -> read.value
        is TypedAnswer.Other -> return listOf(reasonRow("display-missing", read.answer))
    }
    if (!screen.available) return listOf(TextBlockItem("display-off", screen.reason ?: "Brightness cannot be set on this computer."))
    val several = screen.backlights.size > 1
    return screen.backlights.map { light ->
        val id = "brightness-${light.id}"
        SliderItem(
            id, if (several) "Brightness (${light.name})" else "Brightness", state.failureOf(id),
            min = 1, max = 100,
            current = state.shown(id, light.brightness.toString())?.toIntOrNull() ?: light.brightness.toInt(),
            onChange = { _, value ->
                state.change(id, value.toString()) { connection.call { setDisplayBrightness(value.toLong(), light.id) } }
            },
        )
    }.ifEmpty { listOf(TextBlockItem("display-none", "This computer has no screen whose brightness can be set.")) }
}

private suspend fun soundRows(state: PythiaSettingsState): List<CatalogItem> {
    val connection = state.connection
    val sound = when (val read = connection.ask { getAudioStatus() }) {
        is TypedAnswer.Ok -> read.value
        is TypedAnswer.Other -> return listOf(reasonRow("audio-missing", read.answer))
    }
    if (!sound.available) return listOf(TextBlockItem("audio-off", sound.reason ?: "Sound cannot be set on this computer."))
    val rows = mutableListOf<CatalogItem>()
    sound.volume?.let { volume ->
        rows += SliderItem(
            "volume", "Volume", state.failureOf("volume"), min = 0, max = 100,
            current = state.shown("volume", volume.toString())?.toIntOrNull() ?: volume.toInt(),
            onChange = { _, value -> state.change("volume", value.toString()) { connection.call { setAudioVolume(value.toLong()) } } },
        )
    }
    sound.muted?.let { muted ->
        rows += ToggleItem(
            "mute", "Mute", null, current = muted,
            onToggle = { _, next -> connection.call { setAudioMuted(next) }.orThrow() },
        )
    }
    if (sound.outputs.size > 1) {
        rows += ChoiceItem(
            "output", "Output", state.failureOf("output"),
            options = sound.outputs.map { ChoiceOption(it.id, it.name) },
            current = state.shown("output", sound.outputs.firstOrNull { it.default }?.id),
            onSelect = { _, value -> state.change("output", value) { connection.call { setAudioOutput(value) } } },
        )
    }
    return rows.ifEmpty { listOf(TextBlockItem("audio-none", "This computer does not say what its sound is set to.")) }
}

private suspend fun powerRows(state: PythiaSettingsState): List<CatalogItem> {
    val connection = state.connection
    val load = when (val read = connection.ask { getPerformanceStatus() }) {
        is TypedAnswer.Ok -> read.value
        is TypedAnswer.Other -> return listOf(reasonRow("power-missing", read.answer))
    }
    if (load.powerProfiles.isEmpty()) return listOf(TextBlockItem("power-none", "This computer has no power profiles to choose from."))
    return listOf(
        ChoiceItem(
            "power-profile", "Power profile", state.failureOf("power-profile"),
            options = load.powerProfiles.map { ChoiceOption(it, it.powerProfileName()) },
            current = state.shown("power-profile", load.powerProfile),
            onSelect = { _, value -> state.change("power-profile", value) { connection.call { setPowerProfile(value) } } },
        ),
    )
}

private fun String.powerProfileName(): String = when (this) {
    "power-saver" -> "Power saver"
    else -> replace('-', ' ').replaceFirstChar { it.uppercase() }
}
