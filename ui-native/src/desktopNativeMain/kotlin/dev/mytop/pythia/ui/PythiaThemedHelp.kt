package dev.mytop.pythia.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import dev.droidtop.library.theme.EsDeControllerFamily
import dev.droidtop.library.theme.EsDeThemeView
import dev.droidtop.library.theme.boolOrNull
import dev.droidtop.shell.gamepad.theme.EsDeThemedHelpSystem
import dev.droidtop.shell.gamepad.theme.mergedHelpSystem
import dev.droidtop.shell.gamepad.input.GamepadAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PythiaThemedHelp(
    view: EsDeThemeView,
    menuOpen: Boolean,
    hints: List<Pair<GamepadAction, String>>,
    press: (GamepadAction) -> Unit,
) {
    val element = remember(view, menuOpen) { view.mergedHelpSystem(menuOpen) }
    if (element.boolOrNull("visible") == false || hints.isEmpty()) return
    val font by produceState<FontFamily?>(null, element) {
        value = withContext(Dispatchers.Default) { loadPythiaThemeFont(element) }
    }
    val controller = LocalPythiaControllerLabels.current
    val family = when (controller?.get(GamepadAction.A)) {
        "A" -> EsDeControllerFamily.XBOX
        "B" -> EsDeControllerFamily.SWITCH_PRO
        "✕" -> EsDeControllerFamily.PS4
        else -> null
    }
    val labels = pythiaHintLabels()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        EsDeThemedHelpSystem(element, maxWidth, maxHeight, hints, menuOpen, font, family, labels, press) { path, tint, modifier ->
            val bitmap by produceState<ImageBitmap?>(null, path) {
                value = withContext(Dispatchers.Default) { loadThemedHomeImage(path) }
            }
            val image = bitmap
            if (image != null) Image(image, null, modifier = modifier, colorFilter = ColorFilter.tint(tint))
            image != null
        }
    }
}
