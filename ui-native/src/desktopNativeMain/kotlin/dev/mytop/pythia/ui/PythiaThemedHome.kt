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
import dev.droidtop.shell.gamepad.theme.EsDeCarouselEntry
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
    val defaultPath = primary.pathOrNull("defaultImage")
    val bitmap by produceState<ImageBitmap?>(null, defaultPath) {
        value = withContext(Dispatchers.Default) {
            defaultPath?.let(::loadThemedHomeImage)
        }
    }
    val entries = listOf(null) + systems
    val focus = remember { FocusRequester() }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val (width, height) = sizeOf(primary, maxWidth, maxHeight)
        val (x, y) = positionOf(primary, maxWidth, maxHeight, width, height)
        EsDeCarousel(
            element = primary,
            items = entries.map { system ->
                EsDeCarouselEntry(
                    key = system?.let { "system:$it" } ?: "all-games",
                    label = system ?: "All games",
                    logoPath = defaultPath.takeIf { bitmap != null },
                    onSelect = { onOpenSystem(system) },
                )
            },
            firstItemFocus = focus,
            modifier = Modifier.absoluteOffset(x = x, y = y).size(width, height),
            onFocusedIndexChanged = { onFocusSystem(entries.getOrNull(it)) },
            screenWidth = maxWidth,
            screenHeight = maxHeight,
            initialFocusIndex = entries.indexOf(currentSystem).coerceAtLeast(0),
        ) { request ->
            bitmap?.let {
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
        LaunchedEffect(focus) { requestFocusWhenAttached(focus, "Themed Home carousel") }
    }
}
