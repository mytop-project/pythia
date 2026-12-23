package dev.mytop.pythia.ui

import dev.droidtop.library.settings.ActionItem
import dev.droidtop.library.settings.CatalogGroup
import dev.droidtop.library.settings.CatalogItem
import dev.droidtop.library.settings.CatalogScreen
import dev.droidtop.library.settings.TextBlockItem
import dev.droidtop.library.settings.ToggleItem
import dev.droidtop.shell.gamepad.GamingNetwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray

/*
 * Network in Pythia's Settings (tracker #1002, the Settings categories screen parity found missing against OniiDroid's
 * "Network", id pref-gaming-internet): how this computer is connected now (the same reading the status cluster and the
 * Quick Menu's Connections use), the downloaders Pythia fetches games with, and game transfer between computers as
 * the backend states it (get_transfer_settings). Pythia keeps no download limit, so none is offered here.
 */

/** How this computer reaches out: its connection, the downloaders, and moving games between computers. */
internal fun networkScreen(state: PythiaSettingsState) = CatalogScreen("pythia.network", "Network", live = state.changes, groups = { _ ->
    listOf(
        CatalogGroup("connection", "Connection", listOf(connectionRow())),
        CatalogGroup("downloaders", "Downloaders", downloaderRows(state)),
        CatalogGroup("transfer", "Between computers", transferRows(state)),
    )
})

private suspend fun connectionRow(): CatalogItem {
    val network = withContext(Dispatchers.Default) { readPythiaNetworkStatus() }
    val value = when (network?.kind) {
        null -> "Not known on this computer"
        GamingNetwork.WIFI -> network.wifiLevel?.let { "Wi-Fi, signal $it of 4" } ?: "Wi-Fi"
        GamingNetwork.ETHERNET -> "Wired"
        GamingNetwork.CELLULAR -> "Mobile data"
        GamingNetwork.NONE -> "Not connected"
    }
    return ActionItem("connection", "This computer", "Wi-Fi and wired networks are set in the system's own settings.", value = value)
}

/** The downloader plugins, each on or off (the same switch as its row under Library > Plugins). */
private suspend fun downloaderRows(state: PythiaSettingsState): List<CatalogItem> {
    val connection = state.connection
    val read = connection.call { getDownloaderPlugins() }
    val rows = read.rows("value").map { plugin ->
        val id = plugin["id"]?.text().orEmpty()
        val platforms = (plugin["platforms"] as? JsonArray).orEmpty().map { it.text() }.filter(String::isNotBlank)
        val how = if (plugin["headless"].flag() == true) "Downloads on its own" else "Opens its own window to download"
        ToggleItem(
            "downloader-$id",
            plugin["display_name"]?.text()?.takeIf(String::isNotBlank) ?: id,
            listOfNotNull(how, platforms.joinToString(", ").ifBlank { null }).joinToString(" · "),
            current = plugin["enabled"].flag() != false,
            onToggle = { _, on -> connection.call { setPluginEnabled(id, on) }.orThrow().also { state.changed() } },
        )
    }
    return rows.ifEmpty {
        listOf(if (read.failure() != null) reasonRow("downloaders-missing", read) else TextBlockItem("downloaders-none", "No downloader is installed."))
    }
}

private suspend fun transferRows(state: PythiaSettingsState): List<CatalogItem> {
    val read = state.connection.call { getTransferSettings() }
    return listOf(
        read.failure()?.let { TextBlockItem("transfer-reason", it) }
            ?: TextBlockItem("transfer-line", read.okFields?.get("message")?.text()?.takeIf(String::isNotBlank) ?: "Games can be moved between paired computers."),
    )
}
