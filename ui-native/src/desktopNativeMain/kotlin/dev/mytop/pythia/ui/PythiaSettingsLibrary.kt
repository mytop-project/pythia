package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/*
 * The library side of Pythia's Settings catalogs (tracker #1002, Design A step A5): Folders, Game sources, Plugins and
 * Save backups, over the backend ops the old pages used. See PythiaSettingsCatalog.kt for the root.
 */

/** Library: the games and ROMs folders Pythia scans and adding one, then Console systems and Save backups. */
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
        CatalogGroup("schedule", "Scan library", listOfNotNull(
            AsyncActionItem(
                "rescan-library", "Scan tracked folders", "Find games and ROMs in the library folders. Progress shows in Downloads.",
                run = { _, _ ->
                    connection.call { rescanLibrary(timeoutMs = 600_000L) }
                        .line("Library scan finished.").also { state.changed() }
                },
            ),
            minutes?.let { TextBlockItem("scan-minutes", "Folders are scanned again every $it minutes.") },
        )),
        CatalogGroup(
            "library-pages", "More",
            listOf(
                NestedScreenItem("console-systems", "Console systems", "Emulators, BIOS files and ROM folders", inline = consoleSystemsScreen(state), icon = CatalogIcon.CONSOLE_SYSTEMS),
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
/** Library providers register themselves in the plugin registry. Accounts are
 * optional; a local-only provider still belongs in Sources. */
internal fun sourcesScreen(state: PythiaSettingsState) = CatalogScreen("pythia.sources", "Sources", live = state.changes, groups = groups@{ _ ->
    val connection = state.connection
    val read = connection.call { getAllPlugins() }
    if (read !is Answer.Ok) return@groups listOf(CatalogGroup("unavailable", null, listOf(TextBlockItem("sources-unavailable", read.failure() ?: "Reading sources…"))))
    val records = read.rows("value").filter { row ->
        (row["categories"] as? JsonArray).orEmpty().any { it.text() == "library" } &&
            !row["id"]?.text().isNullOrBlank()
    }
    val sources = records.map { source ->
        val id = source["id"]?.text().orEmpty()
        val name = source["display_name"]?.text()?.takeIf(String::isNotBlank) ?: id
        val capabilities = source["source_capabilities"] as? JsonObject
        val summary = when {
            source["identity_conflict"].flag() == true -> "Provider identity conflict"
            source["enabled"].flag() != true -> "Disabled"
            capabilities?.get("local_discovery").flag() == true && capabilities?.get("account").flag() == true -> "Local discovery and account"
            capabilities?.get("local_discovery").flag() == true -> "Local discovery"
            capabilities?.get("account").flag() == true -> "Account provider"
            else -> "Manual identification"
        }
        NestedScreenItem(
            "source-$id", name, summary,
            inline = sourceOverview(state, id, name, source), summaryShown = true,
        )
    }
    listOf(
        CatalogGroup("actions", "Library discovery", listOf(
            AsyncActionItem(
                "scan-sources", "Find installed games", "Ask enabled sources and local launchers for installed games.",
                confirmTitle = "Scan this computer for installed games?",
                run = { _, _ -> connection.call { startStoreScan() }.line("Scan started. Progress shows in Activity.") },
            ),
            NestedScreenItem("manual-game", "Register a game manually", "Choose a folder or archive.", inline = singleGameScreen(state)),
        )),
        CatalogGroup("sources", "Registered sources",
            sources.ifEmpty { listOf(TextBlockItem("sources-none", "No library sources are registered.")) }),
    )
})

private fun sourceOverview(state: PythiaSettingsState, id: String, name: String, source: JsonObject) =
    CatalogScreen("pythia.source-overview.$id", name, live = state.changes, groups = { _ ->
        val capabilities = source["source_capabilities"] as? JsonObject
        val items = mutableListOf<CatalogItem>()
        if (source["identity_conflict"].flag() == true) {
            items += TextBlockItem("source-conflict", "More than one plugin uses this source identity. Actions are unavailable.")
        } else if (source["enabled"].flag() != true) {
            items += TextBlockItem("source-disabled", "This source is disabled. Enable it in Plugins.")
        } else {
            if (capabilities?.get("local_discovery").flag() == true) {
                items += AsyncActionItem(
                    "scan", "Find installed games", "Scans all enabled sources on this computer.",
                    confirmTitle = "Scan this computer for installed games?",
                    run = { _, _ -> state.connection.call { startStoreScan() }.line("Scan started. Progress shows in Activity.") },
                )
            }
            if (capabilities?.get("account").flag() == true) {
                items += NestedScreenItem("account", "Account & credentials", "Manage this source's sign-in.", inline = sourceScreen(state, id, name))
            }
            items += NestedScreenItem("manual", "Register a game manually", "Choose its folder or archive, then link its store page in the game details.", inline = singleGameScreen(state))
        }
        listOf(CatalogGroup("source-details", null, items))
    })

internal fun sourceScreen(state: PythiaSettingsState, id: String, name: String) =
    CatalogScreen("pythia.source.$id", name, live = state.changes, groups = groups@{ _ ->
        val connection = state.connection
        // Resolve the current host record again after a save, removal or registry change.
        val read = connection.call { getAccountPlugins() }
        if (read !is Answer.Ok) return@groups listOf(CatalogGroup("account-unavailable", null, listOf(TextBlockItem("account-missing", read.failure() ?: "Reading account information…"))))
        val source = read.rows("value").singleOrNull { it["id"]?.text() == id }
            ?: return@groups listOf(CatalogGroup("account-unavailable", null, listOf(
                TextBlockItem("account-gone", "This account is no longer available."),
            )))
        val copies = accountCopyPresentation(source)
        if (copies.identityConflict) return@groups listOf(CatalogGroup("account-conflict", null, listOf(
            TextBlockItem("account-conflict-details", copies.description),
        )))
        val browser = source["browser"] as? JsonObject
        val items = mutableListOf<CatalogItem>(TextBlockItem("credential-copies", copies.description))
        if (browser != null) {
            items += AsyncActionItem(
                "browser-sign-in", "Open sign-in page", "Sign in on $name's website.",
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
                run = { _, _ -> connection.call { syncAccount(id) }.line("Syncing. Progress shows in Activity.") },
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
