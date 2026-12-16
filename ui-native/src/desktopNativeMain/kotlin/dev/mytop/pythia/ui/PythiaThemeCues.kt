package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.droidtop.shell.gamepad.theme.UiSound

internal val LocalPythiaThemeCue = staticCompositionLocalOf<(UiSound) -> Unit> { {} }

@Composable
internal expect fun rememberPythiaThemeCue(paths: Map<String, String>, packDirectory: String?): (UiSound) -> Unit
