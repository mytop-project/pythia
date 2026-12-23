package dev.mytop.pythia.ui

import androidx.compose.runtime.mutableStateMapOf
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.library.LibraryEntry
import dev.droidtop.library.LibraryEntryKind
import dev.droidtop.shell.gamepad.host.GamingBios
import dev.droidtop.shell.gamepad.host.GamingBiosFile
import dev.droidtop.shell.gamepad.host.GamingBiosFolder
import dev.droidtop.shell.gamepad.host.GamingBiosState
import dev.droidtop.shell.gamepad.host.GamingEmulator
import dev.droidtop.shell.gamepad.host.GamingEmulators
import dev.droidtop.shell.gamepad.host.GamingSystemBios
import dev.droidtop.shell.gamepad.host.GamingSystemEmulators
import dev.droidtop.shell.gamepad.host.GamingSystems
import dev.mytop.pythia.ui.backend.PythiaBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Pythia's answers for Retro Games (mytop-ui API.md "Retro Games", mytop-project/tracker#1002 Design B step B4): a card
 * the backend marks `retro` is a retro game (the shared record's kind CONSOLE_ROM and its first system, see
 * [Card.toLibraryEntry]), system names and emulator choices come from `get_system_emulators`/`set_system_emulator`,
 * and firmware from `get_bios_status`.
 */
internal class PythiaGamingSystems(private val connection: PythiaConnection, scope: CoroutineScope) : GamingSystems {
    /** System names the backend gave, by id; Compose state, so the Retro Games tabs pick them up when they arrive. */
    private val names = mutableStateMapOf<String, String>()

    init {
        scope.launch {
            connection.state
                .map { state -> state.retroSystemIds() }
                .distinctUntilChanged()
                .collectLatest { ids -> if (ids.any { it !in names }) learnNames() }
        }
    }

    override fun isRetro(entry: LibraryEntry): Boolean = entry.kind == LibraryEntryKind.CONSOLE_ROM

    override fun systemName(systemId: String): String = names[systemId] ?: systemId

    override val emulators: GamingEmulators = PythiaGamingEmulators(connection) { id, name -> names[id] = name }

    override val bios: GamingBios = PythiaGamingBios(connection)

    private suspend fun learnNames() {
        connection.typed { getSystemEmulators("") }?.systems?.forEach { names[it.id] = it.name }
    }

    private fun PythiaState.retroSystemIds(): Set<String> =
        ((this as? PythiaState.Ready)?.games as? TypedAnswer.Ok)?.value?.games
            ?.filter { it.retro == true }
            ?.mapNotNullTo(HashSet()) { it.systems.firstOrNull() }
            .orEmpty()
}

private class PythiaGamingEmulators(
    private val connection: PythiaConnection,
    private val learned: (id: String, name: String) -> Unit,
) : GamingEmulators {
    override suspend fun forSystem(systemId: String): GamingSystemEmulators? {
        val row = connection.typed { getSystemEmulators(systemId) }?.systems?.firstOrNull { it.id == systemId } ?: return null
        learned(row.id, row.name)
        return GamingSystemEmulators(
            systemId = row.id,
            chosen = row.chosen,
            chosenByPerson = row.chosenByPerson,
            ready = row.ready,
            choices = row.choices.map { GamingEmulator(it.id, it.name, it.installed, it.default, it.installHint) },
        )
    }

    // An empty choice goes back to the default (schema: set_system_emulator).
    override suspend fun choose(systemId: String, emulatorId: String?): Answer =
        connection.call { setSystemEmulator(systemId, emulatorId ?: "") }
}

private class PythiaGamingBios(private val connection: PythiaConnection) : GamingBios {
    override suspend fun forSystem(systemId: String): GamingSystemBios? {
        val row = connection.typed { getBiosStatus(systemId) }?.systems?.firstOrNull { it.id == systemId } ?: return null
        if (row.files.isEmpty()) return null
        return GamingSystemBios(
            systemId = row.id,
            name = row.name,
            ready = row.ready,
            files = row.files.map { GamingBiosFile(it.file, biosState(it.state), it.found) },
        )
    }

    override suspend fun searchFolders(): List<GamingBiosFolder> =
        connection.typed { getBiosStatus("") }?.searchDirs?.map { GamingBiosFolder(it.path, it.present) }.orEmpty()

    private fun biosState(state: String): GamingBiosState = when (state) {
        "ok" -> GamingBiosState.OK
        "missing" -> GamingBiosState.MISSING
        "wrong_checksum" -> GamingBiosState.WRONG_CHECKSUM
        else -> GamingBiosState.UNCHECKED
    }
}

/** A typed call's value, or null when Pythia answered anything but ok (or the connection changed under it). */
private suspend fun <T> PythiaConnection.typed(action: suspend PythiaBackend.() -> TypedAnswer<T>): T? {
    var result: TypedAnswer<T>? = null
    val answer = call { action().also { result = it }.asAnswer() }
    if (answer !is Answer.Ok) return null
    return (result as? TypedAnswer.Ok)?.value
}
