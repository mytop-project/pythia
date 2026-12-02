package dev.mytop.pythia.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.text.font.FontFamily
import dev.droidtop.library.theme.EsDeImageTypes
import dev.droidtop.library.theme.EsDeThemeElement
import dev.droidtop.shell.gamepad.theme.esDeGamelistEntries
import dev.droidtop.library.theme.pathOrNull
import dev.droidtop.library.theme.strOrNull
import dev.droidtop.shell.gamepad.requestFocusWhenAttached
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadCadence
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.input.onPad
import dev.droidtop.shell.gamepad.theme.EsDeHeadlessGameList
import dev.droidtop.shell.gamepad.theme.EsDePrimaryEntry
import dev.droidtop.shell.gamepad.theme.EsDePrimaryImage
import dev.droidtop.shell.gamepad.theme.EsDePrimaryList
import dev.droidtop.shell.gamepad.theme.esDePrimaryBounds
import dev.mytop.pythia.ui.backend.Card
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PythiaThemedGamelist(
    element: EsDeThemeElement?,
    connection: PythiaConnection,
    games: List<Card>,
    inCollection: Boolean,
    initialGame: String?,
    restoreFocus: String?,
    onFocusRestored: () -> Unit,
    onFocusGame: (String?) -> Unit,
    onOpenGame: (String) -> Unit,
    onStepSystem: (Int) -> Boolean,
    focusOnOpen: Boolean,
    modifier: Modifier = Modifier,
    focusRevision: Int = 0,
) {
    val assets by produceState(GamelistThemeAssets(), element) {
        value = withContext(Dispatchers.Default) {
            val images = listOfNotNull(
                element.pathOrNull("defaultImage"),
                element.pathOrNull("selectorImagePath"),
                element.pathOrNull("selectorImage"),
                element.pathOrNull("backgroundImage"),
            ).distinct().mapNotNull { path -> loadThemedHomeImage(path)?.let { path to it } }.toMap()
            GamelistThemeAssets(images, element?.let(::loadPythiaThemeFont))
        }
    }
    val defaultImage = element.pathOrNull("defaultImage")?.takeIf { it in assets.images }
    val roles = remember(element) {
        if (element == null || element.type == "textlist") emptyList() else
            EsDeImageTypes.gamelistLookupOrder(EsDeImageTypes.forPrimaryElement(element.strOrNull("imageType")))
                .flatMap(::pythiaArtworkRoles).distinct()
    }
    var failedArtwork by remember(element, games) { mutableStateOf(emptySet<String>()) }
    val artwork = remember(games, roles, failedArtwork) {
        buildMap {
            for (game in games) {
                for (role in roles) {
                    if (!game.canRequestThemeArtwork(role)) continue
                    val imageKey = "game:${game.id}:$role"
                    if (imageKey !in failedArtwork) {
                        put(game.id, GamelistArtwork(imageKey, role))
                        break
                    }
                }
            }
        }
    }
    val artworkByKey = remember(artwork) { artwork.entries.associateBy { it.value.key } }
    val openGame by rememberUpdatedState(onOpenGame)
    val items = remember(element, games, inCollection, artwork, defaultImage) {
        esDeGamelistEntries(
            element,
            inCollection,
            games.map { game ->
                EsDePrimaryEntry(
                    key = game.id,
                    label = game.title,
                    sourceSystemName = game.systems.firstOrNull(String::isNotBlank),
                    logoPath = artwork[game.id]?.key ?: defaultImage,
                    favorite = game.favourite,
                    onSelect = { openGame(game.id) },
                )
            },
        )
    }
    val cue = LocalPythiaThemeCue.current
    val ids = remember(games) { games.map { it.id } }
    // A confirmed search can select the first result even if the result IDs did not change.
    key(element, ids, focusRevision) {
        val focus = remember { FocusRequester() }
        // Keep the entry position through the detail round trip and list refreshes.
        val initialIndex = ids.indexOf(restoreFocus ?: initialGame).coerceAtLeast(0)
        var cursor by remember { mutableStateOf(initialIndex) }
        var hasFocus by remember { mutableStateOf(false) }
        BoxWithConstraints(
            modifier.fillMaxSize().onPad(cadence = PadCadence.THEMED_LIST) { press ->
                when (press.action) {
                    GamepadAction.LEFT -> onStepSystem(-1)
                    GamepadAction.RIGHT -> onStepSystem(1)
                    else -> false
                }
            },
        ) {
            val focusObserver = Modifier.onFocusChanged {
                hasFocus = it.hasFocus
                onFocusGame(if (hasFocus) ids.getOrNull(cursor) else null)
            }
            val onCursorChanged: (Int) -> Unit = { index ->
                if (index != cursor && PadModality.showsFocus) cue(UiSound.MOVE)
                cursor = index
                if (hasFocus) onFocusGame(ids.getOrNull(index))
            }
            if (element == null) {
                EsDeHeadlessGameList(items, focus, cursor, onCursorChanged, focusObserver.fillMaxSize())
            } else EsDePrimaryList(
                element = element,
                items = items,
                firstItemFocus = focus,
                modifier = Modifier.esDePrimaryBounds(element, maxWidth, maxHeight).then(focusObserver),
                screenWidth = maxWidth,
                screenHeight = maxHeight,
                gamelist = true,
                initialFocusIndex = initialIndex,
                fontFamily = assets.font,
                onFocusedIndexChanged = onCursorChanged,
            ) { request ->
                val gameImage = artworkByKey[request.path]
                if (gameImage != null) {
                    val (gameId, art) = gameImage
                    GameCover(
                        connection, gameId, role = art.role,
                        imageModifier = request.modifier,
                        contentScale = request.contentScale,
                        alignment = request.alignment,
                        colorFilter = request.colorFilter,
                        onImageUnavailable = { failedArtwork = failedArtwork + request.path },
                    )
                } else {
                    assets.images[request.path]?.let { PythiaThemePrimaryImage(it, request) }
                }
            }
        }
        LaunchedEffect(focus, restoreFocus, focusOnOpen) {
            val restoring = restoreFocus != null && restoreFocus in ids
            if (focusOnOpen || restoring) {
                val focused = requestFocusWhenAttached(focus, "Themed game list")
                if (focused && restoring) onFocusRestored()
            }
        }
    }
}

@Composable
internal fun PythiaThemePrimaryImage(bitmap: ImageBitmap, request: EsDePrimaryImage) {
    val painter = remember(bitmap, request.filterQuality) { BitmapPainter(bitmap, filterQuality = request.filterQuality) }
    Image(
        painter = painter,
        contentDescription = null,
        modifier = request.modifier,
        alignment = request.alignment,
        contentScale = request.contentScale,
        colorFilter = request.colorFilter,
    )
}

private data class GamelistArtwork(val key: String, val role: String)

private data class GamelistThemeAssets(
    val images: Map<String, ImageBitmap> = emptyMap(),
    val font: FontFamily? = null,
)
