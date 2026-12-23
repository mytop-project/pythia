package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.lib.ui.format.GameAction
import dev.droidtop.library.LibraryEntry
import dev.droidtop.library.LibraryEntryKind
import dev.droidtop.library.PcInfo
import dev.droidtop.shell.gamepad.GamingSection
import dev.droidtop.shell.gamepad.host.GamingArtwork
import dev.droidtop.shell.gamepad.host.GamingHost
import dev.droidtop.shell.gamepad.host.GamingLauncher
import dev.droidtop.shell.gamepad.host.GamingLibrary
import dev.droidtop.shell.gamepad.host.GamingPlayAction
import dev.droidtop.shell.gamepad.host.GamingPlayState
import dev.droidtop.shell.gamepad.host.GamingRunner
import dev.droidtop.shell.gamepad.host.GamingTraceEvent
import dev.mytop.pythia.ui.backend.Card
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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
    moreDownloads: () -> Unit = {},
    activity: () -> Unit = {},
): GamingHost = GamingHost(
    library = PythiaSharedLibrary(connection, scope),
    launcher = PythiaSharedLauncher(connection, scope),
    artwork = PythiaSharedArtwork(connection),
    sections = PythiaGamingSections.sections,
    collections = PythiaSharedCollections(connection, scope),
    details = PythiaSharedDetails(connection, activity),
    settingsCatalog = pythiaSettingsCatalog(PythiaSettingsState(connection, scope)),
    downloads = PythiaGamingDownloads(connection, moreDownloads),
    device = PythiaGamingDevice(connection),
    systems = PythiaGamingSystems(connection, scope),
    homeFeed = PythiaGamingFeed(connection, scope),
    quickPanels = PythiaQuickPanels(connection),
)

/**
 * What a game's page needs when Pythia's own screens draw the shared one (the shared shell is off): the library, the
 * launcher, pictures, collections and the page's answers. [trace] hears what the page does (the keyboard smoke).
 */
internal fun pythiaGamePageHost(
    connection: PythiaConnection,
    scope: CoroutineScope,
    activity: () -> Unit = {},
    trace: ((GamingTraceEvent) -> Unit)? = null,
): GamingHost = GamingHost(
    library = PythiaSharedLibrary(connection, scope),
    launcher = PythiaSharedLauncher(connection, scope),
    artwork = PythiaSharedArtwork(connection),
    sections = PythiaGamingSections.sections,
    collections = PythiaSharedCollections(connection, scope),
    details = PythiaSharedDetails(connection, activity),
    trace = trace,
)

private fun Answer.withLaunchActivityWarning(message: String): String =
    listOfNotNull(message, (this as? Answer.Ok)?.fields?.get("activity_warning")?.text()).joinToString(" ")

/**
 * Does what a game's Play button says and, for Play, waits for the backend to see the game run or stop: a few checks two
 * seconds apart (Steam gets a minute to start its client). A game that exits with an error while starting answers an
 * error with its exit code; one that could not be confirmed either way is not a failure. [starting] is told the runner
 * just before a game is started; [running] once the backend reports it running.
 */
internal suspend fun pythiaLaunchAndConfirm(
    connection: PythiaConnection,
    id: String,
    starting: (runner: String?) -> Unit = {},
    running: () -> Unit = {},
): Answer {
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
    val playing = play.action == GameAction.PLAY
    if (playing) starting(play.runnerName)
    val afterEvent = connection.events.value.firstOrNull()?.number ?: 0L
    val launch = connection.launchGame(id, play.action.name.lowercase(), primary?.via, primary?.appid)
    val launched = launch.asAnswer()
    val result = (launch as? TypedAnswer.Ok)?.value ?: return launched
    if (!playing || result.install == true) return launched
    val via = result.via
    repeat(if (via == "steam") 30 else 5) {
        delay(2_000)
        val active = connection.runningGames()
        if (active is TypedAnswer.Ok && active.value.confirmsLaunch(id, via)) {
            running()
            return launched
        }
        // A matching stop event settles the attempt even if the running list could not be read.
        val stopped = connection.launchStop(id, afterEvent, via)
        val code = stopped?.exitCode
        if (code != null && code != 0L) {
            return Answer.Error(launched.withLaunchActivityWarning("Game exited during startup (code $code)."))
        }
        if (stopped != null) return launched
    }
    return launched
}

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
        if (name.isNullOrBlank()) Answer.Unavailable("A name is needed.") else connection.call { renameGame(id, name) }

    override suspend fun forget(id: String): Answer = connection.call { forgetGame(id) }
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

    override suspend fun launch(id: String): Answer = pythiaLaunchAndConfirm(connection, id).also {
        if (it is Answer.Ok) connection.refreshGames()
    }

    override suspend fun quit(id: String): Answer = connection.call { quitGame(id).asAnswer() }

    override suspend fun runners(id: String): List<GamingRunner> = pythiaRunners(connection, id)

    override suspend fun chooseRunner(id: String, runnerId: String?): Answer = pythiaChooseRunner(connection, id, runnerId)
}

private class PythiaSharedArtwork(private val connection: PythiaConnection) : GamingArtwork {
    @Composable
    override fun Art(source: String, contentScale: ContentScale, modifier: Modifier, onFailed: () -> Unit) {
        // A game page's own pictures (hero, logo, screenshots) name their role; a card's cover names only the game.
        val art = pythiaArtParts(source)
        if (art != null) {
            GameCover(
                connection,
                art.first,
                role = art.second,
                expectedUri = art.third,
                imageModifier = modifier,
                contentScale = contentScale,
                onImageUnavailable = onFailed,
            )
            return
        }
        GameCover(
            connection,
            source.removePrefix(COVER_PREFIX),
            imageModifier = modifier,
            contentScale = contentScale,
            onImageUnavailable = onFailed,
        )
    }
}
