package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.Dialog
import dev.droidtop.shell.gamepad.input.OverlayKeys

private class PythiaOverlayInput(private val logBlockedRepeats: Boolean) {
    val keys = OverlayKeys()
    private val held = mutableSetOf<Long>()

    fun forgetHeld() {
        held.clear()
        keys.forgetHeld()
    }

    fun intercept(event: KeyEvent, layer: Int): Boolean {
        val action = event.gamingAction() ?: return false
        val code = event.key.keyCode
        return when (event.type) {
            KeyEventType.KeyDown -> {
                val repeated = !held.add(code)
                val blocked = !keys.route(layer, code, down = true, repeatCount = if (repeated) 1 else 0)
                if (blocked && repeated && logBlockedRepeats) uiLog("ui: overlay blocked repeat action=$action")
                blocked
            }
            KeyEventType.KeyUp -> {
                held.remove(code)
                !keys.route(layer, code, down = false, repeatCount = 0)
            }
            else -> false
        }
    }
}

private val LocalPythiaOverlayInput = staticCompositionLocalOf<PythiaOverlayInput?> { null }

@Composable
internal fun PythiaOverlayInputHost(logBlockedRepeats: Boolean, content: @Composable () -> Unit) {
    val input = remember(logBlockedRepeats) { PythiaOverlayInput(logBlockedRepeats) }
    val window = LocalWindowInfo.current
    // Compose Native dialogs are layers of the same window. Losing the actual window can lose key-up events.
    LaunchedEffect(window, input) {
        snapshotFlow { window.isWindowFocused }.collect { focused ->
            if (!focused) input.forgetHeld()
        }
    }
    CompositionLocalProvider(LocalPythiaOverlayInput provides input) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { input.intercept(it, layer = 0) }) { content() }
    }
}

@Composable
internal fun PythiaGamingDialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val input = LocalPythiaOverlayInput.current
    val token = remember { Any() }
    DisposableEffect(input, token) {
        input?.keys?.push(token)
        onDispose { input?.keys?.pop(token) }
    }
    Dialog(onDismissRequest = onDismissRequest) {
        Box(Modifier.onPreviewKeyEvent { event ->
            input?.let { it.intercept(event, layer = it.keys.layerOf(token)) } ?: false
        }) { content() }
    }
}
