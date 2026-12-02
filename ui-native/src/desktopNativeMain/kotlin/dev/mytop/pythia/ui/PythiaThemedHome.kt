package dev.mytop.pythia.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import dev.droidtop.library.theme.EsDeThemeElement
import dev.droidtop.library.theme.pathOrNull
import dev.droidtop.shell.gamepad.requestFocusWhenAttached
import dev.droidtop.shell.gamepad.theme.EsDeCarousel
import dev.droidtop.shell.gamepad.theme.EsDeGrid
import dev.droidtop.shell.gamepad.theme.EsDePrimaryEntry
import dev.droidtop.shell.gamepad.theme.EsDePrimaryImage
import dev.droidtop.shell.gamepad.theme.EsDeTextList
import dev.droidtop.shell.gamepad.theme.positionOf
import dev.droidtop.shell.gamepad.theme.sizeOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PythiaThemedHome(
    primary: EsDeThemeElement,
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
    val assets by produceState(HomeThemeAssets(), imagePaths, themeSource, labels, primary.type) {
        value = withContext(Dispatchers.Default) {
            val decoded = mutableMapOf<String, ImageBitmap?>()
            fun canDraw(path: String) = if (path in decoded) decoded[path] != null else {
                val bitmap = loadThemedHomeImage(path)
                decoded[path] = bitmap
                bitmap != null
            }
            imagePaths.forEach { canDraw(it) }
            val logos = if (primary.type == "textlist") emptyMap() else labels.mapValues { (system, label) ->
                val candidates = themeSource?.systemLogoPaths(system, label).orEmpty() + listOfNotNull(defaultPath)
                candidates.firstOrNull(::canDraw)
            }
            HomeThemeAssets(decoded.mapNotNull { (path, bitmap) -> bitmap?.let { path to it } }.toMap(), logos)
        }
    }
    val items = systemsWithAllGames.map { system ->
        EsDePrimaryEntry(
            key = system?.let { "system:$it" } ?: "all-games",
            label = labels.getValue(system),
            logoPath = assets.logos[system],
            onSelect = { onOpenSystem(system) },
        )
    }
    val focus = remember { FocusRequester() }
    val onFocus: (Int) -> Unit = { onFocusSystem(systemsWithAllGames.getOrNull(it)) }
    val image: @Composable (EsDePrimaryImage) -> Unit = { request ->
        assets.bitmaps[request.path]?.let {
            val painter = remember(it, request.filterQuality) { BitmapPainter(it, filterQuality = request.filterQuality) }
            Image(
                painter = painter,
                contentDescription = null,
                modifier = request.modifier,
                alignment = request.alignment,
                contentScale = request.contentScale,
                colorFilter = request.colorFilter,
            )
        }
    }
    val initialIndex = systemsWithAllGames.indexOf(currentSystem).coerceAtLeast(0)
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val (width, height) = sizeOf(primary, maxWidth, maxHeight)
        val (x, y) = positionOf(primary, maxWidth, maxHeight, width, height)
        val modifier = Modifier.absoluteOffset(x = x, y = y).size(width, height)
        when (primary.type) {
            "textlist" -> EsDeTextList(
                primary, items, focus, modifier, onFocus, maxWidth, maxHeight,
                initialFocusIndex = initialIndex,
                image = image,
            )
            "grid" -> EsDeGrid(
                primary, items, focus, modifier, maxWidth, maxHeight,
                initialFocusIndex = initialIndex,
                onFocusedIndexChanged = onFocus,
                image = image,
            )
            else -> EsDeCarousel(
                primary, items, focus, modifier, onFocus, maxWidth, maxHeight,
                initialFocusIndex = initialIndex,
                image = image,
            )
        }
        LaunchedEffect(focus) { requestFocusWhenAttached(focus, "Themed Home system list") }
    }
}

private data class HomeThemeAssets(
    val bitmaps: Map<String, ImageBitmap> = emptyMap(),
    val logos: Map<String?, String?> = emptyMap(),
)
