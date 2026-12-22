package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.shell.gamepad.GamingSection
import dev.droidtop.shell.gamepad.GamingShellContent
import dev.droidtop.shell.gamepad.LocalCatalogRendererHost
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Where to land in Pythia's own screens, for what the shared Gaming Mode does not draw yet. */
internal data class PythiaScreenRequest(
    val section: GamingSection = GamingSection.HOME,
    val page: String? = null,
    val gameId: String? = null,
)

/**
 * Home, the left menu, PC Games and a game's page are the shared Gaming Mode's. Adding games, Downloads, Settings and
 * a game's versions and saves are still
 * Pythia's own [screens], which come back here when they would show their Home. With no games yet (or no backend)
 * Pythia's own screens show, since they are where games are added.
 */
@Composable
internal fun PythiaFrontDoor(
    connection: PythiaConnection,
    enabled: Boolean,
    openGame: String? = null,
    startSection: GamingSection = GamingSection.HOME,
    screens: @Composable (PythiaScreenRequest?, (() -> Unit)?) -> Unit,
) {
    if (!enabled) {
        screens(null, null)
        return
    }
    val scope = rememberCoroutineScope()
    var request by remember(connection) { mutableStateOf<PythiaScreenRequest?>(null) }
    val host = remember(connection) {
        pythiaGamingHost(
            connection, scope,
            moreDownloads = { request = PythiaScreenRequest(page = "Downloads") },
        )
    }
    val games by host.library.games.collectAsState()
    val current = request
    when {
        current != null -> key(current) { screens(current) { request = null } }
        games.isNullOrEmpty() -> screens(null, null)
        else -> {
            LaunchedEffect(Unit) { uiLog("ui: showing shared Home games=${games?.size}") }
            // The shared Settings renderer draws Pythia's catalogs with Pythia's pickers (tracker #1002, A5).
            val catalogHost = remember(connection) { pythiaCatalogRendererHost(connection, scope) }
            CompositionLocalProvider(LocalCatalogRendererHost provides catalogHost) {
                GamingShellContent(
                    host,
                    onManageGame = { request = PythiaScreenRequest(GamingSection.PC_GAMES, gameId = it.id) },
                    openGameAtStart = openGame,
                    onManageLibrary = { request = PythiaScreenRequest(GamingSection.PC_GAMES) },
                    sectionAtStart = startSection,
                    page = { section ->
                        LaunchedEffect(section) {
                            request = when (section) {
                                GamingSection.DOWNLOADS -> PythiaScreenRequest(page = "Downloads")
                                GamingSection.SETTINGS -> PythiaScreenRequest(page = "Settings")
                                else -> PythiaScreenRequest(GamingSection.PC_GAMES)
                            }
                        }
                    },
                )
            }
        }
    }
}

/**
 * CI: the shared Home's calls against the real backend. The library arrives, the window is left up for a screenshot,
 * then one game starts, is seen running and is stopped.
 */
internal suspend fun checkSharedHome(connection: PythiaConnection): Boolean = coroutineScope {
    val host = pythiaGamingHost(connection, this)
    val games = host.library.games.first { !it.isNullOrEmpty() }.orEmpty()
    delay(4_000)
    uiLog("smoke: ready")
    delay(4_000)
    val game = games.firstOrNull { it.id == "launch-fixture" } ?: games.first()
    val started = host.launcher.launch(game.id)
    uiLog("smoke: launch id=${game.id} answer=$started")
    var passed = false
    if (started is Answer.Ok) {
        host.launcher.running.first { game.id in it }
        val stopped = host.launcher.quit(game.id)
        uiLog("smoke: quit answer=$stopped")
        passed = stopped is Answer.Ok
    }
    coroutineContext.cancelChildren()
    passed
}
