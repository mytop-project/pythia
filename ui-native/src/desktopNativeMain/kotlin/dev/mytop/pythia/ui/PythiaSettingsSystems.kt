package dev.mytop.pythia.ui

import dev.droidtop.library.settings.ActionItem
import dev.droidtop.library.settings.CatalogGroup
import dev.droidtop.library.settings.CatalogItem
import dev.droidtop.library.settings.CatalogScreen
import dev.droidtop.library.settings.ChoiceItem
import dev.droidtop.library.settings.ChoiceOption
import dev.droidtop.library.settings.NestedScreenItem
import dev.droidtop.library.settings.TextBlockItem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/*
 * Console systems in Pythia's Settings (tracker #1002, Design A's "Emulators, Console systems" row and Design B): the
 * emulator each system plays with, its BIOS files and the ROM folders, over the backend's get_system_emulators,
 * set_system_emulator, get_bios_status and get_rom_folders. It sits under Library, where OniiDroid keeps its Console
 * systems. Nothing here keeps a setting of its own.
 */

private fun JsonObject.list(name: String): List<JsonObject> = (get(name) as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

private fun JsonObject.str(name: String): String? = get(name)?.text()?.takeIf(String::isNotBlank)

private fun JsonObject.int(name: String): Int = str(name)?.toIntOrNull() ?: 0

/** The emulator a system plays with, in a few words: the chosen one, else what is missing. */
private fun emulatorLine(system: JsonObject): String {
    val choices = system.list("choices")
    val chosen = system.str("chosen")?.let { id -> choices.firstOrNull { it.str("id") == id } }
    return when {
        chosen == null -> "No emulator for it is installed"
        chosen["installed"].flag() == false -> "${chosen.str("name") ?: chosen.str("id")} (not installed)"
        system["chosen_by_person"].flag() == true -> chosen.str("name") ?: chosen.str("id").orEmpty()
        else -> "${chosen.str("name") ?: chosen.str("id")} (default)"
    }
}

/** Console systems: one row per system the library has ROMs of, then the ROM folders and the BIOS files. */
internal fun consoleSystemsScreen(state: PythiaSettingsState) = CatalogScreen("pythia.systems", "Console systems", live = state.changes, groups = { _ ->
    val connection = state.connection
    val emulators = connection.call { getSystemEmulators("").asAnswer() }
    val folders = connection.call { getRomFolders().asAnswer() }
    val systems = emulators.rows("systems").map { system ->
        val id = system.str("id").orEmpty()
        val name = system.str("name") ?: id
        NestedScreenItem("system-$id", name, emulatorLine(system), inline = consoleSystemScreen(state, id, name))
    }
    val folderRows = folders.rows("folders").map { folder ->
        val path = folder.str("path").orEmpty()
        val held = folder.list("systems")
        val roms = held.sumOf { it.int("roms") }
        val words = listOfNotNull(
            if (held.isEmpty()) "No systems in it" else "${held.size} systems, $roms ROMs",
            "ES-DE's ROM folder".takeIf { folder["default"].flag() == true },
            "Not on this computer now".takeIf { folder["present"].flag() == false },
        )
        if (folder["present"].flag() == false) {
            ActionItem("rom-folder-$path", path, words.joinToString(" · "))
        } else {
            ActionItem("rom-folder-$path", path, words.joinToString(" · "), run = { context -> context.services.openFolder(path) })
        }
    }
    listOf(
        CatalogGroup(
            "systems", "Systems",
            systems.ifEmpty {
                listOf(
                    if (emulators.failure() != null) reasonRow("systems-missing", emulators)
                    else TextBlockItem("systems-none", "No ROMs yet. Add a ROMs folder in Library and the systems it holds show here."),
                )
            },
        ),
        CatalogGroup(
            "rom-folders", "ROM folders",
            folderRows.ifEmpty { listOf(if (folders.failure() != null) reasonRow("rom-folders-missing", folders) else TextBlockItem("rom-folders-none", "No ROM folders.")) },
        ),
        CatalogGroup(
            "bios", null,
            listOf(NestedScreenItem("bios", "BIOS files", "What each system needs and what was found", inline = biosScreen(state, "", "BIOS files"))),
        ),
    )
})

/** One system: the emulator it plays with (or the default) and its BIOS files. */
private fun consoleSystemScreen(state: PythiaSettingsState, id: String, name: String) = CatalogScreen("pythia.system", name, live = state.changes, groups = { _ ->
    val connection = state.connection
    val read = connection.call { getSystemEmulators(id).asAnswer() }
    val system = read.rows("systems").firstOrNull { it.str("id") == id }
    val items = mutableListOf<CatalogItem>()
    if (system == null) {
        items += if (read.failure() != null) reasonRow("emulator-missing", read) else TextBlockItem("emulator-none", "Pythia knows no emulator for $name.")
    } else {
        val choices = system.list("choices")
        val default = choices.firstOrNull { it["default"].flag() == true }
        val options = listOf(ChoiceOption("", "Default" + (default?.str("name")?.let { " ($it)" } ?: ""))) + choices.map { choice ->
            val label = choice.str("name") ?: choice.str("id").orEmpty()
            ChoiceOption(choice.str("id").orEmpty(), if (choice["installed"].flag() == false) "$label (not installed)" else label)
        }
        val current = if (system["chosen_by_person"].flag() == true) system.str("chosen").orEmpty() else ""
        items += ChoiceItem(
            "emulator", "Emulator", state.failureOf("emulator-$id") ?: emulatorLine(system),
            options = options, current = state.shown("emulator-$id", current),
            onSelect = { _, value -> state.change("emulator-$id", value) { connection.call { setSystemEmulator(id, value) } } },
        )
        val chosen = system.str("chosen")?.let { chosenId -> choices.firstOrNull { it.str("id") == chosenId } }
        chosen?.takeIf { it["installed"].flag() == false }?.str("install_hint")?.let { hint ->
            items += TextBlockItem("install-hint", hint)
        }
    }
    listOf(
        CatalogGroup("emulator", null, items),
        CatalogGroup("bios", null, listOf(NestedScreenItem("bios-$id", "BIOS files", null, inline = biosScreen(state, id, "BIOS files: $name")))),
    )
})

private fun biosStateWords(state: String?): String = when (state) {
    "ok" -> "Found"
    "missing" -> "Missing"
    "wrong_checksum" -> "Found, but not the expected file"
    else -> "Found, not checked"
}

/** BIOS files: for one system ([system] not empty) or every system, what is needed and where it was found. */
private fun biosScreen(state: PythiaSettingsState, system: String, title: String) = CatalogScreen("pythia.bios", title, live = state.changes, groups = { _ ->
    val connection = state.connection
    val read = connection.call { getBiosStatus(system).asAnswer() }
    val systems = read.rows("systems")
    val groups = systems.map { entry ->
        val id = entry.str("id").orEmpty()
        val files = entry.list("files").map { file ->
            val name = file.str("file").orEmpty()
            ActionItem("bios-$id-$name", name, file.str("found"), value = biosStateWords(file.str("state")))
        }
        val summary = if (entry["ready"].flag() == true) "Ready" else "${entry.int("present")} of ${entry.int("needed")} found"
        CatalogGroup(
            "bios-$id", if (system.isEmpty()) "${entry.str("name") ?: id} · $summary" else summary,
            files.ifEmpty { listOf(TextBlockItem("bios-$id-none", "This system needs no BIOS files.")) },
        )
    }
    val dirs = read.okFields?.let { fields -> (fields["search_dirs"] as? JsonArray)?.mapNotNull { it as? JsonObject } }.orEmpty().map { dir ->
        val path = dir.str("path").orEmpty()
        ActionItem("bios-dir-$path", path, if (dir["present"].flag() == false) "Not on this computer now" else null)
    }
    groups.ifEmpty {
        listOf(
            CatalogGroup(
                "bios-none", null,
                listOf(if (read.failure() != null) reasonRow("bios-missing", read) else TextBlockItem("bios-none", "No system the library has needs BIOS files.")),
            ),
        )
    } + listOfNotNull(dirs.takeIf { it.isNotEmpty() }?.let { CatalogGroup("bios-dirs", "Looked for in", it) })
})
