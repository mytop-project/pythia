package dev.mytop.pythia.ui

import dev.droidtop.library.settings.ActionItem
import dev.droidtop.library.settings.AsyncActionItem
import dev.droidtop.library.settings.CatalogGroup
import dev.droidtop.library.settings.CatalogIcon
import dev.droidtop.library.settings.CatalogItem
import dev.droidtop.library.settings.CatalogScreen
import dev.droidtop.library.settings.FolderPickItem
import dev.droidtop.library.settings.NestedScreenItem
import dev.droidtop.library.settings.TextBlockItem
import dev.droidtop.library.settings.TextInputItem
import dev.droidtop.library.settings.ToggleItem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/*
 * The library side of Pythia's Settings catalogs (tracker #1002, Design A step A5): Folders, Game sources, Plugins and
 * Save backups, over the backend ops the old pages used. See PythiaSettingsCatalog.kt for the root.
 */

/** Library: the games and ROMs folders Pythia scans and adding one, then Console systems, Plugins and Save backups. */
internal fun foldersScreen(state: PythiaSettingsState) = CatalogScreen("pythia.library", "Library", live = state.changes, groups = { _ ->
    val connection = state.connection
    val read = connection.call { getLibraryFolders() }
    val add = listOf<CatalogItem>(
        FolderPickItem("add-games-folder", "Add a games folder", "Games in it are added; ones Pythia is unsure of wait in Review.") { _, folder ->
            connection.call { addLibraryFolder(folder.value, "games") }.line("Folder added. Games are being scanned.").also { state.changed() }
        },
        FolderPickItem("add-roms-folder", "Add a ROMs folder", "Console ROMs, in one folder per system as ES-DE keeps them.") { _, folder ->
            connection.call { addLibraryFolder(folder.value, "roms") }.line("ROMs folder added.").also { state.changed() }
        },
    )
    val folders = read.rows("folders").map { folder ->
        val path = folder["path"]?.text().orEmpty()
        val kind = folder["kind"]?.text().orEmpty()
        val kindName = if (kind == "roms") "ROMs" else "Games"
        val present = folder["present"].flag() != false
        val subtitle = listOfNotNull(kindName, "Not on this computer now".takeIf { !present }).joinToString(" · ")
        if (folder["default"].flag() == true) {
            ActionItem("folder-$kind-$path", path, "$kindName · ES-DE's ROM folder, scanned while no ROMs folder is added")
        } else {
            NestedScreenItem("folder-$kind-$path", path, subtitle, inline = folderScreen(state, path, kind, kindName))
        }
    }
    val minutes = read.okFields?.get("scan_minutes")?.text()?.takeIf(String::isNotBlank)
    listOfNotNull(
        CatalogGroup("add", null, add),
        CatalogGroup(
            "folders", "Folders",
            folders.ifEmpty { listOf(if (read.failure() != null) reasonRow("folders-missing", read) else TextBlockItem("folders-none", "No folders yet.")) },
        ),
        minutes?.let { CatalogGroup("schedule", null, listOf(TextBlockItem("scan-minutes", "Folders are scanned again every $it minutes."))) },
        CatalogGroup(
            "library-pages", "More",
            listOf(
                NestedScreenItem("console-systems", "Console systems", "Emulators, BIOS files and ROM folders", inline = consoleSystemsScreen(state), icon = CatalogIcon.CONSOLE_SYSTEMS),
                NestedScreenItem("plugins", "Plugins", "What Pythia can read, run and download", inline = pluginsScreen(state), icon = CatalogIcon.INTEGRATIONS),
                NestedScreenItem("saves", "Save backups", "Copies of saves kept on this computer", inline = saveBackupsScreen(state), icon = CatalogIcon.DATA),
            ),
        ),
    )
})

private fun folderScreen(state: PythiaSettingsState, path: String, kind: String, kindName: String) =
    CatalogScreen("pythia.folder", path, subtitle = kindName, groups = { _ ->
        val connection = state.connection
        listOf(
            CatalogGroup(
                "folder", null,
                listOfNotNull(
                    AsyncActionItem(
                        "scan-folder", "Scan now",
                        run = { _, _ -> connection.call { startScan(path) }.line("Scanning. Progress shows on Downloads.") },
                    ).takeIf { kind != "roms" },
                    ActionItem("open-folder", "Open the folder", run = { context -> context.services.openFolder(path) }),
                    AsyncActionItem(
                        "remove-folder", "Stop tracking this folder", "Nothing in it is touched, and its games stay.",
                        confirmTitle = "Stop tracking $path?",
                        run = { _, _ ->
                            connection.call { removeLibraryFolder(path, kind) }.line("No longer tracked.").also { state.changed() }
                        },
                    ),
                ),
            ),
        )
    })

/** Store accounts (the game sources that sign in) and syncing the games they own. */
internal fun sourcesScreen(state: PythiaSettingsState) = CatalogScreen("pythia.sources", "Accounts", live = state.changes, groups = { _ ->
    val connection = state.connection
    val read = connection.call { getAccountPlugins() }
    val records = read.rows("value")
    val sources = records.map { source ->
        val id = source["id"]?.text().orEmpty()
        val name = source["display_name"]?.text()?.takeIf(String::isNotBlank) ?: id
        val connected = source["connected"].flag()
        NestedScreenItem(
            "source-$id", name,
            when {
                source["identity_conflict"].flag() == true -> "Provider identity conflict"
                connected == true -> "Sign-in available"
                connected == false -> "No sign-in reported"
                else -> "Its state could not be read"
            },
            inline = sourceScreen(state, id, name),
        )
    }
    listOfNotNull(
        if (records.any { it["connected"].flag() == true && it["bulk_sync"].flag() == true && it["identity_conflict"].flag() != true }) CatalogGroup(
            "sync", null,
            listOf(
                AsyncActionItem(
                    "sync-all", "Sync every connected source", "Adds the games each account owns.",
                    run = { _, _ -> connection.call { syncAllAccounts(timeoutMs = 600_000L) }.line("Syncing. Progress shows on Downloads.") },
                ),
            ),
        ) else null,
        CatalogGroup(
            "sources", "Accounts",
            sources.ifEmpty { listOf(if (read.failure() != null) reasonRow("sources-missing", read) else TextBlockItem("sources-none", "No game source signs in.")) },
        ),
    )
})

private fun sourceScreen(state: PythiaSettingsState, id: String, name: String) =
    CatalogScreen("pythia.source.$id", name, live = state.changes, groups = groups@{ _ ->
        val connection = state.connection
        // Resolve the current host record again after a save, removal or registry change.
        val read = connection.call { getAccountPlugins() }
        val source = read.rows("value").singleOrNull { it["id"]?.text() == id }
            ?: return@groups listOf(CatalogGroup("account-unavailable", null, listOf(
                if (read.failure() != null) reasonRow("account-missing", read)
                else TextBlockItem("account-gone", "This account is no longer available."),
            )))
        val copies = accountCopyPresentation(source)
        if (copies.identityConflict) return@groups listOf(CatalogGroup("account-conflict", null, listOf(
            TextBlockItem("account-conflict-details", copies.description),
        )))
        val browser = source["browser"] as? JsonObject
        val items = mutableListOf<CatalogItem>(TextBlockItem("credential-copies", copies.description))
        if (browser != null) {
            items += AsyncActionItem(
                "browser-sign-in", "Sign in in the browser", "$name's own page opens; sign in there.",
                run = { _, _ -> connection.call { openAccountLogin(id) }.line("Signed in? Paste what the page shows below.") },
            )
            items += TextInputItem(
                "browser-paste", "Paste what the page shows",
                browser["paste"]?.text()?.takeIf(String::isNotBlank),
                value = "", secret = true,
                onChange = { _, text ->
                    if (text.isNotBlank()) connection.call { finishAccountConnect(id, text) }.orThrow().also { state.changed() }
                },
            )
        } else {
            (source["fields"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.forEach { field ->
                val key = field["key"]?.text().orEmpty()
                items += TextInputItem(
                    "field-$key", field["label"]?.text()?.takeIf(String::isNotBlank) ?: key, null,
                    value = "", secret = field["secret"].flag() == true,
                    onChange = { _, text -> connection.call { setAccountCredential(id, key, text) }.orThrow().also { state.changed() } },
                )
            }
        }
        if (source["connected"].flag() == true && source["bulk_sync"].flag() == true) {
            items += AsyncActionItem(
                "sync", "Sync owned games",
                run = { _, _ -> connection.call { syncAccount(id) }.line("Syncing. Progress shows on Downloads.") },
            )
        }
        if (copies.canRemoveLocalCopy) {
            items += AsyncActionItem(
                "forget", "Remove this computer's saved copy", "Other synced copies or provider sessions may remain.",
                confirmTitle = "Remove only the local saved copy for $name?",
                run = { _, _ ->
                    connection.call { clearLocalAccountCredentials(id) }
                        .line("No local saved copy remains. This does not revoke the account with the provider.")
                        .also { state.changed() }
                },
            )
        }
        listOf(CatalogGroup("source", null, items))
    })

/** Every plugin, on or off, by category. */
internal fun pluginsScreen(state: PythiaSettingsState) = CatalogScreen("pythia.plugins", "Plugins", live = state.changes, groups = groups@{ _ ->
    val connection = state.connection
    val read = connection.call { getAllPlugins() }
    val plugins = read.rows("value")
    if (plugins.isEmpty()) return@groups listOf(CatalogGroup("plugins", null, listOf(reasonRow("plugins-missing", read))))
    plugins.groupBy { plugin -> (plugin["categories"] as? JsonArray)?.firstOrNull()?.text()?.takeIf(String::isNotBlank) ?: "other" }
        .entries.sortedBy { it.key }
        .map { (category, members) ->
            CatalogGroup(
                "plugins-$category", category.replaceFirstChar { it.uppercase() },
                members.map { plugin ->
                    val id = plugin["id"]?.text().orEmpty()
                    ToggleItem(
                        "plugin-$id",
                        plugin["display_name"]?.text()?.takeIf(String::isNotBlank) ?: id,
                        listOf(plugin["version"]?.text().orEmpty(), plugin["author"]?.text().orEmpty(), plugin["origin"]?.text().orEmpty())
                            .filter(String::isNotBlank).joinToString(" · ").ifBlank { null },
                        current = plugin["enabled"].flag() != false,
                        onToggle = { _, on -> connection.call { setPluginEnabled(id, on) }.orThrow() },
                    )
                },
            )
        }
})

/** The copies of saves kept on this computer, restoring one, and backing up now. */
internal fun saveBackupsScreen(state: PythiaSettingsState) = CatalogScreen("pythia.saves", "Save backups", live = state.changes, groups = { _ ->
    val connection = state.connection
    val read = connection.call { getSaveBackups(timeoutMs = 120_000L) }
    val copies = read.rows("backups").mapIndexed { index, copy ->
        val title = copy["game"]?.text().orEmpty()
        NestedScreenItem(
            "backup-$index", title,
            listOf(copy["system"]?.text().orEmpty(), copy["last_snapshot"]?.text().orEmpty(), copy["size"]?.text().orEmpty())
                .filter(String::isNotBlank).joinToString(" · "),
            inline = backupScreen(state, copy, title),
        )
    }
    listOf(
        CatalogGroup(
            "now", null,
            listOf(
                AsyncActionItem(
                    "back-up-now", "Back up saves now", "Keeps a copy of the saves of every game on this computer whose save place is known.",
                    run = { _, _ -> connection.call { backUpSavesNow(timeoutMs = 600_000L) }.line("Backed up.").also { state.changed() } },
                ),
            ),
        ),
        CatalogGroup(
            "copies", "Kept copies",
            copies.ifEmpty { listOf(if (read.failure() != null) reasonRow("backups-missing", read) else TextBlockItem("backups-none", "No copies kept yet.")) },
        ),
    )
})

private fun backupScreen(state: PythiaSettingsState, copy: JsonObject, title: String) =
    CatalogScreen("pythia.backup", title, subtitle = copy["system"]?.text(), groups = { _ ->
        val connection = state.connection
        val key = copy["key"]?.text().orEmpty()
        val path = copy["path"]?.text().orEmpty()
        val gameTitle = copy["title"]?.text().orEmpty()
        listOf(
            CatalogGroup(
                "backup", null,
                listOf(
                    ActionItem("state", "State", value = copy["state"]?.text()),
                    AsyncActionItem(
                        "restore", "Restore this copy", "What the game has now is kept as this computer's own copy first.",
                        confirmTitle = "Restore this copy of $title?",
                        run = { _, _ -> connection.call { restoreSaveCopy(key, path, gameTitle) }.line("Restored.").also { state.changed() } },
                    ),
                    ActionItem("open", "Open the folder", run = { context -> context.services.openFolder(path) }),
                ),
            ),
        )
    })
