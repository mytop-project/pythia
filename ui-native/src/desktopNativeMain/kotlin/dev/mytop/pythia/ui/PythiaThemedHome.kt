package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import dev.droidtop.library.theme.EsDeThemeElement
import dev.droidtop.library.theme.EsDeSystemSlide
import dev.droidtop.library.theme.strOrNull
import dev.droidtop.library.theme.systemLogoPaths
import dev.droidtop.library.theme.pathOrNull
import dev.droidtop.shell.gamepad.requestFocusWhenAttached
import dev.droidtop.shell.gamepad.theme.EsDePrimaryList
import dev.droidtop.shell.gamepad.theme.esDePrimaryBounds
import dev.droidtop.shell.gamepad.theme.EsDePrimaryEntry
import dev.droidtop.shell.gamepad.theme.EsDeSystemContext
import dev.droidtop.shell.gamepad.theme.EsDeGameSelectorSpec
import dev.droidtop.shell.gamepad.theme.GameSelector
import dev.droidtop.shell.gamepad.theme.gameSelectorSpec
import dev.droidtop.shell.gamepad.theme.EsDeSystemLayer
import dev.droidtop.shell.gamepad.theme.EsDeViewLayer
import dev.mytop.pythia.ui.backend.Card
import dev.droidtop.shell.gamepad.theme.EsDePrimaryImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PythiaThemedHome(
    primary: EsDeThemeElement,
    connection: PythiaConnection,
    cards: List<Card>,
    rootLayers: List<ThemeBackdropLayer>,
    rootSelector: EsDeGameSelectorSpec?,
    menuOpen: Boolean,
    systems: List<String>,
    systemNames: Map<String, String>,
    themeSource: PythiaThemeSource?,
    currentSystem: String?,
    onFocusSystem: (String?) -> Unit,
    onOpenSystem: (String?) -> Unit,
) {
    val defaultPath = primary.pathOrNull("defaultImage").takeUnless { primary.type == "textlist" }
    val imagePaths = when (primary.type) {
        "textlist" -> listOfNotNull(primary.pathOrNull("selectorImagePath"))
        "grid" -> listOfNotNull(defaultPath, primary.pathOrNull("backgroundImage"), primary.pathOrNull("selectorImage"))
        else -> listOfNotNull(defaultPath)
    }.distinct()
    val systemsWithAllGames = remember(systems) { listOf(null) + systems }
    val labels = remember(systemsWithAllGames, systemNames) {
        systemsWithAllGames.associateWith { system -> system?.let { systemNames[it] ?: it } ?: "All games" }
    }
    val assets by produceState(HomeThemeAssets(), primary, themeSource, labels) {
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
                    selector = theme?.views?.get("system")?.gameSelectorSpec(),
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
    val items = systemsWithAllGames.map { system ->
        EsDePrimaryEntry(
            key = system?.let { "system:$it" } ?: "all-games",
            label = labels.getValue(system),
            logoPath = assets.systems[system]?.logo,
            onSelect = { onOpenSystem(system) },
        )
    }
    val focus = remember { FocusRequester() }
    val initialIndex = systemsWithAllGames.indexOf(currentSystem).coerceAtLeast(0)
    val camera = remember { mutableFloatStateOf(initialIndex.toFloat()) }
    val onFocus: (Int) -> Unit = { index ->
        if (primary.type != "carousel") camera.floatValue = index.toFloat()
        onFocusSystem(systemsWithAllGames.getOrNull(index))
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
    val selections = remember(systemsWithAllGames, cards, cardsBySystem, assets.systems, rootSelector) {
        systemsWithAllGames.associateWith { system ->
            val games = if (system == null) cards else cardsBySystem[system].orEmpty()
            val spec = assets.systems[system]?.selector ?: rootSelector ?: EsDeGameSelectorSpec()
            GameSelector.select(
                games, spec.gameCount, spec.allowDuplicates, spec.selection,
                lastPlayed = Card::lastPlayed,
                playCount = Card::playcount,
            )
        }
    }
    val slideHorizontal = EsDeSystemSlide.slidesHorizontally(primary.type, primary.strOrNull("type"))
    val image: @Composable (EsDePrimaryImage) -> Unit = { request ->
        assets.bitmaps[request.path]?.let { PythiaThemePrimaryImage(it, request) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = maxWidth
        val height = maxHeight
        val drawPass: @Composable (EsDeViewLayer) -> Unit = { pass ->
            EsDeSystemLayer(camera, items.size) { index, displacement ->
                val system = systemsWithAllGames[index]
                val layers = assets.systems[system]?.layers ?: rootLayers
                val passLayers = remember(layers, pass) { layers.filter { it.pass == pass } }
                if (passLayers.isNotEmpty()) {
                    val games = if (system == null) cards else cardsBySystem[system].orEmpty()
                    val context = remember(system, labels, games) {
                        EsDeSystemContext(labels[system], games.size, games.count { it.favourite }, countsOnly = false)
                    }
                    PythiaThemeBackdrop(
                        passLayers, width, height, connection, selections[system].orEmpty(), menuOpen, context,
                        modifier = Modifier.graphicsLayer {
                            if (slideHorizontal) translationX = displacement() * size.width
                            else translationY = displacement() * size.height
                        },
                    )
                }
            }
        }
        drawPass(EsDeViewLayer.BELOW_PRIMARY)
        EsDePrimaryList(
            element = primary,
            items = items,
            firstItemFocus = focus,
            modifier = Modifier.esDePrimaryBounds(primary, width, height),
            screenWidth = maxWidth,
            screenHeight = maxHeight,
            initialFocusIndex = initialIndex,
            fontFamily = assets.fontFamily,
            onFocusedIndexChanged = onFocus,
            onCamOffsetChanged = { camera.floatValue = it },
            image = image,
        )
        drawPass(EsDeViewLayer.ABOVE_PRIMARY)
        val focusedLayers = assets.systems[systemsWithAllGames[initialIndex]]?.layers ?: rootLayers
        val windowLayers = remember(focusedLayers) { focusedLayers.filter { it.pass == EsDeViewLayer.WINDOW } }
        PythiaThemeClocks(windowLayers, width, height, menuOpen)
        LaunchedEffect(focus) { requestFocusWhenAttached(focus, "Themed Home system list") }
    }
}

private data class HomeThemeAssets(
    val bitmaps: Map<String, ImageBitmap> = emptyMap(),
    val systems: Map<String?, HomeSystemTheme> = emptyMap(),
    val fontFamily: FontFamily? = null,
)

private data class HomeSystemTheme(
    val selector: EsDeGameSelectorSpec?,
    val logo: String?,
    val layers: List<ThemeBackdropLayer>?,
)
