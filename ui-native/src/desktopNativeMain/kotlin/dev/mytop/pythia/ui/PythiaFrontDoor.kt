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
import dev.droidtop.shell.gamepad.CatalogPopup
import dev.droidtop.shell.gamepad.GamingSection
import dev.droidtop.shell.gamepad.GamingShellContent
import dev.droidtop.shell.gamepad.LocalCatalogRendererHost
import dev.droidtop.shell.gamepad.LocalSheetNamesPage
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Where to land in Pythia's own screens, for what the shared Gaming Mode does not draw yet. */
internal data class PythiaScreenRequest(
    val section: GamingSection = GamingSection.HOME,
    val page: String? = null,
    val gameId: String? = null,
    val returnSection: GamingSection? = null,
)

/**
 * The way from Pythia's own screens back to the shared Gaming Mode: to a section, or to a game's page there (the
 * shared page is the only game page people see; Pythia's older one is left for the window checks that run without the
 * shared shell).
 */
internal class PythiaSharedReturn(private val back: (GamingSection, String?, Boolean) -> Unit) {
    operator fun invoke(section: GamingSection) = back(section, null, false)

    fun openGame(id: String, playNow: Boolean) = back(GamingSection.PC_GAMES, id, playNow)
}

/**
 * Home, the left menu, PC Games and a game's page (versions, saves and files included) are the shared Gaming Mode's.
 * Local acquisition is a shared Catalog modal over the current PC page, using Pythia's existing backend.
 * Pythia's own [screens] still provide Activity and the empty-library bootstrap.
 */
@Composable
internal fun PythiaFrontDoor(
    connection: PythiaConnection,
    enabled: Boolean,
    openGame: String? = null,
    startSection: GamingSection = GamingSection.HOME,
    screens: @Composable (PythiaScreenRequest?, PythiaSharedReturn?) -> Unit,
) {
    if (!enabled) {
        screens(null, null)
        return
    }
    val scope = rememberCoroutineScope()
    var request by remember(connection) { mutableStateOf<PythiaScreenRequest?>(null) }
    var returnTo by remember(connection) { mutableStateOf(startSection) }
    var gameOnReturn by remember(connection) { mutableStateOf(openGame) }
    var acquisition by remember(connection) { mutableStateOf(false) }
    val acquisitionState = remember(connection) { PythiaSettingsState(connection, scope) }
    fun openAcquisitionActivity() {
        acquisition = false
        request = PythiaScreenRequest(page = "Activity", returnSection = GamingSection.PC_GAMES)
    }
    val host = remember(connection) {
        pythiaGamingHost(
            connection, scope,
            moreDownloads = { request = PythiaScreenRequest(page = "Downloads") },
            activity = { request = PythiaScreenRequest(page = "Activity") },
        )
    }
    val games by host.library.games.collectAsState()
    val current = request
    when {
        current != null -> key(current) {
            screens(current, PythiaSharedReturn { section, gameId, playNow ->
                returnTo = section
                gameOnReturn = gameId
                if (gameId != null && playNow) scope.launch { host.launcher.launch(gameId) }
                request = null
            })
        }
        games.isNullOrEmpty() -> screens(null, null)
        else -> {
            LaunchedEffect(Unit) { uiLog("ui: showing shared Home games=${games?.size}") }
            // The shared Settings renderer draws Pythia's catalogs with Pythia's pickers (tracker #1002, A5).
            val catalogHost = remember(connection) { pythiaCatalogRendererHost(connection, scope) }
            CompositionLocalProvider(LocalCatalogRendererHost provides catalogHost) {
                GamingShellContent(
                    host,
                    openGameAtStart = gameOnReturn,
                    onManageLibrary = { acquisition = true },
                    sectionAtStart = returnTo,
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
                // Keep the shared PC page composed while the real shared Catalog modal owns input.
                // It has no clock/battery cluster of its own; don't reserve that space inside the popup.
                if (acquisition) {
                    val root = remember(acquisitionState) {
                        pythiaAcquisitionCatalog(acquisitionState, activity = ::openAcquisitionActivity)
                    }
                    CompositionLocalProvider(LocalSheetNamesPage provides true) {
                        CatalogPopup(root, onExit = { acquisition = false })
                    }
                }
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
