package dev.mytop.pythia.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import dev.droidtop.library.theme.boolOrNull
import dev.droidtop.library.theme.EsDeThemeElement
import dev.droidtop.library.theme.EsDeTransitionAnimation
import dev.droidtop.library.theme.EsDeViewTransition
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
import dev.droidtop.shell.gamepad.theme.gameSelectorSpecs
import dev.droidtop.shell.gamepad.theme.EsDeSystemLayer
import dev.droidtop.shell.gamepad.theme.EsDeLayerMotion
import dev.droidtop.shell.gamepad.theme.EsDeTransitionContext
import dev.droidtop.shell.gamepad.theme.motionIn
import dev.droidtop.shell.gamepad.theme.EsDeViewLayer
import dev.droidtop.shell.gamepad.theme.rememberEsDeSystemFade
import dev.mytop.pythia.ui.backend.Card
import dev.droidtop.shell.gamepad.theme.EsDePrimaryImage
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
    systems: List<String>,
    systemNames: Map<String, String>,
    themeSource: PythiaThemeSource?,
    systemTransition: EsDeTransitionAnimation,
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
        systemsWithAllGames.associateWith { systemNames.systemDisplayName(it) }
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
    val fade = rememberEsDeSystemFade(initialIndex, systemTransition)
    val camera = remember { mutableFloatStateOf(initialIndex.toFloat()) }
    val cameraMoving by remember(camera) { derivedStateOf { EsDeSystemSlide.animating(camera.floatValue) } }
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
    val slideHorizontal = EsDeSystemSlide.slidesHorizontally(primary.type, primary.strOrNull("type"))
    val image: @Composable (EsDePrimaryImage) -> Unit = { request ->
        assets.bitmaps[request.path]?.let { PythiaThemePrimaryImage(it, request) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = maxWidth
        val height = maxHeight
        val fadeAbovePrimary = primary.boolOrNull("fadeAbovePrimary") == true
        val drawPass: @Composable (EsDeViewLayer) -> Unit = { pass ->
            val slide = systemTransition == EsDeTransitionAnimation.SLIDE
            val splitStationary = slide && cameraMoving
            val systemSlide = EsDeTransitionContext(
                EsDeViewTransition.SYSTEM_TO_SYSTEM, systemTransition,
                running = splitStationary, outgoing = false, displacement = 0f,
            )
            val drawSystem: @Composable (Int, Boolean, () -> Float) -> Unit = { index, stationaryPass, displacement ->
                val system = systemsWithAllGames[index]
                val layers = assets.systems[system]?.layers ?: rootLayers
                val passLayers = remember(layers, pass, splitStationary, stationaryPass) {
                    layers.filter { layer ->
                        layer.pass == pass && (!splitStationary ||
                            (layer.element.motionIn(systemSlide) == EsDeLayerMotion.STATIONARY) == stationaryPass)
                    }
                }
                if (passLayers.isNotEmpty()) {
                    val games = if (system == null) cards else cardsBySystem[system].orEmpty()
                    val context = remember(system, labels, games) {
                        EsDeSystemContext(labels[system], games.size, games.count { it.favourite }, countsOnly = false)
                    }
                    PythiaThemeBackdrop(
                        passLayers, width, height, connection, selections.getValue(system), menuOpen, context,
                        modifier = Modifier.graphicsLayer {
                            if (pass == EsDeViewLayer.ABOVE_PRIMARY && fadeAbovePrimary) alpha = 1f - fade.opacity.value
                            if (slideHorizontal) translationX = displacement() * size.width
                            else translationY = displacement() * size.height
                        },
                    )
                }
            }
            if (slide) {
                EsDeSystemLayer(camera, items.size) { index, displacement ->
                    drawSystem(index, false, displacement)
                }
                if (splitStationary) drawSystem(initialIndex, true) { 0f }
            } else {
                drawSystem(fade.elementIndex.coerceIn(items.indices), false) { 0f }
            }
        }
        drawPass(EsDeViewLayer.BELOW_PRIMARY)
        if (systemTransition == EsDeTransitionAnimation.FADE) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.opacity.value }.background(Color.Black))
        }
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
        val focusedLayers = assets.systems[systemsWithAllGames[fade.elementIndex.coerceIn(items.indices)]]?.layers ?: rootLayers
        val windowLayers = remember(focusedLayers) { focusedLayers.filter { it.pass == EsDeViewLayer.WINDOW } }
        PythiaThemeWindow(windowLayers, width, height, menuOpen)
        LaunchedEffect(focus) { requestFocusWhenAttached(focus, "Themed Home system list") }
    }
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
