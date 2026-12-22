package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.droidtop.shell.gamepad.theme.UiSound

internal val LocalPythiaThemeCue = staticCompositionLocalOf<(UiSound) -> Unit> { {} }

/**
 * Plays [UiSound]s: the theme's navigation sounds in [paths], else the bundled pack in [packDirectory]. [trustedPaths]
 * is true for Pythia's own bundled themes; any other theme's sounds are checked before they are played.
 */
@Composable
internal expect fun rememberPythiaThemeCue(
    paths: Map<String, String>,
    packDirectory: String?,
    trustedPaths: Boolean,
): (UiSound) -> Unit
