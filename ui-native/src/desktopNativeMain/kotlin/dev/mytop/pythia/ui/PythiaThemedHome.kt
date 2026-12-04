package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import dev.droidtop.library.theme.EsDeThemeElement
import dev.droidtop.library.theme.EsDeTransitionAnimation
import dev.droidtop.library.theme.systemLogoPaths
import dev.droidtop.library.theme.esDePrimaryArtwork
import dev.droidtop.shell.gamepad.restoredFocusIndex
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.theme.EsDeSystemBrowser
import dev.droidtop.shell.gamepad.theme.EsDePrimaryEntry
import dev.droidtop.shell.gamepad.theme.EsDeSystemContext
import dev.droidtop.shell.gamepad.theme.EsDeGameSelectorSpec
import dev.droidtop.shell.gamepad.theme.GameSelector
import dev.droidtop.shell.gamepad.theme.gameSelectorSpecs
import dev.mytop.pythia.ui.backend.Card
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun Map<String, String>.systemDisplayName(systemId: String?): String =
    systemId?.let { get(it)?.takeIf(String::isNotBlank) ?: it } ?: "All games"

@Composable
internal fun PythiaThemedHome(
    primary: EsDeThemeElement,
    connection: PythiaConnection,
    cards: List<Card>,
    rootLayers: List<ThemeBackdropLayer>,
    rootSelectors: Map<String, EsDeGameSelectorSpec>,
    menuOpen: Boolean,
    canPlaceInitialFocus: Boolean,
    systems: List<String>,
    systemNames: Map<String, String>,
    themeSource: PythiaThemeSource?,
    systemTransition: EsDeTransitionAnimation,
    currentSystem: String?,
    onFocusSystem: (String?) -> Unit,
    onOpenSystem: (String?) -> Unit,
    drawWindow: @Composable (List<ThemeBackdropLayer>, Dp, Dp) -> Unit,
    onInitialSystemFocus: (String?) -> Unit = {},
) {
    val primaryArtwork = remember(primary) { esDePrimaryArtwork(primary) }
    val defaultPath = primaryArtwork.defaultImage
    val imagePaths = primaryArtwork.skinImages
    val systemsWithAllGames = remember(systems) { listOf(null) + systems }
    val labels = remember(systemsWithAllGames, systemNames) {
        systemsWithAllGames.associateWith { systemNames.systemDisplayName(it) }
    }
    val assets by key(primary, themeSource) {
        produceState(HomeThemeAssets(), labels) {
            value = withContext(Dispatchers.Default) {
                val decoded = mutableMapOf<String, ImageBitmap?>()
                fun canDraw(path: String) = if (path in decoded) decoded[path] != null else {
                    val bitmap = loadThemedHomeImage(path)
                    decoded[path] = bitmap
                    bitmap != null
                }
                imagePaths.forEach { canDraw(it) }
                val fonts = mutableMapOf<String, FontFamily?>()
                val systems = labels.mapValues { (system, label) ->
                    val theme = themeSource?.systemTheme(system, label)
                    val candidates = theme?.systemLogoPaths().orEmpty() + listOfNotNull(defaultPath)
                    HomeSystemTheme(
                        selectors = theme?.views?.get("system")?.gameSelectorSpecs(),
                        logo = candidates.takeUnless { primary.type == "textlist" }?.firstOrNull(::canDraw),
                        layers = theme?.views?.get("system")?.let { view ->
                            loadPythiaThemeLayers(view, { path ->
                                canDraw(path)
                                decoded[path]
                            }, { path -> fonts.getOrPut(path) { loadPythiaThemeFont(path) } })
                        },
                    )
                }
                HomeThemeAssets(
                    bitmaps = decoded.mapNotNull { (path, bitmap) -> bitmap?.let { path to it } }.toMap(),
                    systems = systems,
                    fontFamily = loadPythiaThemeFont(primary),
                )
            }
        }
    }
    val items = systemsWithAllGames.map { system ->
        EsDePrimaryEntry(
            key = system?.let { "system:$it" } ?: "all-games",
            label = labels.getValue(system),
            logoPath = assets.systems[system]?.logo,
            onSelect = { onOpenSystem(system) },
        )
    }
    val cardsBySystem = remember(cards) {
        buildMap {
            cards.forEach { card ->
                card.systems.distinct().forEach { system ->
                    getOrPut(system) { mutableListOf<Card>() }.add(card)
                }
            }
        }
    }
    val selections = remember(systemsWithAllGames, cards, cardsBySystem, assets.systems, rootSelectors) {
        systemsWithAllGames.associateWith { system ->
            val games = if (system == null) cards else cardsBySystem[system].orEmpty()
            val specs = assets.systems[system]?.selectors ?: rootSelectors
            GameSelector.selectForView(
                games, specs,
                lastPlayed = Card::lastPlayed,
                playCount = Card::playcount,
            )
        }
    }
    val cue = LocalPythiaThemeCue.current
    EsDeSystemBrowser(
        primary = primary,
        items = items,
        focusedIndex = restoredFocusIndex(systemsWithAllGames, currentSystem),
        animation = systemTransition,
        fontFamily = assets.fontFamily,
        onFocus = { index ->
            val system = systemsWithAllGames[index]
            if (system != currentSystem && PadModality.showsFocus) cue(UiSound.SYSTEM)
            onFocusSystem(system)
        },
        image = { request ->
            assets.bitmaps[request.path]?.let { PythiaThemePrimaryImage(it, request) }
        },
        layers = { index, pass ->
            (assets.systems[systemsWithAllGames[index]]?.layers ?: rootLayers).filter { it.pass == pass }
        },
        element = ThemeBackdropLayer::element,
        drawLayers = { index, layers, width, height, modifier ->
            val system = systemsWithAllGames[index]
            val games = if (system == null) cards else cardsBySystem[system].orEmpty()
            val context = remember(system, labels, games) {
                EsDeSystemContext(labels[system], games.size, games.count { it.favourite }, countsOnly = false)
            }
            PythiaThemeBackdrop(
                layers, width, height, connection, selections.getValue(system), menuOpen, context, modifier,
            )
        },
        drawWindow = drawWindow,
        canPlaceInitialFocus = canPlaceInitialFocus,
        onInitialFocus = { onInitialSystemFocus(systemsWithAllGames[it]) },
    )
}

private data class HomeThemeAssets(
    val bitmaps: Map<String, ImageBitmap> = emptyMap(),
    val systems: Map<String?, HomeSystemTheme> = emptyMap(),
    val fontFamily: FontFamily? = null,
)

private data class HomeSystemTheme(
    val selectors: Map<String, EsDeGameSelectorSpec>?,
    val logo: String?,
    val layers: List<ThemeBackdropLayer>?,
)
