package dev.mytop.pythia.ui

import dev.droidtop.library.theme.EsDeTransitionAnimation
import dev.droidtop.library.theme.EsDeViewTransition
import dev.droidtop.shell.gamepad.theme.EsDeAnimatedViews
import dev.droidtop.shell.gamepad.theme.rememberEsDeViewSnapshot
import dev.droidtop.shell.gamepad.theme.EsDeTransitionContext
import dev.droidtop.shell.gamepad.theme.EsDeLayerMotion
import dev.droidtop.shell.gamepad.theme.esDeStationaryLayer
import dev.droidtop.shell.gamepad.theme.motionIn
import dev.droidtop.shell.gamepad.theme.EsDeGameSelections
import dev.droidtop.shell.gamepad.theme.EsDeSystemContext
import dev.droidtop.shell.gamepad.theme.EsDeViewLayer
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.droidtop.shell.gamepad.ShellWindow
import dev.mytop.pythia.ui.backend.Card
import kotlinx.serialization.json.*

internal data class ThemedBackdropSnapshot(
    val layers: List<ThemeBackdropLayer>,
    val games: EsDeGameSelections<Card>,
    val system: EsDeSystemContext?,
    val metadata: ThemeGameMetadata?,
)

@Composable
internal fun PythiaLibraryBackdropPass(
    snapshot: ThemedBackdropSnapshot,
    pass: EsDeViewLayer,
    group: String,
    animate: Boolean,
    animations: Map<EsDeViewTransition, EsDeTransitionAnimation>,
    geometry: ShellWindow,
    connection: PythiaConnection,
    menuOpen: Boolean,
) {
    val draw: @Composable (ThemedBackdropSnapshot, EsDeTransitionContext?) -> Unit = { view, transition ->
        val layers = remember(view.layers, pass) { view.layers.filter { it.pass == pass } }
        if (layers.isNotEmpty()) {
            Box(Modifier.fillMaxSize()) {
                layers.forEach { layer ->
                    val motion = layer.element.motionIn(transition)
                    if (motion != EsDeLayerMotion.HIDDEN) {
                        val position = Modifier.esDeStationaryLayer(motion, transition)
                        key(layer.element.key) {
                            PythiaThemeBackdrop(
                                listOf(layer), geometry.widthDp.dp, geometry.heightDp.dp,
                                connection, view.games, menuOpen, view.system, position, gameMetadata = view.metadata,
                            )
                        }
                    }
                }
            }
        }
    }
    if (animate) {
        EsDeAnimatedViews(group, animations, Modifier.fillMaxSize()) { _, transition ->
            draw(rememberEsDeViewSnapshot(snapshot, transition.outgoing), transition)
        }
    } else {
        draw(snapshot, null)
    }
}
