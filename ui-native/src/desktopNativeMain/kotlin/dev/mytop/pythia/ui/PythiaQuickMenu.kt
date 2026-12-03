package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.GamingQuickTile
import dev.droidtop.shell.gamepad.GamingQuickSettingsPane
import dev.droidtop.shell.gamepad.QuickGlyph
import dev.droidtop.shell.gamepad.GamingQuickMenu
import dev.droidtop.shell.gamepad.GamingQuickMenuSections
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.QuickSection
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.theme.menuMoveSound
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
        onStep = { changed -> cue(if (changed) UiSound.TAB else UiSound.BUMP) },
        onShortcutHandled = { PadModality.padDriving() },
        capturePanelFocus = true,
    ) { section, close ->
        Box(Modifier.weight(1f).padding(horizontal = LocalShellWindow.current.edgePadding)) {
            content(section, close)
        }
    }
}

private data class SystemTile(val label: String, val glyph: QuickGlyph, val open: () -> Unit)

@Composable
internal fun PythiaQuickSystemPane(onSettings: () -> Unit, onActivity: () -> Unit, keyboardSmoke: Boolean) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val cue = LocalPythiaThemeCue.current
    val tiles = listOf(
        SystemTile("Settings", QuickGlyph.SETTINGS, onSettings),
        SystemTile("Activity", QuickGlyph.GAUGE, onActivity),
    )
    GamingQuickSettingsPane(
        tiles = tiles,
        selected = selected,
        onSelect = { selected = it },
        moveCue = { moved, repeat -> menuMoveSound(moved, repeat)?.let(cue) },
        onActivate = { it.open() },
        tileKey = { it.glyph.name },
        header = { PythiaQuickStatusHeader() },
    ) { tile, focused, onClick ->
        if (focused && keyboardSmoke) LaunchedEffect(tile.glyph) {
            uiLog("ui: Quick Menu focused System tile=${tile.label}")
        }
        GamingQuickTile(
            label = tile.label,
            glyph = tile.glyph,
            focused = focused,
            opens = true,
            onClick = onClick,
        )
    }
}
