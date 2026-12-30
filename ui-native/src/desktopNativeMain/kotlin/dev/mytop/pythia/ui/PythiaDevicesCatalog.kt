package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.library.settings.AsyncActionItem
import dev.droidtop.library.settings.CatalogGroup
import dev.droidtop.library.settings.CatalogItem
import dev.droidtop.library.settings.CatalogScreen
import dev.droidtop.library.settings.NestedScreenItem
import dev.droidtop.library.settings.TextBlockItem
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

private data class DevicesSnapshot(
    val capability: DesktopWatchCapability,
    val devices: List<DesktopWatchDevice>?,
    val inventory: Answer,
)

private suspend fun PythiaConnection.readDesktopDevices(): DevicesSnapshot {
    val capability = desktopWatchCapability(call { getAgentStatus() })
    val inventory = call { getHandhelds() }
    return DevicesSnapshot(capability, desktopWatchDevices(inventory, capability), inventory)
}

/** The real paired-device store, shared Settings renderer, no parallel permission storage. */
internal class PythiaDevicesCatalog(private val state: PythiaSettingsState) {
    private val live = combine(
        state.changes,
        state.connection.viewRevisions.map { it["handheldsChanged"] to it["modesChanged"] }.distinctUntilChanged(),
    ) { changed, events -> changed to events }

    fun root() = CatalogScreen("pythia.devices", "Devices", live = live, groups = { _ ->
        val snapshot = state.connection.readDesktopDevices()
        val rows = snapshot.devices?.map { device ->
            NestedScreenItem(
                "device-${device.id}", device.displayName, device.status,
                inline = detail(device.id, device.displayName), summaryShown = true,
            )
        }
        listOf(
            CatalogGroup("host", "Desktop streaming", listOf(
                TextBlockItem("host-capability", snapshot.capability.label),
                TextBlockItem("consent", "Game launch permission does not give a paired device access to the whole desktop."),
            )),
            CatalogGroup("paired", "Paired devices", when {
                rows == null -> listOf(TextBlockItem("unavailable", snapshot.inventory.failure()
                    ?: "Pythia did not report a valid paired-device inventory."))
                rows.isEmpty() -> listOf(TextBlockItem("none", "No paired devices."))
                else -> rows
            }),
        )
    })

    private fun detail(id: String, name: String) = CatalogScreen(
        "pythia.device.$id", name, live = live, groups = groups@{ _ ->
            val current = state.connection.readDesktopDevices().devices?.singleOrNull { it.id == id }
                ?: return@groups listOf(CatalogGroup("unavailable", null, listOf(
                    TextBlockItem("missing", "This pairing is no longer available."),
                )))
            val items = mutableListOf<CatalogItem>(
                TextBlockItem("launch", when (current.launch) {
                    true -> "Game launch permission: allowed"
                    false -> "Game launch permission: not allowed"
                    null -> "Game launch permission: unknown"
                }),
                TextBlockItem("desktop", current.status),
                TextBlockItem("reason", current.explanation),
            )
            if (current.canGrant) items += AsyncActionItem(
                "grant", "Allow desktop access", "View and control this whole desktop, and audio where supported.",
                run = { _, _ -> changeConsent(current, true) },
            )
            if (current.canRevoke) items += AsyncActionItem(
                "revoke", "Remove desktop permission", "Remove this pairing's explicit desktop consent.",
                run = { _, _ -> changeConsent(current, false) },
            )
            listOf(CatalogGroup("access", "Streaming access", items))
        },
    )

    private suspend fun changeConsent(reviewed: DesktopWatchDevice, allowed: Boolean): String {
        // Refresh the observed pairing before acting; the native marker also binds the exact generation.
        val current = state.connection.readDesktopDevices().devices?.singleOrNull { it.id == reviewed.id }
        if (current == null || !reviewed.samePair(current) || !(if (allowed) current.canGrant else current.canRevoke)) {
            state.changed()
            return "This pairing or its streaming access has changed. Review it again."
        }
        val answer = state.connection.call { setHandheldDesktopWatch(current.id, allowed, requireNotNull(current.pairedAt)) }
        state.changed()
        if (answer !is Answer.Ok) return answer.line("Could not change desktop consent.")
        val updated = state.connection.readDesktopDevices().devices?.singleOrNull { it.id == current.id }
        if (updated == null || !current.samePair(updated) || updated.marker != allowed) {
            return "The request completed, but the current pairing's consent could not be verified."
        }
        return if (allowed) "Desktop permission allowed for this pairing." else "Desktop permission removed for this pairing."
    }
}
