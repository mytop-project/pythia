package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.library.settings.ActionItem
import dev.droidtop.library.settings.AsyncActionItem
import dev.droidtop.library.settings.CatalogGroup
import dev.droidtop.library.settings.CatalogPage
import dev.droidtop.library.settings.CatalogScreen
import dev.droidtop.library.settings.DocumentPickItem
import dev.droidtop.library.settings.FolderPickItem
import dev.droidtop.library.settings.NestedScreenItem
import dev.droidtop.library.settings.PageHeader
import dev.droidtop.library.settings.TextBlockItem
import dev.droidtop.library.settings.TextInputItem

/**
 * Local acquisition only. The backend can import a chosen folder/archive, track
 * folders, and find games installed by stores. It has no browsing storefront.
 * All actions reuse the existing host operations and review queue.
 */
internal fun pythiaAcquisitionCatalog(
    state: PythiaSettingsState,
    activity: () -> Unit,
): CatalogScreen {
    val single = singleGameScreen(state)
    return CatalogScreen("pythia.acquisition", "Add games", groups = { _ ->
        CatalogPage(
            header = PageHeader("Add games", "Games already on this computer"),
            groups = listOf(CatalogGroup("local", null, listOf(
                NestedScreenItem("add-one", "Add a single game", "Choose a game folder or archive.", inline = single),
                NestedScreenItem("folders", "Library folders", "Add folders of games or ROMs.", inline = foldersScreen(state)),
                AsyncActionItem(
                    "find-installed", "Find installed store games",
                    "Check this computer for games installed through supported stores.",
                    confirmTitle = "Scan this computer for installed store games?",
                    run = { _, status ->
                        status("Starting store scan…")
                        state.connection.call { startStoreScan() }.line("Scan started. Open Activity for results.")
                    },
                ),
                ActionItem("activity", "Activity", "Review imports, matches and scan results.", run = { activity() }),
            ))),
        ).asGroups()
    })
}

/** Choosing a local path only stages it. Import requires a separate, explicit confirmation. */
internal fun singleGameScreen(state: PythiaSettingsState): CatalogScreen {
    var path = ""
    fun choose(value: String) {
        path = value
        state.changed()
    }
    return CatalogScreen(
        "pythia.acquisition.single", "Add a single game",
        live = state.changes,
        onLeave = { path = "" },
        groups = { _ ->
            val selected = path.trim()
            listOf(CatalogGroup("choose", null, listOfNotNull(
                FolderPickItem("choose-folder", "Choose game folder") { _, folder ->
                    choose(folder.value)
                    null
                },
                DocumentPickItem("choose-archive", "Choose game archive", mimeType = "*/*") { _, archive ->
                    choose(archive.value)
                    "Archive selected. Review it below before importing."
                },
                TextInputItem("path", "Folder or archive path", value = path, onChange = { _, value -> choose(value) }),
                if (selected.isEmpty()) TextBlockItem("empty", "No folder or archive selected.")
                else AsyncActionItem(
                    "import", "Add game", "Archives are unpacked beside the original file.",
                    confirmTitle = "Add this game: $selected?",
                    run = import@{ _, status ->
                        status("Checking the game path…")
                        val checked = state.connection.call { checkPath(selected, "game") }
                        if (checked !is Answer.Ok) return@import checked.line("Could not check the path.")
                        val reason = checked.fields["reason"]?.text().orEmpty()
                        if (reason.isNotBlank()) return@import reason
                        status("Adding game…")
                        val started = state.connection.call { startOnboard(selected) }
                        if (started is Answer.Ok) choose("")
                        started.line("Import started. Open Activity for results.")
                    },
                ),
            )))
        },
    )
}
