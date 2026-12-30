package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.library.settings.CatalogGroup
import dev.droidtop.library.settings.CatalogItem
import dev.droidtop.library.settings.CatalogPage
import dev.droidtop.library.settings.CatalogScreen
import dev.droidtop.library.settings.NestedScreenItem
import dev.droidtop.library.settings.PageHeader
import dev.droidtop.library.settings.PluginFeatureCard
import dev.droidtop.library.settings.StatusMark
import dev.droidtop.library.settings.TextBlockItem
import dev.droidtop.library.settings.ToggleItem

/** Observations for the native empty-library keyboard walk, not another renderer. */
internal class PluginCatalogWalk(val listReady: () -> Unit, val detailReady: () -> Unit, val detailBack: () -> Unit)

/** Same installed-plugin catalog in Settings and the compact Quick Menu. No plugin-owned UI or guessed tile. */
internal fun pluginsScreen(state: PythiaSettingsState, walk: PluginCatalogWalk? = null) = CatalogScreen(
    "pythia.plugins", "Plugins", live = state.changes, groups = groups@{ _ ->
        val answer = state.connection.call { getAllPlugins() }
        if (answer !is Answer.Ok) return@groups listOf(CatalogGroup("unavailable", null, listOf(reasonRow("plugins-unavailable", answer))))
        val inventory = pluginInventory(answer.rows("value"))
        if (inventory.isEmpty()) return@groups listOf(CatalogGroup("empty", null, listOf(TextBlockItem("plugins-none", "No registered plugins were reported."))))
        walk?.listReady?.invoke()
        listOf(CatalogGroup("installed", "Installed plugins", inventory.map { plugin ->
            PluginFeatureCard.row(
                pluginId = plugin.id, name = plugin.name, statusWord = plugin.status,
                mark = StatusMark.ATTENTION.takeIf { plugin.identityConflict || plugin.enabled == null },
                lastTileState = null, iconFile = null, panel = pluginDetail(state, plugin.id, plugin.name, walk),
                tileStateUsable = false,
            )
        }))
    },
)

/** The actual Linux host has no enforced Rainbow per-plugin grants. Do not render simulated controls. */
internal fun pluginPermissionsScreen() = CatalogScreen(
    "permissions", "Permissions", groups = { _ ->
        listOf(CatalogGroup("plugin-permissions", "Plugin permissions", listOf(
            TextBlockItem("permission-support", "This build cannot review or enforce individual plugin permissions. Python plugins run in Pythia's process with its account access; turning off features is not an isolation boundary."),
            TextBlockItem("plugin-settings-location", "Plugin origins and available feature settings are under Plugins in Settings."),
        )))
    },
)

private fun pluginDetail(state: PythiaSettingsState, id: String, previousName: String, walk: PluginCatalogWalk?) = CatalogScreen(
    "pythia.plugin.$id", previousName, panel = true, live = state.changes, onLeave = walk?.detailBack, groups = groups@{ _ ->
        val connection = state.connection
        val answer = connection.call { getAllPlugins() }
        if (answer !is Answer.Ok) return@groups listOf(CatalogGroup("unavailable", null, listOf(reasonRow("plugin-unavailable", answer))))
        val plugin = pluginInventory(answer.rows("value")).singleOrNull { it.id == id }
            ?: return@groups listOf(CatalogGroup("gone", null, listOf(TextBlockItem("plugin-gone", "This plugin is no longer registered."))))
        walk?.detailReady?.invoke()
        val rows = mutableListOf<CatalogItem>()
        if (plugin.identityConflict) {
            rows += TextBlockItem("identity-conflict", "More than one installed plugin uses this identity. Pythia cannot select one safely, so its actions are unavailable.")
        } else {
            val facts = listOfNotNull(
                listOfNotNull(plugin.origin, plugin.version?.let { "v$it" }).joinToString(" · ").ifBlank { null },
                plugin.author?.let { "Author: $it" },
                plugin.categories.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.replaceFirstChar(Char::uppercase) }?.let { "Types: $it" },
            )
            if (facts.isNotEmpty()) rows += TextBlockItem("plugin-metadata", facts.joinToString("\n"))
            if (plugin.canChangeEnablement) rows += ToggleItem(
                "feature-enabled", "Use plugin",
                current = plugin.enabled == true,
                onToggle = { _, on -> connection.call { setPluginEnabled(id, on) }.orThrow().also { state.changed() } },
            )
            // Only an existing authoritative account record admits the same central account page.
            if ("library" in plugin.categories) {
                val accounts = connection.call { getAccountPlugins() }
                val account = accounts.rows("value").singleOrNull { it["id"]?.text() == id }
                if (accounts is Answer.Ok && account != null && account["identity_conflict"].flag() != true) {
                    rows += NestedScreenItem("account", "Account & Credentials", "Open this provider's account settings", inline = sourceScreen(state, id, plugin.name))
                } else if (accounts !is Answer.Ok) {
                    rows += TextBlockItem("account-unavailable", "Account information could not be read.")
                }
            }
        }
        rows += NestedScreenItem("permissions", "Permissions", "Individual plugin permission controls are not available in this build", inline = pluginPermissionsScreen())
        CatalogPage(
            header = PageHeader(plugin.name, byline = plugin.status),
            groups = listOf(CatalogGroup("details", null, rows)),
        ).asGroups()
    },
)
