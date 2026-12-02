package dev.mytop.pythia.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.QuickGlyph
import dev.droidtop.shell.gamepad.QuickGlyphIcon
import dev.droidtop.shell.gamepad.pc.GamingCapsuleStatusBadge
import dev.droidtop.shell.gamepad.pc.GamingPcCapsule
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.onPad
import dev.mytop.pythia.ui.backend.Card

@Composable
internal fun PythiaGameCapsule(
    connection: PythiaConnection,
    game: Card,
    caption: String,
    selected: Boolean,
    width: Dp,
    onOpen: (Rect?) -> Unit,
    modifier: Modifier = Modifier,
    hero: Boolean = false,
    aspect: Float = 2f / 3f,
    nameUnder: Boolean = false,
    thumbnail: Boolean = false,
    onPlay: ((Rect?) -> Unit)? = null,
) {
    var coordinates by remember(game.id) { mutableStateOf<LayoutCoordinates?>(null) }
    val open = {
        onOpen(coordinates.visibleBoundsInRoot())
    }
    val cover = "cover".takeIf { it in game.art }
    val landscape = "background".takeIf { hero && it in game.art }
    val banner = "banner".takeIf { hero && it in game.art }
    GamingPcCapsule(
        id = game.id,
        title = game.title,
        kindLabel = game.runner ?: game.systems.firstOrNull().orEmpty(),
        favorite = game.favourite,
        art = if (hero) landscape else cover,
        alternateArt = banner,
        boxOverBlur = cover.takeIf { hero },
        caption = caption,
        selected = selected,
        ring = selected,
        width = width,
        onTap = open,
        onLongPress = open,
        modifier = modifier.onGloballyPositioned { coordinates = it }.onPad(mapAction = { it.gamingAction() }) { press ->
            when (press.action) {
                GamepadAction.A -> open()
                GamepadAction.X -> {
                    val play = onPlay ?: return@onPad false
                    play(coordinates.visibleBoundsInRoot())
                }
                else -> return@onPad false
            }
            true
        }.semantics {
            onClick {
                open()
                true
            }
        }.focusable(),
        hero = hero,
        aspect = aspect,
        nameUnder = nameUnder,
        onSelectedBounds = null,
        capsuleArt = { role, _, wholeIfWide, unavailable ->
            GameCover(
                connection, game.id, thumbnail = thumbnail && role == "cover", role = role, imageModifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop, onImageUnavailable = unavailable, wholeIfWide = wholeIfWide,
            )
        },
        softArt = { role ->
            GameCover(connection, game.id, thumbnail = true, role = role, imageModifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        },
        portraitArt = { role, artModifier -> GameCover(connection, game.id, role = role, imageModifier = artModifier) },
        badges = {
            when {
                game.hasUpdate -> GamingCapsuleStatusBadge("Update", MenuTokens.Affirmative, MenuTokens.OnSelected) {
                    QuickGlyphIcon(QuickGlyph.UPDATE, MenuTokens.OnSelected, it)
                }
                !game.installed && game.stores.isNotEmpty() ->
                    GamingCapsuleStatusBadge("Not installed", MenuTokens.Scrim, MenuTokens.OnSurface) {
                        QuickGlyphIcon(QuickGlyph.DOWNLOAD, MenuTokens.OnSurface, it)
                    }
                else -> Unit
            }
        },
    )
}


internal fun LayoutCoordinates?.visibleBoundsInRoot(): Rect? =
    this?.takeIf { it.isAttached }?.boundsInRoot()?.takeIf { it.width > 0f && it.height > 0f }
