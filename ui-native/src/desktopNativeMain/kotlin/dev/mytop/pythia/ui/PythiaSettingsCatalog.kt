package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.library.settings.ActionItem
import dev.droidtop.library.settings.AsyncActionItem
import dev.droidtop.library.settings.CatalogGroup
import dev.droidtop.library.settings.CatalogIcon
import dev.droidtop.library.settings.CatalogItem
import dev.droidtop.library.settings.CatalogScreen
import dev.droidtop.library.settings.ChoiceItem
import dev.droidtop.library.settings.ChoiceOption
import dev.droidtop.library.settings.DocumentPickItem
import dev.droidtop.library.settings.FolderPickItem
import dev.droidtop.library.settings.NestedScreenItem
import dev.droidtop.library.settings.TextBlockItem
import dev.droidtop.library.settings.ToggleItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/*
 * Pythia's Settings as catalogs of the shared model (tracker #1002, Design A step A5, its table of catalogs), drawn by the
 * shared renderer in the shared Gaming Mode. Every row reads and changes the backend through the ops Pythia already
 * answers; nothing here keeps a setting of its own. The library-side catalogs (Folders, Game sources, Plugins, Save
 * backups) are in PythiaSettingsLibrary.kt.
 */

/**
 * The Settings root: one row per category, each opening its catalog. The ids are OniiDroid's category ids where the
 * meaning is the same (Modes, Library, Accounts, Appearance, Displays, Controls, Network, System), so the two Settings
 * read alike.
 */
internal fun pythiaSettingsCatalog(state: PythiaSettingsState): CatalogScreen = CatalogScreen(
    id = "pythia.settings",
    title = "Settings",
    groups = { _ ->
        listOf(
            CatalogGroup(
                "games", "Games",
                listOf(
                    NestedScreenItem("modes", "Modes", "Managing games, starting at sign-in", inline = modesScreen(state), icon = CatalogIcon.MODES),
                    NestedScreenItem("library", "Library", "Folders, console systems and save backups", inline = foldersScreen(state), icon = CatalogIcon.LIBRARY),
                ),
            ),
            CatalogGroup(
                "apps-services", "Apps and services",
                listOf(
                    NestedScreenItem("pref-gaming-accounts-and-sources", "Sources", "Game discovery, manual registration and store accounts", inline = sourcesScreen(state), icon = CatalogIcon.INTEGRATIONS),
                    NestedScreenItem("plugins", "Plugins", "Installed plugin information and features", inline = pluginsScreen(state), icon = CatalogIcon.INTEGRATIONS),
                    NestedScreenItem("permissions", "Permissions", "What this build can enforce", inline = pluginPermissionsScreen(), icon = CatalogIcon.GLOBAL),
                ),
            ),
            CatalogGroup(
                "computer", "This computer",
                listOf(
                    NestedScreenItem("appearance", "Appearance", "Theme and screensaver", inline = appearanceScreen(state), icon = CatalogIcon.APPEARANCE),
                    NestedScreenItem("displays", "Displays", "Brightness, sound and power profile", inline = displaysScreen(state), icon = CatalogIcon.DISPLAY),
                    NestedScreenItem("controls", "Controls", "Controllers, button labels and the stick", inline = controlsScreen(state), icon = CatalogIcon.CONTROLLER),
                    NestedScreenItem("pref-gaming-internet", "Network", "Connection, downloaders and other computers", inline = networkScreen(state), icon = CatalogIcon.DOWNLOADS),
                    NestedScreenItem("devices", "Devices", "Paired devices and desktop streaming access", inline = PythiaDevicesCatalog(state).root(), icon = CatalogIcon.CONTROLLER),
                    NestedScreenItem("system", "System", "Updates, diagnostics, quitting", inline = systemScreen(state), icon = CatalogIcon.GLOBAL),
                ),
            ),
        )
    },
)

internal fun JsonElement?.flag(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull

internal val Answer.okFields: JsonObject? get() = (this as? Answer.Ok)?.fields

/** A row saying why a screen has nothing to show (the backend's own words). */
internal fun reasonRow(id: String, answer: Answer): CatalogItem = TextBlockItem(id, answer.failure() ?: "Nothing to show yet.")

/** Manager mode and starting at sign-in (two of the rows Pythia's Settings page had), where Pythia starts, service mode. */
private fun modesScreen(state: PythiaSettingsState) = CatalogScreen("pythia.modes", "Modes", live = state.changes, groups = { _ ->
    val connection = state.connection
    val modes = connection.call { getModes() }
    val config = connection.call { getUiConfig() }.okFields
    val items = mutableListOf<CatalogItem>()
    val manager = modes.okFields?.get("manager") as? JsonObject
    val managerOn = manager?.get("on").flag()
    if (managerOn != null) {
        val locked = manager?.get("locked").flag() == true
        items += ToggleItem(
            "manager", "Manage games with Pythia",
            if (locked) "Set by your system." else manager?.get("reason")?.text()?.takeIf(String::isNotBlank),
            current = managerOn,
            onToggle = { _, next -> connection.call { setManagerMode(next) }.orThrow() },
        )
    } else {
        items += reasonRow("modes-missing", modes)
    }
    config?.get("start_at_sign_in").flag()?.let { on ->
        items += ToggleItem(
            "start-at-sign-in", "Start at sign-in", "Keeps Pythia running so paired devices can connect.",
            current = on,
            onToggle = { _, next -> connection.call { setStartAtSignIn(next) }.orThrow() },
        )
    }
    val start = connection.call { getStart() }.okFields
    start?.get("start_in")?.text()?.takeIf(String::isNotBlank)?.let { startIn ->
        items += ChoiceItem(
            "start-in", "Start in", state.failureOf("start-in"),
            options = startInOptions, current = state.shown("start-in", startIn),
            onSelect = { _, value -> state.change("start-in", value) { connection.call { setStartIn(value) } } },
        )
    }
    (modes.okFields?.get("service") as? JsonObject)?.takeIf { it["available"].flag() == true }?.let { service ->
        items += serviceModeRow(state, service)
    }
    listOf(CatalogGroup("modes", null, items))
})

private val startInOptions = listOf(
    ChoiceOption("auto", "Chosen for this computer"),
    ChoiceOption("desktop", "Desktop"),
    ChoiceOption("handheld", "Gaming Mode"),
    ChoiceOption("last", "Where I left off"),
)

/** Service mode (docs/SPEC.md 1.10, Windows only): the secure-screen helper, with its consent shown before it is on. */
private fun serviceModeRow(state: PythiaSettingsState, service: JsonObject): CatalogItem {
    val connection = state.connection
    val on = service["on"].flag() == true
    val words = service["state"]?.text()?.takeIf(String::isNotBlank)
    val consent = service["consent"]?.text()?.takeIf(String::isNotBlank)
    return AsyncActionItem(
        "service-mode", if (on) "Turn off service mode" else "Turn on service mode",
        if (on) words else listOfNotNull(words, consent).joinToString(" ").ifBlank { null },
        confirmTitle = if (on) "Turn off service mode?" else "Turn on service mode?",
        run = { _, _ ->
            connection.call { setServiceMode(if (on) "disable" else "enable", timeoutMs = 300_000L) }.line("Done.").also { state.changed() }
        },
    )
}

/** Updates and diagnostics, rebuilding the index and quitting (the rest of the rows Pythia's Settings page had). */
private fun systemScreen(state: PythiaSettingsState) = CatalogScreen("pythia.system", "System", groups = { _ ->
    val connection = state.connection
    listOf(
        CatalogGroup(
            "system-pages", null,
            listOf(
                NestedScreenItem("updates", "Updates", "Pythia's update channel and game updates", inline = updatesScreen(state), icon = CatalogIcon.SYSTEM_UPDATES),
                NestedScreenItem("diagnostics", "Diagnostics", "The log and a report to share", inline = diagnosticsScreen(state)),
            ),
        ),
        CatalogGroup(
            "pythia", "Pythia",
            listOf(
                AsyncActionItem(
                    "rebuild-index", "Rebuild the game index", "Reads every game record again.",
                    confirmTitle = "Rebuild now?",
                    run = { _, _ -> connection.call { rebuildIndex(timeoutMs = 120_000) }.line("Index rebuilt.") },
                ),
                AsyncActionItem(
                    "quit", "Quit Pythia", confirmTitle = "Quit Pythia?",
                    run = { _, _ -> connection.call { quitApp() }.line("Quitting.") },
                ),
            ),
        ),
    )
})

private val channels = listOf(
    ChoiceOption("stable", "Stable"), ChoiceOption("testing", "Testing"), ChoiceOption("unstable", "Unstable"),
)

/** Pythia's own update channel and installer, and the check for game updates. */
private fun updatesScreen(state: PythiaSettingsState) = CatalogScreen("pythia.updates", "Updates", live = state.changes, groups = { _ ->
    val connection = state.connection
    val update = connection.call { getAppUpdate(false) }
    val fields = update.okFields
    val items = mutableListOf<CatalogItem>()
    when {
        fields == null -> items += reasonRow("update-missing", update)
        fields["available"].flag() != true ->
            items += TextBlockItem("update-line", fields["line"]?.text()?.takeIf(String::isNotBlank) ?: "Pythia is not updated from here.")
        else -> {
            fields["line"]?.text()?.takeIf(String::isNotBlank)?.let { items += TextBlockItem("update-line", it) }
            val current = state.shown("channel", fields["channel"]?.text()?.takeIf(String::isNotBlank))
            items += ChoiceItem(
                "channel", "Update channel", state.failureOf("channel"),
                options = channels, current = current,
                onSelect = { _, value -> state.change("channel", value) { connection.call { setAppUpdateChannel(value) } } },
            )
            items += AsyncActionItem(
                "check-update", "Check for updates",
                run = { _, _ ->
                    connection.call { getAppUpdate(true, timeoutMs = 180_000L) }.line("Checked.").also { state.changed() }
                },
            )
            val version = fields["version"]?.text().orEmpty()
            val channel = current.orEmpty()
            if (fields["state"]?.text() == "newer" && version.isNotBlank() && channel.isNotBlank()) {
                items += AsyncActionItem(
                    "install-update", "Install Pythia $version", "Pythia restarts to finish.",
                    confirmTitle = "Install Pythia $version now?",
                    run = { _, _ -> connection.call { installAppUpdate(version, channel, timeoutMs = 600_000L) }.line("Installing.") },
                )
            }
        }
    }
    val games = listOf<CatalogItem>(
        AsyncActionItem(
            "check-game-updates", "Check games for updates", "Looks for newer versions of the games in the library.",
            run = { _, _ -> connection.call { checkUpdates() }.line("Checking. New versions show on Downloads.") },
        ),
    )
    listOf(CatalogGroup("app", "Pythia", items), CatalogGroup("games", "Games", games))
})

private val logLevels = listOf(ChoiceOption("info", "Normal"), ChoiceOption("debug", "Debug"))

/** The UI log, its level, and the diagnostics report. */
private fun diagnosticsScreen(state: PythiaSettingsState) = CatalogScreen("pythia.diagnostics", "Diagnostics", live = state.changes, groups = { _ ->
    val connection = state.connection
    val config = connection.call { getUiConfig() }.okFields
    val log = connection.call { getUiLog() }
    val level = state.shown("log-level", config?.get("log_level")?.text()?.takeIf(String::isNotBlank))
    val tools = listOf(
        ChoiceItem(
            "log-level", "Log level", state.failureOf("log-level"),
            options = logLevels, current = if (level == "debug") "debug" else "info",
            onSelect = { _, value -> state.change("log-level", value) { connection.call { setLogLevel(value) } } },
        ),
        FolderPickItem("export-diagnostics", "Export diagnostics", "A report of the log, this computer and the plugins; no passwords.") { _, folder ->
            connection.call { exportDiagnostics(folder.value, timeoutMs = 120_000) }.line("Exported.")
        },
        AsyncActionItem(
            "clear-log", "Clear the log", confirmTitle = "Clear the log?",
            run = { _, _ -> connection.call { clearUiLog() }.line("Cleared.").also { state.changed() } },
        ),
    )
    val entries = log.rows("entries").takeLast(MAX_LOG_ROWS).asReversed().mapIndexed { index, entry ->
        ActionItem(
            "log-$index",
            entry["message"]?.text().orEmpty().ifBlank { "(no text)" },
            listOfNotNull(entry["level"]?.text(), entry["source"]?.text(), entry["ts"]?.text()).filter(String::isNotBlank).joinToString(" · "),
        )
    }
    listOf(
        CatalogGroup("tools", null, tools),
        CatalogGroup("log", "Newest first", entries.ifEmpty { listOf(reasonRow("log-empty", log)) }),
    )
})

private const val MAX_LOG_ROWS = 60

private val screensaverTimes = listOf(
    ChoiceOption("OFF", "Off"), ChoiceOption("AFTER_2", "After 2 minutes"),
    ChoiceOption("AFTER_5", "After 5 minutes"), ChoiceOption("AFTER_10", "After 10 minutes"),
)
private val screensaverContents = listOf(
    ChoiceOption("COVERS", "Game covers"), ChoiceOption("SCREENSHOTS", "Screenshots"),
    ChoiceOption("CLOCK", "Clock"), ChoiceOption("BLACK", "Black screen"),
)

/** The Gaming Mode theme file and the screensaver. */
private fun appearanceScreen(state: PythiaSettingsState) = CatalogScreen("pythia.appearance", "Appearance", live = state.changes, groups = groups@{ _ ->
    val connection = state.connection
    val read = connection.call { getUiConfig() }
    val config = read.okFields ?: return@groups listOf(CatalogGroup("appearance", null, listOf(reasonRow("config-missing", read))))
    val look = config["gaming_screensaver_look"]?.text()?.takeIf(String::isNotBlank)
        ?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    val content = look?.get("content")?.text()?.takeIf(String::isNotBlank) ?: "COVERS"
    val dim = look?.get("dim").flag() ?: true
    val showName = look?.get("show_name").flag() ?: true
    suspend fun setLook(content: String = look?.get("content")?.text()?.takeIf(String::isNotBlank) ?: "COVERS", dim: Boolean, showName: Boolean) =
        connection.call { setGamingScreensaverLook(content, dim, showName) }
    val themeFile = config["gaming_theme_file"]?.text().orEmpty()
    val theme = listOf<CatalogItem>(
        DocumentPickItem(
            "theme-file", "Theme file", themeFile.ifBlank { "The theme Pythia comes with" },
            mimeType = "application/zip",
        ) { _, file -> connection.call { setGamingThemeFile(file.value) }.line("Theme set.").also { state.changed() } },
    )
    val screensaver = listOf<CatalogItem>(
        ChoiceItem(
            "screensaver", "Screensaver", state.failureOf("screensaver"),
            options = screensaverTimes,
            current = state.shown("screensaver", config["gaming_screensaver"]?.text()?.takeIf(String::isNotBlank) ?: "OFF"),
            onSelect = { _, value -> state.change("screensaver", value) { connection.call { setGamingScreensaver(value) } } },
        ),
        ChoiceItem(
            "screensaver-content", "Shows", state.failureOf("screensaver-content"),
            options = screensaverContents,
            current = state.shown("screensaver-content", content),
            onSelect = { _, value -> state.change("screensaver-content", value) { setLook(value, dim, showName) } },
        ),
        ToggleItem("screensaver-dim", "Dim the picture", current = dim, onToggle = { _, next -> setLook(dim = next, showName = showName).orThrow() }),
        ToggleItem("screensaver-name", "Show the game's name", current = showName, onToggle = { _, next -> setLook(dim = dim, showName = next).orThrow() }),
    )
    listOf(CatalogGroup("theme", "Theme", theme), CatalogGroup("screensaver", "Screensaver", screensaver))
})
