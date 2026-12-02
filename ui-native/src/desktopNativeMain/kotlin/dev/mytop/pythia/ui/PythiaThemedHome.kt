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
    currentSystem: String?,
    onFocusSystem: (String?) -> Unit,
    onOpenSystem: (String?) -> Unit,
) {
    val textList = primary.type == "textlist"
    val imagePath = primary.pathOrNull(if (textList) "selectorImagePath" else "defaultImage")
    val bitmap by produceState<ImageBitmap?>(null, imagePath) {
        value = withContext(Dispatchers.Default) { imagePath?.let(::loadThemedHomeImage) }
    }
    val systemsWithAllGames = listOf(null) + systems
    val items = systemsWithAllGames.map { system ->
        EsDePrimaryEntry(
            key = system?.let { "system:$it" } ?: "all-games",
            label = system ?: "All games",
            logoPath = imagePath.takeIf { bitmap != null && !textList },
            onSelect = { onOpenSystem(system) },
        )
    }
    val focus = remember { FocusRequester() }
    val onFocus: (Int) -> Unit = { onFocusSystem(systemsWithAllGames.getOrNull(it)) }
    val image: @Composable (EsDePrimaryImage) -> Unit = { request ->
        bitmap?.takeIf { request.path == imagePath }?.let {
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
        if (textList) {
            EsDeTextList(
                primary, items, focus, modifier, onFocus, maxWidth, maxHeight,
                initialFocusIndex = initialIndex,
                image = image,
            )
        } else {
            EsDeCarousel(
                primary, items, focus, modifier, onFocus, maxWidth, maxHeight,
                initialFocusIndex = initialIndex,
                image = image,
            )
        }
        LaunchedEffect(focus) { requestFocusWhenAttached(focus, "Themed Home system list") }
    }
}
