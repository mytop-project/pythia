package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import dev.droidtop.shell.gamepad.input.GamepadAction

@Composable
internal expect fun PythiaController(onLabelsChanged: (Map<GamepadAction, String>?) -> Unit)

internal expect fun raisePythiaWindow(title: String)

internal expect fun pythiaApplicationDirectory(): String?
