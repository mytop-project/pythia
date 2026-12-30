package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.droidtop.shell.gamepad.CatalogNavigator
import dev.droidtop.shell.gamepad.CatalogRendererHost
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.LocalCatalogRendererHost
import dev.droidtop.shell.gamepad.LocalSheetNamesPage
import dev.droidtop.shell.gamepad.GamingQuickTile
import dev.droidtop.shell.gamepad.GamingSettingsScreen
import dev.droidtop.shell.gamepad.GamingQuickSettingsPane
import dev.droidtop.shell.gamepad.QuickGlyph
import dev.droidtop.shell.gamepad.GamingQuickMenu
import dev.droidtop.shell.gamepad.GamingQuickMenuSections
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.QuickSection
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.theme.menuMoveSound
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.input.GamepadAction
import dev.droidtop.shell.gamepad.host.GamingQuickPanels

/**
 * Apps, System and Downloads stay side by side, as before the machine's sections came: the keyboard window smoke
 * (ui-native/ci/integration.sh, tracker #1003) walks them with Page Up and Page Down. The host's sections follow in
 * the shared order, then Plugins.
 */
private val leadingQuickSections = listOf(QuickSection.APPS, QuickSection.SYSTEM, QuickSection.DOWNLOADS)

@Composable
internal fun PythiaQuickMenu(
    onDismiss: () -> Unit,
    openLeftMenu: () -> Unit,
    downloadsActive: Boolean,
    startSection: QuickSection?,
    startRequestId: Int = 0,
    panels: GamingQuickPanels,
    catalogHost: CatalogRendererHost,
    content: @Composable (QuickSection, () -> Unit) -> Unit,
) {
    val catalogs = panels.sections.mapNotNull { section -> panels.catalogPanel(section)?.let { section to it } }.toMap()
    val sections = leadingQuickSections +
        QuickSection.entries.filter { it in panels.sections && it !in leadingQuickSections && it != QuickSection.PLUGINS } +
        listOfNotNull(QuickSection.PLUGINS.takeIf { it in catalogs })
    var catalogBack by remember { mutableStateOf<(() -> Unit)?>(null) }
    val registerCatalogBack: ((() -> Unit)?) -> Unit = remember { { catalogBack = it } }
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
                sections, QuickSection.SYSTEM,
                if (downloadsActive) setOf(QuickSection.DOWNLOADS) else emptySet(),
            )
        },
        dialog = { _, panel -> panel() },
        footer = { close ->
            GamingHintBar(
                hints = listOf(GamepadAction.START to "Menu", GamepadAction.B to if (catalogBack == null) "Close" else "Back"),
                press = { action ->
                    when (action) {
                        GamepadAction.START -> openLeftMenu()
                        GamepadAction.B -> (catalogBack ?: close)()
                        else -> Unit
                    }
                },
            )
        },
        onPanelOpened = { cue(UiSound.PANEL_OPEN) },
        onPanelClosed = { cue(UiSound.PANEL_CLOSE) },
        onStep = { changed -> cue(if (changed) UiSound.TAB else UiSound.BUMP) },
        onShortcutHandled = { PadModality.padDriving() },
        capturePanelFocus = true,
        panelOwnsBack = { it in catalogs },
    ) { section, close ->
        val catalog = catalogs[section]
        val panePadding = if (catalog == null) Modifier.padding(horizontal = LocalShellWindow.current.edgePadding) else Modifier
        Box(Modifier.weight(1f).then(panePadding)) {
            if (catalog != null) {
                CompositionLocalProvider(LocalCatalogRendererHost provides catalogHost, LocalSheetNamesPage provides true) {
                    CatalogNavigator(root = catalog, onExit = close, registerBack = registerCatalogBack)
                }
            } else {
                val panel = panels.takeIf { section in it.sections }?.panel(section)
                if (panel != null) GamingSettingsScreen(panel, refreshMs = 3_000) else content(section, close)
            }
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
