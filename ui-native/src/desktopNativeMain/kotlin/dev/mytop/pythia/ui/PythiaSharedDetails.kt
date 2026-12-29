package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.host.GamingActivityEvent
import dev.droidtop.shell.gamepad.host.GamingPageChoice
import dev.droidtop.shell.gamepad.host.GamingCollection
import dev.droidtop.shell.gamepad.host.GamingCollections
import dev.droidtop.shell.gamepad.host.GamingGameAction
import dev.droidtop.shell.gamepad.host.GamingGameActionMenu
import dev.droidtop.shell.gamepad.host.GamingGameCopy
import dev.droidtop.shell.gamepad.host.GamingGameDetails
import dev.droidtop.shell.gamepad.host.GamingGamePageInfo
import dev.droidtop.shell.gamepad.host.GamingGameUpdate
import dev.droidtop.shell.gamepad.host.GamingGameVersion
import dev.droidtop.shell.gamepad.host.GamingMediaItem
import dev.droidtop.shell.gamepad.host.GamingRunner
import dev.droidtop.shell.gamepad.host.GamingSaveCopy
import dev.droidtop.shell.gamepad.host.GamingStoreLink
import dev.droidtop.shell.gamepad.pc.GamingPageFact
import dev.droidtop.shell.gamepad.pc.PageTab
import dev.mytop.pythia.ui.backend.GetLaunchChoicesResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A picture of a game the shared page asks [PythiaSharedArtwork] for: the game, the backend's role, its address. */
internal const val ART_PREFIX = "art:"
private const val SEP = '\u001f'

internal fun pythiaArtSource(gameId: String, role: String, uri: String? = null): String =
    "$ART_PREFIX$gameId$SEP$role$SEP${uri.orEmpty()}"

/** The game id, role and address of a [pythiaArtSource]; null for any other source. */
internal fun pythiaArtParts(source: String): Triple<String, String, String?>? {
    if (!source.startsWith(ART_PREFIX)) return null
    val parts = source.removePrefix(ART_PREFIX).split(SEP)
    if (parts.size != 3) return null
    return Triple(parts[0], parts[1], parts[2].ifBlank { null })
}

private const val F95_SOURCE = "f95checker"

/**
 * What Pythia records about one game, as the shared page (mytop-ui API.md "Game page"): get_game_detail,
 * describe_store_links, get_play_state and get_game_art_list read it; its rows answer with the backend's own ops.
 */
internal class PythiaSharedDetails(
    private val connection: PythiaConnection,
    private val onActivity: () -> Unit = {},
) : GamingGameDetails {
    override suspend fun facts(id: String): List<GamingPageFact<Nothing>> {
        val game = (connection.gameDetail(id) as? TypedAnswer.Ok)?.value?.fields ?: return emptyList()
        val rows = mutableListOf<GamingPageFact<Nothing>>()
        fun add(tab: PageTab, title: String, value: String) {
            if (value.isNotBlank()) rows += GamingPageFact(title, value = value, tab = tab)
        }
        add(PageTab.OVERVIEW, "About", game.description.words())
        add(PageTab.DETAILS, "Platforms", game.platforms.joinToString(", "))
        add(PageTab.DETAILS, "Runners", game.runners.joinToString(", "))
        return rows
    }

    override suspend fun page(id: String): GamingGamePageInfo? {
        val game = (connection.gameDetail(id) as? TypedAnswer.Ok)?.value?.fields ?: return null
        val play = (connection.playState(id) as? TypedAnswer.Ok)?.value
        val stores = (connection.call { describeStoreLinks() } as? Answer.Ok)?.fields
        val storeNames = stores?.get("stores") as? JsonObject
        val updateStores = (stores?.get("update_checks") as? JsonArray)?.map { it.text() }?.toSet()
        fun storeName(platform: String) = storeNames?.get(platform)?.text()?.takeIf(String::isNotBlank) ?: platform
        fun updateChecks(platform: String) = updateStores?.let { platform in it }
        val art = (connection.call { getGameArtList(id).asAnswer() } as? Answer.Ok)?.fields?.get("roles") as? JsonObject
        fun artOf(role: String): String? = (art?.get(role) as? JsonObject)?.let { file ->
            pythiaArtSource(id, role, file["uri"]?.text()?.takeIf(String::isNotBlank))
        }

        val folders = game.localFolders.orEmpty().distinctBy { it.path }
        val local = folders.map { it.version.orEmpty() }.toSet()
        val playable = folders.filter { it.kind !in setOf("mod", "patch", "translation") }
            .map { it.version.orEmpty() }.toSet().ifEmpty { local }
        val preferred = game.currentVersion.words()
        val localLinks = game.localStoreLinks.orEmpty()
        val primary = play?.primary
        return GamingGamePageInfo(
            description = game.description.words().ifBlank { null },
            metadata = listOf(
                "Developer" to game.developer.catalogText(),
                "Publisher" to game.publisher.catalogText(),
                "Released" to game.year?.toString().orEmpty(),
                "Genre" to game.genre.catalogText(),
                "Rating" to game.rating.catalogText(),
                "Runners" to game.runners.joinToString(", "),
            ).filter { it.second.isNotBlank() },
            platforms = game.platforms,
            notes = game.notes,
            versions = game.versions.map { it.version.orEmpty() }.distinct().map { version ->
                GamingGameVersion(
                    version = version,
                    preferred = version.isNotBlank() && version == preferred,
                    onThisMachine = version in local,
                    playable = version in playable,
                )
            },
            copies = folders.map { folder ->
                GamingGameCopy(folder.path, folder.version, folder.kind, folder.language, folder.baseVersion)
            },
            updates = game.availableUpdates.distinct().map { update ->
                val source = update["source"]?.text()?.takeIf(String::isNotBlank)
                val folder = update["for"]?.text()?.takeIf(String::isNotBlank)
                val linked = if (folder == null) game.stores else game.localStoreFolders.orEmpty()[folder].orEmpty()
                val thread = if (source == F95_SOURCE) {
                    (update["thread_id"]?.text()?.takeIf(String::isNotBlank)
                        ?: linked.filter { it.platform == "f95" }.map { it.id }.distinct().singleOrNull())
                        ?.toLongOrNull()?.takeIf { it > 0 }
                } else null
                GamingGameUpdate(
                    version = update["version"]?.text()?.takeIf(String::isNotBlank),
                    source = if (source == F95_SOURCE) "F95Zone" else source,
                    copy = folder,
                    link = thread?.let { "https://f95zone.to/threads/$it/" },
                    linkLabel = thread?.let { "Open F95Zone thread" },
                )
            },
            storeLinks = buildList {
                game.stores.distinctBy { it.platform to it.id }.filterNot { it in localLinks }.forEach {
                    add(GamingStoreLink(it.platform, storeName(it.platform), it.id, updateChecks = updateChecks(it.platform)))
                }
                localLinks.distinctBy { it.platform }.forEach {
                    add(GamingStoreLink(it.platform, storeName(it.platform), it.id, removable = true, updateChecks = updateChecks(it.platform)))
                }
                game.localStoreFolders.orEmpty().forEach { (folder, links) ->
                    links.distinctBy { it.platform }.forEach {
                        add(GamingStoreLink(
                            it.platform, storeName(it.platform), it.id, copy = folder, removable = true,
                            updateChecks = updateChecks(it.platform),
                        ))
                    }
                }
            },
            canLinkStores = true,
            storePage = play?.storeUrl?.takeIf(String::isNotBlank),
            history = game.timelineEvents.orEmpty().map { event ->
                GamingActivityEvent(
                    what = event["type"].orEmpty().replace('_', ' ').replaceFirstChar { it.uppercaseChar() },
                    day = event["timestamp"]?.takeIf(String::isNotBlank)?.take(10),
                    detail = event["detail"]?.takeIf(String::isNotBlank),
                )
            },
            statuses = listOfNotNull("Update available".takeIf { game.availableUpdates.isNotEmpty() }),
            launchNotes = listOfNotNull(
                primary?.folder?.takeIf(String::isNotBlank)?.let { "Selected game folder: $it" },
                primary?.fallbackFromVersion?.takeIf(String::isNotBlank)?.let {
                    "Your preferred version $it has no folder here, so another version starts."
                },
            ),
            heroArt = wideGameArtworkRoles.mapNotNull(::artOf),
            coverArt = artOf("cover"),
            logoArt = artOf("logo"),
        )
    }

    override suspend fun preferVersion(id: String, version: String?): Answer =
        connection.call { setCurrentVersion(id, version.orEmpty()) }

    override suspend fun copyLanguages(): List<GamingPageChoice> {
        val vocabulary = (connection.call { getFolderVocabulary() } as? Answer.Ok)?.fields
        val languages = vocabulary?.get("languages") as? JsonObject ?: return emptyList()
        return listOf(GamingPageChoice("", "Not set")) + languages.map { (key, label) -> GamingPageChoice(key, label.text().ifBlank { key }) }
    }

    // Pythia's set_variant_details takes "unchanged" for a kind left as it is and "" for a language left as it is.
    override suspend fun setCopy(id: String, path: String, kind: String?, language: String?): Answer =
        connection.call { setVariantDetails(id, path, kind ?: "unchanged", language.orEmpty()) }

    override suspend fun linkCopy(id: String, path: String, version: String): Answer =
        connection.call { linkVariantToVersion(id, path, version) }

    override suspend fun open(target: String): Answer = connection.call {
        if (target.startsWith("https://") || target.startsWith("http://")) openUrl(target) else openPath(target)
    }

    override suspend fun rescan(path: String): Answer = connection.call { startOnboard(path) }.also {
        if (it is Answer.Ok) onActivity()
    }

    override suspend fun setNotes(id: String, notes: String): Answer =
        connection.call { saveNotes(id, notes) }.also { if (it is Answer.Ok) connection.refreshGames() }

    override suspend fun linkStore(id: String, copy: String?, text: String): Answer =
        connection.call { setStoreLink(id, copy.orEmpty(), text) }

    override suspend fun unlinkStore(id: String, copy: String?, store: String): Answer =
        connection.call { removeStoreLink(id, copy.orEmpty(), store) }

    override suspend fun saves(id: String): List<GamingSaveCopy>? {
        val keys = (connection.gameDetail(id) as? TypedAnswer.Ok)?.value?.fields?.saveKeys.orEmpty().toSet()
        val answer = connection.call { getSaveBackups() } as? Answer.Ok ?: return null
        return answer.rows("backups").filter { it["key"]?.text() in keys }.mapNotNull { row ->
            val key = row["key"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val path = row["path"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            GamingSaveCopy(
                id = listOf(key, path, row["title"]?.text().orEmpty()).joinToString(SEP.toString()),
                label = row["system"]?.text().orEmpty().ifBlank { "Kept copy" },
                detail = listOfNotNull(
                    row["last_snapshot"]?.text()?.takeIf(String::isNotBlank)?.take(10),
                    row["size"]?.text()?.takeIf(String::isNotBlank),
                    row["state"]?.text()?.takeIf(String::isNotBlank),
                ).joinToString(" · ").ifBlank { null },
            )
        }
    }

    override suspend fun backUpSaves(id: String): Answer = connection.call { backUpGameSaves(id) }

    override suspend fun restoreSave(id: String, save: GamingSaveCopy): Answer {
        val (key, path, title) = save.id.split(SEP).let { Triple(it.getOrNull(0), it.getOrNull(1), it.getOrNull(2)) }
        if (key.isNullOrBlank() || path.isNullOrBlank()) return Answer.Unavailable("That saved copy is no longer listed.")
        return connection.call { restoreSaveCopy(key, path, title.orEmpty()) }
    }

    override suspend fun media(id: String): List<GamingMediaItem> {
        val gallery = connection.call { getGameArtList(id).asAnswer() } as? Answer.Ok ?: return emptyList()
        return gallery.rows("screenshots").mapNotNull { row ->
            val index = row["index"]?.text()?.toLongOrNull() ?: return@mapNotNull null
            GamingMediaItem(pythiaArtSource(id, "screenshot:$index", row["uri"]?.text()))
        }
    }

    override suspend fun actions(id: String): List<GamingGameAction> {
        val primary = (connection.playState(id) as? TypedAnswer.Ok)?.value?.primary
        return listOfNotNull(
            GamingGameAction(
                "Set up Windows games",
                detail = "Installs Wine for this computer's Windows games",
                confirm = "Set up Windows games? Pythia installs the latest Wine Staging in its own runners folder; " +
                    "each Windows game runs in its own Wine prefix.",
                run = suspend { connection.call { setUpWindowsGames() }.also { if (it is Answer.Ok) onActivity() } },
            ).takeIf { primary?.fix == "wine" },
            GamingGameAction("Open in game manager", menu = suspend { managerMenu(id) }),
            GamingGameAction(if (primary?.via == "emulator") "Emulator compatibility" else "Engine compatibility", menu = suspend { engineMenu(id, primary?.via == "emulator") }),
            GamingGameAction("Merge another record into this game", menu = suspend { mergeMenu(id) }),
        )
    }

    /**
     * The library's records that look like this same game (get_merge_candidates: one name, part folders of one game, or
     * only a similar name); picking one folds its versions, folders and store links into this game (merge_games).
     */
    private suspend fun mergeMenu(id: String): GamingGameActionMenu {
        val found = connection.call { getMergeCandidates() }
        val others = found.rows("groups")
            .filter { group -> (group["members"] as? JsonArray).orEmpty().any { (it as? JsonObject)?.get("game_id")?.text() == id } }
            .flatMap { group ->
                val strong = group["reason"]?.text() == "strong"
                (group["members"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                    .filter { it["game_id"]?.text().let { other -> !other.isNullOrBlank() && other != id } }
                    .map { it to strong }
            }
            .distinctBy { it.first["game_id"]?.text() }
        return GamingGameActionMenu(
            title = "Merge another record into this game",
            summary = when {
                found !is Answer.Ok -> found.message()
                others.isEmpty() -> "No other record in the library looks like this game."
                else -> "The record picked is folded into this one: its versions, folders and store links move here."
            },
            actions = others.map { (other, strong) ->
                val otherId = other.getValue("game_id").text()
                val name = other["name"]?.text().orEmpty().ifBlank { otherId }
                val folders = other["folders"]?.text()?.toIntOrNull() ?: 0
                GamingGameAction(
                    name,
                    detail = listOfNotNull(
                        if (strong) "Same game" else "Similar name",
                        other["path"]?.text()?.takeIf(String::isNotBlank),
                        "$folders folder${if (folders == 1) "" else "s"}".takeIf { folders > 0 },
                    ).joinToString(" · "),
                    confirm = "Merge $name into this game? Its versions, folders and store links move here and its own " +
                        "record is removed.",
                    run = suspend { connection.call { mergeGames(survivingId = id, retiredId = otherId) } },
                )
            },
        )
    }

    private suspend fun managerMenu(id: String): GamingGameActionMenu {
        val lookup = connection.call { findManagerForGame(id) }
        val managers = lookup.rows("managers").filter { !it["manager_id"]?.text().isNullOrBlank() }
            .distinctBy { it["manager_id"]?.text() }
        return GamingGameActionMenu(
            title = "Open in game manager",
            summary = when {
                lookup !is Answer.Ok -> lookup.message()
                managers.isEmpty() -> "No game manager was found for this game."
                else -> "Opens it in a separate application."
            },
            actions = managers.map { manager ->
                val managerId = manager.getValue("manager_id").text()
                val name = manager["manager_name"]?.text().orEmpty().ifBlank { managerId }
                val available = manager["available"]?.text() == "true"
                GamingGameAction(
                    if (available) "Open $name" else "$name unavailable",
                    run = if (available) suspend { connection.call { openInManager(id, managerId) } } else null,
                )
            },
        )
    }

    private suspend fun engineMenu(id: String, expectedRom: Boolean): GamingGameActionMenu {
        val launch = connection.launchChoices(id)
        val rom = (launch as? TypedAnswer.Ok)?.value?.takeIf { "emulator" in it.vias && !it.system.isNullOrBlank() && it.folder.isNotBlank() }
        if (rom != null) return emulatorMenu(id, rom)
        if (expectedRom) return GamingGameActionMenu(
            title = "Emulator compatibility",
            summary = if (launch is TypedAnswer.Ok) "The ROM options changed. Reopen this game." else launch.asAnswer().message(),
            actions = emptyList(),
        )
        val report = connection.call { getPlatformStatus(id) }
        val fields = (report as? Answer.Ok)?.fields
        val engine = fields?.get("engine")?.text()
        val platforms = fields?.get("platforms") as? JsonObject
        val path = fields?.get("path")?.text().orEmpty()
        val actions = buildList {
            if (engine.isNullOrBlank() && path.isNotBlank()) {
                add(GamingGameAction("Rescan game folder", run = suspend { rescan(path) }))
            }
            platforms?.entries?.forEach { (platform, entry) ->
                val status = entry as? JsonObject ?: return@forEach
                val requirements = (status["requires"] as? JsonArray).orEmpty().map { it.text() }.filter { it.isNotBlank() }
                val supported = status["supported"]?.text() == "true"
                val detail = when {
                    supported && status["native"]?.text() == "true" -> "Runs natively"
                    supported -> "Supported"
                    requirements.isNotEmpty() -> requirements.joinToString(", ")
                    else -> "Unavailable for this install"
                }
                val canPrepare = !supported && status["fixable"]?.text() == "true" && path.isNotBlank()
                add(GamingGameAction(
                    if (canPrepare) "Add $platform support" else platform,
                    detail = detail,
                    confirm = if (canPrepare) "Add $platform support? The engine plugin adds runtime files to $path." else null,
                    run = if (canPrepare) suspend {
                        connection.call { enablePlatform(id, platform, expectedPath = path) }
                            .also { if (it is Answer.Ok) onActivity() }
                    } else null,
                ))
            }
        }
        return GamingGameActionMenu(
            title = "Engine compatibility",
            summary = when {
                report !is Answer.Ok -> report.message()
                fields?.get("installed")?.text() == "false" -> "This game has no install on this computer."
                engine.isNullOrBlank() -> "No engine plugin matched this install."
                platforms.isNullOrEmpty() -> "$engine does not provide a platform report."
                else -> engine
            },
            actions = actions,
        )
    }

    /** A ROM game's compatibility is its system's emulators (get_launch_choices), not a PC platform plugin. */
    private suspend fun emulatorMenu(id: String, choices: GetLaunchChoicesResult): GamingGameActionMenu {
        val folder = choices.folder
        val options = romEmulatorOptions(choices)
        fun choose(emulator: String): suspend () -> Answer = suspend {
            val fresh = (connection.launchChoices(id) as? TypedAnswer.Ok)?.value
            if (fresh == null || fresh.folder != folder || fresh.system != choices.system ||
                "emulator" !in fresh.vias || (emulator.isNotEmpty() &&
                    !romEmulatorOptions(fresh).any { it.id == emulator && it.installed })) {
                Answer.Unavailable("The emulator options changed. Open compatibility again.")
            } else connection.call { setLaunch(id, emulator, "emulator", expectedFolder = folder) }
                .also { if (it is Answer.Ok) onActivity() }
        }
        return GamingGameActionMenu(
            title = "Emulator compatibility",
            summary = if (options.isEmpty()) "No emulator is listed for this game's system."
            else "Emulators for ${choices.system.orEmpty().ifBlank { "this game's system" }}",
            actions = listOf(
                GamingGameAction(
                    "Use system default",
                    detail = if (choices.chose == true) null else "Selected",
                    run = choose(""),
                ),
            ) + options.map { option ->
                GamingGameAction(
                    option.name,
                    detail = listOfNotNull(
                        "Selected".takeIf { option.selected },
                        "Current choice".takeIf { option.current && !option.selected },
                        "Automatic choice".takeIf { option.default },
                        if (option.installed) "Installed" else "Not installed",
                        option.installHint?.takeIf { !option.installed && it.isNotBlank() },
                    ).joinToString(" · "),
                    run = if (option.installed) choose(option.id) else null,
                )
            },
        )
    }
}

private fun Answer.message(): String = when (this) {
    is Answer.Unavailable -> message
    is Answer.Error -> message
    is Answer.Pending -> "Still working on it."
    is Answer.Ok -> ""
}

private fun JsonElement?.words(): String = when (this) {
    is JsonPrimitive -> contentOrNull.orEmpty().trim()
    is JsonArray -> mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
    else -> ""
}

/** The ways Pythia can start a game (get_launch_choices), as the shared Run with menu lists them. */
internal suspend fun pythiaRunners(connection: PythiaConnection, id: String): List<GamingRunner> {
    val choices = (connection.launchChoices(id) as? TypedAnswer.Ok)?.value ?: return emptyList()
    if ("emulator" in choices.vias) return romRunners(choices)
    val currentExe = choices.current?.exe.orEmpty()
    val currentVia = choices.current?.via
    val manual = choices.chose == true
    val options = launchOptions(choices).distinct().map { option ->
        val method = if (option.via == "wine") "with Wine" else "natively"
        GamingRunner(
            id = "${option.via}$SEP${option.exe}",
            label = "${option.exe} $method",
            selected = manual && option.exe == currentExe && option.via == currentVia,
        )
    }
    if (options.isEmpty()) return emptyList()
    return listOf(GamingRunner("", "Choose automatically", selected = !manual)) + options
}

/** Only installed emulators are offered, plus the system default (the empty choice). */
private fun romRunners(choices: GetLaunchChoicesResult): List<GamingRunner> {
    val installed = romEmulatorOptions(choices).filter { it.installed }
    if (installed.isEmpty()) return emptyList()
    return listOf(GamingRunner("", "Use system default", selected = choices.chose != true)) +
        installed.map { GamingRunner("emulator$SEP${it.id}", it.name, selected = it.selected) }
}

/** Saves a way to start a game from [pythiaRunners]; blank or null goes back to Pythia's own choice. */
internal suspend fun pythiaChooseRunner(connection: PythiaConnection, id: String, runnerId: String?): Answer {
    val choices = (connection.launchChoices(id) as? TypedAnswer.Ok)?.value
        ?: return Answer.Unavailable("The launch options could not be read. Try again.")
    val folder = choices.folder
    if ("emulator" in choices.vias) {
        if (choices.system.isNullOrBlank() || folder.isBlank()) return Answer.Unavailable("The ROM launch options could not be read. Try again.")
        val requested = runnerId?.takeIf(String::isNotBlank)
        val choice = if (requested == null) "" else {
            val parts = requested.split(SEP, limit = 2)
            val known = parts.size == 2 && parts[0] == "emulator" &&
                romEmulatorOptions(choices).any { it.installed && it.id == parts[1] }
            if (!known) return Answer.Unavailable("That way to run this game is no longer available. Choose again.")
            parts[1]
        }
        return connection.call { setLaunch(id, choice, "emulator", expectedFolder = folder) }
    }
    val (via, exe) = runnerId?.takeIf(String::isNotBlank)?.split(SEP, limit = 2)
        ?.takeIf { it.size == 2 }?.let { it[0] to it[1] } ?: ("native" to "")
    return connection.call { setLaunch(id, exe, via, expectedFolder = folder) }
}

/** Pythia's collections (get_collections), kept current as the backend says they change. */
internal class PythiaSharedCollections(private val connection: PythiaConnection, scope: CoroutineScope) : GamingCollections {
    private val loaded = MutableStateFlow(emptyList<GamingCollection>())

    override val collections: StateFlow<List<GamingCollection>> = loaded

    init {
        scope.launch {
            connection.viewRevisions.map { it["collectionsChanged"] }.distinctUntilChanged().collect { reload() }
        }
    }

    private suspend fun reload() {
        val answer = connection.call { getCollections().asAnswer() } as? Answer.Ok ?: return
        loaded.value = answer.rows("collections").mapNotNull { row ->
            val id = row["id"]?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            GamingCollection(
                id = id,
                name = row["name"]?.text().orEmpty().ifBlank { id },
                gameIds = (row["game_ids"] as? JsonArray).orEmpty().map { it.text() }.toSet(),
            )
        }.distinctBy { it.id }
    }

    private suspend fun changed(answer: Answer): Answer = answer.also { if (it is Answer.Ok) reload() }

    override suspend fun create(name: String): Answer = changed(connection.call { createCollection(name.trim()).asAnswer() })

    override suspend fun rename(id: String, name: String): Answer =
        changed(connection.call { renameCollection(id, name.trim()).asAnswer() })

    override suspend fun delete(id: String): Answer = changed(connection.call { deleteCollection(id).asAnswer() })

    override suspend fun setMember(collectionId: String, gameId: String, member: Boolean): Answer {
        val ids = JsonArray(listOf(JsonPrimitive(gameId)))
        return changed(connection.call {
            if (member) addToCollection(collectionId, ids).asAnswer() else removeFromCollection(collectionId, ids).asAnswer()
        })
    }
}
