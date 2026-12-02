package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.GamingQuickMenu
import dev.droidtop.shell.gamepad.GamingQuickMenuSections
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.QuickSection
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadModality

private val desktopQuickSections = listOf(QuickSection.APPS, QuickSection.SYSTEM, QuickSection.DOWNLOADS, QuickSection.PLUGINS)

@Composable
internal fun PythiaQuickMenu(
    onDismiss: () -> Unit,
    openLeftMenu: () -> Unit,
    downloadsActive: Boolean,
    startSection: QuickSection?,
    startRequestId: Int = 0,
    content: @Composable (QuickSection, () -> Unit) -> Unit,
) {
    val window = LocalShellWindow.current
    val cue = LocalPythiaThemeCue.current
    GamingQuickMenu(
        window = window,
        onDismiss = onDismiss,
        openMainMenu = openLeftMenu,
        startSection = startSection,
        startRequestId = startRequestId,
        sectionState = {
            GamingQuickMenuSections(
                desktopQuickSections, QuickSection.SYSTEM,
                if (downloadsActive) setOf(QuickSection.DOWNLOADS) else emptySet(),
            )
        },
        footer = { close ->
            GamingHintBar(
                hints = listOf(GamepadAction.START to "Menu", GamepadAction.B to "Close"),
                press = { if (it == GamepadAction.START) openLeftMenu() else close() },
            )
        },
        dialog = { _, panel -> panel() },
        onPanelOpened = { cue(UiSound.PANEL_OPEN) },
        onPanelClosed = { cue(UiSound.PANEL_CLOSE) },
        onStep = { changed -> if (changed) cue(UiSound.TAB) },
        onShortcutHandled = { PadModality.padDriving() },
        capturePanelFocus = true,
        useHostHintLabels = true,
    ) { section, close ->
        Box(Modifier.weight(1f).padding(horizontal = LocalShellWindow.current.edgePadding)) {
            content(section, close)
        }
    }
}
