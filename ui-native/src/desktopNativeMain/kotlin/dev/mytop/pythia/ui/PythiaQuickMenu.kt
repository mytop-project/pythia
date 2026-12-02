package dev.mytop.pythia.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.GamingQuickTile
import dev.droidtop.shell.gamepad.GamingQuickTileGrid
import dev.droidtop.shell.gamepad.QuickGlyph
import dev.droidtop.shell.gamepad.QuickMove
import dev.droidtop.shell.gamepad.gamingQuickTileColumns
import dev.droidtop.shell.gamepad.gamingQuickTileMove
import dev.droidtop.shell.gamepad.keepInView
import dev.droidtop.shell.gamepad.input.onPad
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

@Composable
internal fun PythiaQuickSystemPane(onSettings: () -> Unit, onActivity: () -> Unit) {
    var selected by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    val columns = gamingQuickTileColumns(LocalShellWindow.current.widthDp)
    val grid = rememberLazyGridState()
    LaunchedEffect(selected) { grid.keepInView(selected) }
    Column(
        Modifier.onFocusChanged { focused = it.isFocused }.onPad { press ->
            val direction = when (press.action) {
                GamepadAction.UP -> QuickMove.UP
                GamepadAction.DOWN -> QuickMove.DOWN
                GamepadAction.LEFT -> QuickMove.LEFT
                GamepadAction.RIGHT -> QuickMove.RIGHT
                GamepadAction.A -> {
                    if (selected == 0) onSettings() else onActivity()
                    return@onPad true
                }
                else -> return@onPad false
            }
            selected = gamingQuickTileMove(selected, sliderCount = 0, tileCount = 2, columns = columns, direction = direction)
            true
        }.focusable(),
    ) {
        PythiaQuickStatusHeader()
        GamingQuickTileGrid(modifier = Modifier.weight(1f), columns = columns, state = grid) {
            item(key = "settings") {
                GamingQuickTile(
                    label = "Settings",
                    glyph = QuickGlyph.SETTINGS,
                    focused = focused && selected == 0,
                    opens = true,
                    onClick = onSettings,
                )
            }
            item(key = "activity") {
                GamingQuickTile(
                    label = "Activity",
                    glyph = QuickGlyph.GAUGE,
                    focused = focused && selected == 1,
                    opens = true,
                    onClick = onActivity,
                )
            }
        }
    }
}
