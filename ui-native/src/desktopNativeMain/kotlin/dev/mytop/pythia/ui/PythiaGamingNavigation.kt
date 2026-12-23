package dev.mytop.pythia.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.droidtop.shell.gamepad.GamingHintBar
import dev.droidtop.shell.gamepad.GamingMainMenu
import dev.droidtop.shell.gamepad.GamingSection
import dev.droidtop.shell.gamepad.LocalShellWindow
import dev.droidtop.shell.gamepad.MenuTokens
import dev.droidtop.shell.gamepad.QuickGlyphIcon
import dev.droidtop.shell.gamepad.ShellChip
import dev.droidtop.shell.gamepad.Space
import dev.droidtop.shell.gamepad.TypeRole
import dev.droidtop.shell.gamepad.displayName
import dev.droidtop.shell.gamepad.input.PadModality
import dev.droidtop.shell.gamepad.leftMenuEntries
import dev.droidtop.shell.gamepad.leftMenuStartIndex
import dev.droidtop.shell.gamepad.quickGlyph
import dev.droidtop.shell.gamepad.theme.UiSound
import dev.droidtop.shell.gamepad.theme.menuMoveSound

/**
 * The left menu row that stands for one of Pythia's own pages (tracker #1002, Q-C34): Downloads and Activity are part of
 * Downloads and Updates; Pythia's other places (Folders, Accounts, Plugins, Save backups, Diagnostics, Devices) are
 * Settings pages. Home and PC Games are the sections themselves.
 */
internal fun pythiaMenuSection(auxiliaryPage: String?, section: GamingSection): GamingSection = when (auxiliaryPage) {
    null -> section
    "Downloads", "Activity" -> GamingSection.DOWNLOADS
    else -> GamingSection.SETTINGS
}

/** A page's name in the top bar, with the shared section names where the page is a section. */
private fun pythiaPageTitle(page: String): String = when (page) {
    "Home" -> GamingSection.HOME.displayName()
    "Library" -> GamingSection.PC_GAMES.displayName()
    "Downloads" -> GamingSection.DOWNLOADS.displayName()
    "Settings" -> GamingSection.SETTINGS.displayName()
    else -> page
}

@Composable
internal fun PythiaGamingNavigationButton(
    page: String,
    open: () -> Unit,
    menuButtonModifier: Modifier = Modifier,
    status: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.Md), verticalAlignment = Alignment.CenterVertically) {
        ShellChip("Menu", modifier = menuButtonModifier, onClick = open)
        Text(pythiaPageTitle(page), style = TypeRole.rowTitle, color = MenuTokens.OnSurface)
        Spacer(Modifier.weight(1f))
        status()
    }
}

/** The shared left menu over Pythia's sections ([PythiaGamingSections]), with the shared names and pictures. */
@Composable
internal fun PythiaGamingNavigation(
    current: GamingSection,
    dismiss: () -> Unit,
    openQuickMenu: (() -> Unit)?,
    runningTitle: String?,
    openRunningGame: () -> Unit,
    navigate: (GamingSection) -> Unit,
) {
    val cue = LocalPythiaThemeCue.current
    val entries = remember { leftMenuEntries(PythiaGamingSections.sections) }
    GamingMainMenu(
        window = LocalShellWindow.current,
        destinations = entries,
        initialDestination = leftMenuStartIndex(entries, current),
        runningTitle = runningTitle,
        runningLabel = "Resume",
        destinationKey = { it.key },
        destinationLabel = { it.label },
        isCurrent = { it.isAt(current) },
        onRunningGame = openRunningGame,
        onDestination = { navigate(it.section) },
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
        icon = { entry, tint, modifier -> QuickGlyphIcon(entry.section.quickGlyph, tint, modifier) },
    )
}
