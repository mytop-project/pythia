package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.GamingKeyboard
import dev.droidtop.shell.gamepad.input.directionLabel

/** Translates desktop shortcuts and Compose controller key events into shared shell actions. */
internal fun KeyEvent.gamingAction(): GamepadAction? = GamingKeyboard.actionFor(key)

internal val LocalPythiaControllerLabels = staticCompositionLocalOf<Map<GamepadAction, String>?> { null }

@Composable
internal fun pythiaHintLabels(): (GamepadAction) -> String {
    val controller = LocalPythiaControllerLabels.current
    return { action ->
        controller?.get(action) ?: if (controller != null) {
            when (action) {
                GamepadAction.BACK -> controller[GamepadAction.B] ?: "B"
                GamepadAction.START -> "Start"
                GamepadAction.L -> "L1"
                GamepadAction.R -> "R1"
                else -> directionLabel(action) ?: action.name
            }
        } else GamingKeyboard.labelFor(action)
    }
}
