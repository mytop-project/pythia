package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.library.LibraryEntry
import dev.droidtop.library.LibraryEntryKind
import dev.droidtop.library.PcInfo
import dev.droidtop.shell.gamepad.GamingSection
import dev.droidtop.shell.gamepad.host.GamingArtwork
import dev.droidtop.shell.gamepad.host.GamingGameDetails
import dev.droidtop.shell.gamepad.host.GamingHost
import dev.droidtop.shell.gamepad.host.GamingLauncher
import dev.droidtop.shell.gamepad.host.GamingLibrary
import dev.droidtop.shell.gamepad.host.GamingPlayAction
import dev.droidtop.shell.gamepad.host.GamingPlayState
import dev.droidtop.shell.gamepad.pc.GamingPageFact
import dev.droidtop.shell.gamepad.pc.PageTab
import dev.mytop.pythia.ui.backend.Card
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.time.Instant

/**
 * The sections Pythia's Gaming Mode has, in left menu order; its own screens' left menu shows the same rows. CI's
 * screen parity check reads the list below from this file.
 */
internal object PythiaGamingSections {
    val sections = listOf(GamingSection.HOME, GamingSection.GAMES, GamingSection.PC_GAMES, GamingSection.DOWNLOADS, GamingSection.SETTINGS)
}

/** Pythia's answers to what the shared Gaming Mode asks of its host. */
internal fun pythiaGamingHost(
    connection: PythiaConnection,
    scope: CoroutineScope,
    moreSettings: () -> Unit = {},
    moreDownloads: () -> Unit = {},
): GamingHost = GamingHost(
    library = PythiaSharedLibrary(connection, scope),
    launcher = PythiaSharedLauncher(connection, scope),
    artwork = PythiaSharedArtwork(connection),
    sections = PythiaGamingSections.sections,
    details = PythiaSharedDetails(connection),
    settings = PythiaGamingSettings(connection, moreSettings),
    downloads = PythiaGamingDownloads(connection, moreDownloads),
    device = PythiaGamingDevice(connection),
    systems = PythiaGamingSystems(connection, scope),
    homeFeed = PythiaGamingFeed(connection, scope),
    quickPanels = PythiaQuickPanels(connection),
)

private const val COVER_PREFIX = "cover:"

/** One of Pythia's cards as the shared record. */
internal fun Card.toLibraryEntry(): LibraryEntry = LibraryEntry(
    id = id,
    title = title,
    // A ROM the backend marks retro is a console game of its first system (Retro Games, PythiaGamingSystems).
    kind = if (retro == true) LibraryEntryKind.CONSOLE_ROM else LibraryEntryKind.WINE_PROFILE,
    systemId = if (retro == true) systems.firstOrNull() else null,
    artworkUri = if ("cover" in art) "$COVER_PREFIX$id" else null,
    playtimeSeconds = (playtimeHours.toDouble() * 3600).toLong(),
    lastPlayedEpochMs = lastPlayed?.let { it.toLong() * 1000 },
    playCount = playcount.toInt(),
    favorite = favourite,
    releaseDate = year?.let { "${it}0101T000000" },
    // A date Pythia wrote in a form not read here still counts as "added", only as the oldest.
    firstSeenEpochMs = added?.let { text -> runCatching { Instant.parse(text).toEpochMilliseconds() }.getOrNull() ?: 1L } ?: 1L,
    pcInfo = PcInfo(installed = installed),
)

/** What Pythia records about one game, as the shared page's rows. What it does not record is left out. */
private class PythiaSharedDetails(private val connection: PythiaConnection) : GamingGameDetails {
    override suspend fun facts(id: String): List<GamingPageFact<Nothing>> {
        val game = (connection.gameDetail(id) as? TypedAnswer.Ok)?.value?.fields ?: return emptyList()
        val rows = mutableListOf<GamingPageFact<Nothing>>()
        fun add(tab: PageTab, title: String, value: String, path: Boolean = false, subtitle: String? = null) {
            if (value.isNotBlank()) rows += GamingPageFact(title, value = value, subtitle = subtitle, tab = tab, path = path)
        }
        add(PageTab.OVERVIEW, "About", game.description.words())
        add(PageTab.OVERVIEW, "Released", game.year?.toString().orEmpty())
        add(PageTab.OVERVIEW, "Developer", game.developer.words())
        add(PageTab.OVERVIEW, "Publisher", game.publisher.words())
        add(PageTab.OVERVIEW, "Genre", game.genre.words())
        game.localFolders.orEmpty().distinctBy { it.path }.forEach { folder ->
            add(PageTab.VERSIONS, folder.version?.takeIf(String::isNotBlank) ?: "Installed copy", folder.path, path = true)
        }
        add(PageTab.DETAILS, "Platforms", game.platforms.joinToString(", "))
        add(PageTab.DETAILS, "Runners", game.runners.joinToString(", "))
        return rows
    }

    private fun JsonElement?.words(): String = when (this) {
        is JsonPrimitive -> contentOrNull.orEmpty().trim()
        is JsonArray -> mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
        else -> ""
    }
}

private class PythiaSharedLibrary(private val connection: PythiaConnection, scope: CoroutineScope) : GamingLibrary {
    override val games: StateFlow<List<LibraryEntry>?> = connection.state
        .map { it.libraryEntries() }
        .stateIn(scope, SharingStarted.Eagerly, connection.state.value.libraryEntries())

    private fun PythiaState.libraryEntries(): List<LibraryEntry>? =
        ((this as? PythiaState.Ready)?.games as? TypedAnswer.Ok)?.value?.games?.map { it.toLibraryEntry() }

    override suspend fun rescan(): Answer {
        connection.refreshGames()
        return Answer.Ok()
    }

    override suspend fun setFavorite(id: String, favorite: Boolean): Answer =
        connection.call { setFavourite(id, favorite) }

    override suspend fun rename(id: String, name: String?): Answer =
        if (name == null) Answer.Unavailable("Open the game's page to change its name.")
        else connection.call { renameGame(id, name) }

    override suspend fun forget(id: String): Answer = Answer.Unavailable("Open the game's page to remove it.")
}

private class PythiaSharedLauncher(private val connection: PythiaConnection, scope: CoroutineScope) : GamingLauncher {
    override val running: StateFlow<Set<String>> = flow {
        while (true) {
            val answer = connection.runningGames()
            if (answer is TypedAnswer.Ok) emit(answer.value.games.map { it.gameId }.toSet())
            delay(3_000)
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(), emptySet())

    override suspend fun playState(id: String): GamingPlayState {
        val play = primaryAction(connection.playState(id))
        return GamingPlayState(
            action = when (play.action.name) {
                "INSTALL" -> GamingPlayAction.INSTALL
                "UPDATE" -> GamingPlayAction.UPDATE
                else -> GamingPlayAction.PLAY
            },
            ready = play.enabled,
            runner = play.runnerName,
            reason = play.reason,
        )
    }

    override suspend fun launch(id: String): Answer {
        val state = connection.playState(id)
        val play = primaryAction(state)
        if (!play.enabled) {
            return Answer.Unavailable(
                when {
                    play.running -> "That game is already running."
                    play.starting -> "That game is already starting."
                    else -> play.reason ?: "Open the game's page to set it up."
                },
            )
        }
        val primary = (state as? TypedAnswer.Ok)?.value?.primary
        return connection.launchGame(id, play.action.name.lowercase(), primary?.via, primary?.appid).asAnswer()
    }

    override suspend fun quit(id: String): Answer = connection.call { quitGame(id).asAnswer() }
}

private class PythiaSharedArtwork(private val connection: PythiaConnection) : GamingArtwork {
    @Composable
    override fun Art(source: String, contentScale: ContentScale, modifier: Modifier, onFailed: () -> Unit) {
        GameCover(
            connection,
            source.removePrefix(COVER_PREFIX),
            imageModifier = modifier,
            contentScale = contentScale,
            onImageUnavailable = onFailed,
        )
    }
}
