package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.GamingQuickMenuContents
import dev.droidtop.shell.gamepad.GamingQuickMenuFrame
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.QuickSection
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.input.PadModality

private val desktopQuickSections = listOf(QuickSection.SYSTEM, QuickSection.DOWNLOADS, QuickSection.PLUGINS)

@Composable
internal fun PythiaQuickMenu(
    onDismiss: () -> Unit,
    openLeftMenu: () -> Unit,
    downloadsActive: Boolean,
    hasRunningGames: Boolean,
    startSection: QuickSection?,
    content: @Composable (QuickSection, () -> Unit) -> Unit,
) {
    val window = LocalShellWindow.current
    GamingQuickMenuFrame(
        window = window,
        onDismiss = onDismiss,
        footer = { close ->
            GamingHintBar(
                hints = listOf(GamepadAction.START to "Menu", GamepadAction.B to "Close"),
                press = { if (it == GamepadAction.START) openLeftMenu() else close() },
            )
        },
        dialog = { _, panel -> panel() },
    ) { panelWidth, close ->
        GamingQuickMenuContents(
            window = window,
            panelWidth = panelWidth,
            sections = if (hasRunningGames) listOf(QuickSection.APPS) + desktopQuickSections else desktopQuickSections,
            preferredSection = QuickSection.SYSTEM,
            startSection = startSection,
            close = close,
            openMainMenu = openLeftMenu,
            unread = if (downloadsActive) setOf(QuickSection.DOWNLOADS) else emptySet(),
            onShortcutHandled = { PadModality.padDriving() },
            onBack = close,
            capturePanelFocus = true,
            useHostHintLabels = true,
        ) { section, paneWidthDp ->
            val pane = window.pane(paneWidthDp)
            CompositionLocalProvider(LocalShellWindow provides pane) {
                Box(Modifier.weight(1f).padding(horizontal = pane.edgePadding)) { content(section, close) }
            }
        }
    }
}
