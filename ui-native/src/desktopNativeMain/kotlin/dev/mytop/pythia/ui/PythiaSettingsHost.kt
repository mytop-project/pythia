package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.library.settings.CatalogServices
import dev.droidtop.library.settings.DesktopCatalogContext
import dev.droidtop.shell.gamepad.BasicCatalogRendererHost
import dev.droidtop.shell.gamepad.CatalogRendererHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * What the shared Settings renderer asks of Pythia (mytop-ui API.md "Settings catalog", tracker #1002 Design A step A5):
 * the folder and file dialogs are the backend's (`pick_folder`, `pick_file`), and "open this folder" is its `open_path`.
 * Back is the pad's B and sounds are the platform's, as everywhere in Pythia's Gaming Mode.
 */
internal fun pythiaCatalogRendererHost(connection: PythiaConnection, scope: CoroutineScope): CatalogRendererHost {
    val services = object : CatalogServices {
        override fun openFolder(path: String): Boolean {
            scope.launch { connection.call { openPath(path) } }
            return true
        }
    }
    val context = DesktopCatalogContext(hostLocations().dataDir(), services)
    fun picked(answer: Answer): String? =
        (answer as? Answer.Ok)?.fields?.get("value")?.text()?.takeIf(String::isNotEmpty)
    return BasicCatalogRendererHost(
        context,
        pickFolder = { title -> picked(connection.call { pickFolder(title, timeoutMs = 120_000) }) },
        pickFile = { title -> picked(connection.call { pickFile(title, timeoutMs = 120_000) }) },
    )
}

/**
 * Pythia's catalogs read the backend when a screen opens. A change whose call returns later (a choice row's pick) is
 * shown at once as chosen, and the screen is read again when the backend has answered ([changes] is each screen's
 * `live`).
 */
internal class PythiaSettingsState(val connection: PythiaConnection, private val scope: CoroutineScope) {
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> get() = _changes
    private val chosen = HashMap<String, String>()
    private var lastFailure: Pair<String, String>? = null

    /** Calls the backend for [id] without waiting; the row shows [value] until the screen is read again. */
    fun change(id: String, value: String, call: suspend () -> Answer) {
        chosen[id] = value
        scope.launch {
            val answer = call()
            chosen.remove(id)
            lastFailure = answer.failure()?.let { id to it }
            _changes.value++
        }
    }

    /** The value [id] shows: the one just chosen while its call runs, else [read]. */
    fun shown(id: String, read: String?): String? = chosen[id] ?: read

    /** Why the last change of [id] did not take, once. */
    fun failureOf(id: String): String? = lastFailure?.takeIf { it.first == id }?.second

    /** Re-reads every live screen (after a change made in a dialog or another row). */
    fun changed() {
        _changes.value++
    }
}

/** The words a call's answer ends a row's action with. */
internal fun Answer.line(done: String): String = when (this) {
    is Answer.Ok -> fields["message"]?.text()?.takeIf(String::isNotBlank) ?: done
    is Answer.Unavailable -> message
    is Answer.Error -> message
    is Answer.Pending -> "Working…"
}

/** Why the answer is not ok, or null when it is. */
internal fun Answer.failure(): String? = when (this) {
    is Answer.Ok -> null
    is Answer.Unavailable -> message
    is Answer.Error -> message
    is Answer.Pending -> null
}

/** Throws the answer's reason when it is not ok, for rows whose callback has no outcome line (the renderer shows it). */
internal fun Answer.orThrow(): Answer = also { answer -> answer.failure()?.let { throw IllegalStateException(it) } }
