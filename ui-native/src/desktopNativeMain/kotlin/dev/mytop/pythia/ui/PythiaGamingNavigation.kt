package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.GamingMainMenu
import dev.droidtop.shell.gamepad.GamingSection
import dev.droidtop.shell.gamepad.ShellPlace
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.QuickGlyph
import dev.droidtop.shell.gamepad.QuickGlyphIcon
import dev.droidtop.shell.gamepad.ShellChip
import dev.droidtop.shell.gamepad.Space
import dev.droidtop.shell.gamepad.TypeRole
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.theme.menuMoveSound

internal data class PythiaDestination(
    val page: String,
    val glyph: QuickGlyph,
    val section: GamingSection? = null,
) {
    val key: String get() = section?.let { ShellPlace.Section(it).key } ?: "desktop:$page"
}

private val destinations = listOf(
    PythiaDestination("Home", QuickGlyph.HOME, GamingSection.HOME),
    PythiaDestination("Library", QuickGlyph.GAMEPAD, GamingSection.PC_GAMES),
    PythiaDestination("Activity", QuickGlyph.TIMER),
    PythiaDestination("Devices", QuickGlyph.DISPLAY),
    PythiaDestination("Folders", QuickGlyph.APPS),
    PythiaDestination("Downloads", QuickGlyph.DOWNLOAD),
    PythiaDestination("Accounts", QuickGlyph.PROFILE),
    PythiaDestination("Plugins", QuickGlyph.PLUGIN),
    PythiaDestination("Save backups", QuickGlyph.UPDATE),
    PythiaDestination("Settings", QuickGlyph.SETTINGS),
    PythiaDestination("Diagnostics", QuickGlyph.GAUGE),
)

@Composable
internal fun PythiaGamingNavigationButton(
    page: String,
    open: () -> Unit,
    menuButtonModifier: Modifier = Modifier,
    status: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.Md), verticalAlignment = Alignment.CenterVertically) {
        ShellChip("Menu", modifier = menuButtonModifier, onClick = open)
        Text(page, style = TypeRole.rowTitle, color = MenuTokens.OnSurface)
        Spacer(Modifier.weight(1f))
        status()
    }
}

@Composable
internal fun PythiaGamingNavigation(
    section: GamingSection,
    auxiliaryPage: String?,
    dismiss: () -> Unit,
    openQuickMenu: (() -> Unit)?,
    runningTitle: String?,
    openRunningGame: () -> Unit,
    navigate: (PythiaDestination) -> Unit,
) {
    val cue = LocalPythiaThemeCue.current
    val current = destinations.firstOrNull { destination ->
        if (auxiliaryPage == null) destination.section == section
        else destination.section == null && destination.page == auxiliaryPage
    }
    GamingMainMenu(
        window = LocalShellWindow.current,
        destinations = destinations,
        initialDestination = destinations.indexOfFirst { it == current }.coerceAtLeast(0),
        runningTitle = runningTitle,
        runningLabel = "Running",
        destinationKey = PythiaDestination::key,
        destinationLabel = PythiaDestination::page,
        isCurrent = { it == current },
        onRunningGame = openRunningGame,
        onDestination = navigate,
        onOpenQuickMenu = openQuickMenu,
        onDismiss = dismiss,
        dialog = { _, panel -> panel() },
        footer = { hints, press ->
            GamingHintBar(hints = hints, press = press, background = Color.Transparent, modifier = Modifier.fillMaxWidth())
        },
        closeOnActivation = true,
        onPanelOpened = { cue(UiSound.PANEL_OPEN) },
        onPanelClosed = { cue(UiSound.PANEL_CLOSE) },
        moveCue = { changed, repeat -> menuMoveSound(changed, repeat)?.let(cue) },
        onPadInput = { PadModality.padDriving() },
        icon = { destination, tint, modifier -> QuickGlyphIcon(destination.glyph, tint, modifier) },
    )
}
