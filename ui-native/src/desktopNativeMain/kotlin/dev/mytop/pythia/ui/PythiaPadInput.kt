package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadKeyMap

/** Translates desktop shortcuts and Compose controller key events into shared shell actions. */
internal fun KeyEvent.gamingAction(): GamepadAction? = when (key) {
    Key.F1 -> GamepadAction.START
    Key.F2 -> GamepadAction.R2
    Key.F3 -> GamepadAction.X
    Key.F4 -> GamepadAction.Y
    Key.F5 -> GamepadAction.L2
    Key.F6 -> GamepadAction.SELECT
    else -> if (PadKeyMap.isTextKey(key)) null else PadKeyMap.actionFor(key)
}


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
                else -> action.name
            }
        } else {
            when (action) {
                GamepadAction.A -> "Enter"
                GamepadAction.B, GamepadAction.BACK -> "Esc"
                GamepadAction.START -> "F1"
                GamepadAction.R2 -> "F2"
                GamepadAction.X -> "F3"
                GamepadAction.Y -> "F4"
                GamepadAction.L2 -> "F5"
                GamepadAction.SELECT -> "F6"
                GamepadAction.L -> "PgUp"
                GamepadAction.R -> "PgDn"
                else -> action.name
            }
        }
    }
}
